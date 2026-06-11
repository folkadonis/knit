package com.privateai.gallery.rag

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.ParcelFileDescriptor
import androidx.security.crypto.EncryptedFile
import com.privateai.gallery.data.KeyVault
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.text.PDFTextStripper
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Multi-document library for the BYO agent.
 *
 * Each document's text is written to its own [EncryptedFile] under
 * `files/user_docs/<id>.enc` (AES-256-GCM, Keystore-bound). A small plaintext
 * `library.json` holds the list (id, filename, char count, imported timestamp)
 * and which doc is active. The active doc is what RAG queries against; the
 * user picks via the chat screen's chip strip.
 *
 * Documents are independent — wiping/replacing one leaves the others alone.
 *
 * Single-doc files from earlier builds (`user_doc.enc` + `user_doc.meta`) are
 * migrated into the library on first access.
 */
@Singleton
class UserDocumentStore @Inject constructor(
    @ApplicationContext private val context: Context,
    private val keys: KeyVault,
    private val ocr: OcrService,
) {
    /** Stages of an in-flight import. Surfaced to the UI for progress text. */
    sealed interface ImportProgress {
        /** Reading bytes / extracting text. Cheap step, usually < 1s. */
        data object Reading : ImportProgress
        /** OCR'ing a scanned PDF page-by-page (1-indexed). */
        data class OcrPage(val page: Int, val totalPages: Int) : ImportProgress
        /** OCR'ing a single image (no page count). */
        data object OcrImage : ImportProgress
    }

    @Serializable
    data class DocumentMeta(
        val id: String,
        val fileName: String,
        val charCount: Int,
        val importedAt: Long,
    )

    @Serializable
    data class Library(
        val documents: List<DocumentMeta> = emptyList(),
        val activeId: String? = null,
    )

    private val json = Json { ignoreUnknownKeys = true }

    private val _library = MutableStateFlow(Library())
    val library: StateFlow<Library> = _library.asStateFlow()

    private val docsDir: File get() = File(context.filesDir, "user_docs").apply { mkdirs() }
    private val libraryFile: File get() = File(context.filesDir, "library.json")
    private fun docFile(id: String): File = File(docsDir, "$id.enc")

    // Legacy paths from the single-doc era.
    private val legacyDoc: File get() = File(context.filesDir, "user_doc.enc")
    private val legacyMeta: File get() = File(context.filesDir, "user_doc.meta")
    private val legacyDocPlain: File get() = File(context.filesDir, "user_doc.txt")
    private val legacyNamePlain: File get() = File(context.filesDir, "user_doc.name")

    private val retrievers = mutableMapOf<String, Retriever>()
    private val lock = Mutex()

    init {
        // Synchronous fast path: migrate (if needed) and load metadata. The
        // file moves below are kilobytes-of-encrypted-bytes at most and run
        // once per install, so blocking ctor is acceptable.
        migrateLegacyIfPresent()
        _library.value = loadLibrary()
    }

    /**
     * Imports a new file into the library and makes it the active doc.
     * Returns the new doc id.
     *
     * Routing:
     *  - PDF: PdfBox text extraction first; if it comes back empty (scanned
     *    PDF) fall back to PdfRenderer → bitmap-per-page → OCR.
     *  - Image (jpg/png/webp): OCR directly.
     *  - Everything else: assume UTF-8 text.
     */
    suspend fun import(
        uri: Uri,
        displayName: String,
        onProgress: (ImportProgress) -> Unit = {},
    ): String = withContext(Dispatchers.IO) {
        onProgress(ImportProgress.Reading)
        val text = when {
            isImage(uri, displayName) -> {
                onProgress(ImportProgress.OcrImage)
                extractImageText(uri)
            }
            isPdf(uri, displayName) -> {
                val viaText = extractPdfText(uri)
                if (viaText.isNotBlank()) viaText else extractScannedPdfText(uri, onProgress)
            }
            else -> readText(uri)
        }
        require(text.isNotBlank()) {
            when {
                isImage(uri, displayName) -> "No text recognised in this image."
                isPdf(uri, displayName) -> "No text recognised in this PDF (even via OCR)."
                else -> "Document is empty."
            }
        }
        val truncated = if (text.length > MAX_CHARS) text.substring(0, MAX_CHARS) else text
        val id = UUID.randomUUID().toString()

        lock.withLock {
            writeEncrypted(docFile(id), truncated)
            val meta = DocumentMeta(
                id = id,
                fileName = displayName,
                charCount = truncated.length,
                importedAt = System.currentTimeMillis(),
            )
            val updated = _library.value.copy(
                documents = _library.value.documents + meta,
                activeId = id,
            )
            persistLibrary(updated)
            _library.value = updated
        }
        id
    }

    /** Decrypted full text of the active document, or null if none/unreadable.
     *  Used by tools that analyse the uploaded doc directly (e.g. the bank-
     *  statement analyser) rather than going through RAG retrieval. */
    suspend fun activeText(): String? = withContext(Dispatchers.IO) {
        lock.withLock {
            val id = _library.value.activeId ?: return@withLock null
            val file = docFile(id)
            if (!file.exists()) return@withLock null
            runCatching { readEncrypted(file) }.getOrNull()?.takeIf { it.isNotBlank() }
        }
    }

    /** Sets the active document. No-op if [id] isn't in the library. */
    suspend fun setActive(id: String) = withContext(Dispatchers.IO) {
        lock.withLock {
            if (_library.value.documents.none { it.id == id }) return@withLock
            val updated = _library.value.copy(activeId = id)
            persistLibrary(updated)
            _library.value = updated
        }
    }

    /** Removes a document. If it was active, the first remaining doc becomes active. */
    suspend fun remove(id: String) = withContext(Dispatchers.IO) {
        lock.withLock {
            val remaining = _library.value.documents.filterNot { it.id == id }
            val newActive = when {
                _library.value.activeId != id -> _library.value.activeId
                else -> remaining.firstOrNull()?.id
            }
            docFile(id).delete()
            retrievers.remove(id)
            val updated = Library(documents = remaining, activeId = newActive)
            persistLibrary(updated)
            _library.value = updated
        }
    }

    /** Wipes every imported document. */
    suspend fun clearAll() = withContext(Dispatchers.IO) {
        lock.withLock {
            _library.value.documents.forEach { docFile(it.id).delete() }
            retrievers.clear()
            libraryFile.delete()
            _library.value = Library()
        }
    }

    /** Returns a retriever for the currently active doc, lazily built. */
    suspend fun retriever(): Retriever? = lock.withLock {
        val activeId = _library.value.activeId ?: return@withLock null
        retrievers[activeId]?.let { return@withLock it }
        val file = docFile(activeId)
        if (!file.exists()) return@withLock null
        val text = readEncrypted(file)
        val chunks = Chunker.chunk(text)
        if (chunks.isEmpty()) return@withLock null
        HybridIndex(chunks).also { retrievers[activeId] = it }
    }

    // --- migration ---

    private fun migrateLegacyIfPresent() {
        if (libraryFile.exists()) return // already on the new format

        // Era 1 (encrypted single doc): user_doc.enc + user_doc.meta
        if (legacyDoc.exists() && legacyMeta.exists()) {
            val meta = runCatching {
                json.decodeFromString(LegacyMeta.serializer(), legacyMeta.readText())
            }.getOrNull()
            val name = meta?.name ?: "document"
            val chars = meta?.chars ?: 0
            val id = UUID.randomUUID().toString()
            docsDir.mkdirs()
            legacyDoc.renameTo(docFile(id))
            legacyMeta.delete()
            val library = Library(
                documents = listOf(DocumentMeta(id, name, chars, System.currentTimeMillis())),
                activeId = id,
            )
            persistLibrary(library)
            return
        }

        // Era 0 (plaintext single doc): user_doc.txt + user_doc.name.
        // Re-encrypt the content as a new library entry, then delete plaintext.
        if (legacyDocPlain.exists()) {
            val text = legacyDocPlain.readText()
            val name = runCatching { legacyNamePlain.readText() }.getOrNull() ?: "document"
            if (text.isNotBlank()) {
                val id = UUID.randomUUID().toString()
                docsDir.mkdirs()
                writeEncrypted(docFile(id), text)
                val library = Library(
                    documents = listOf(DocumentMeta(id, name, text.length, System.currentTimeMillis())),
                    activeId = id,
                )
                persistLibrary(library)
            }
            legacyDocPlain.delete()
            legacyNamePlain.delete()
        }
    }

    @Serializable
    private data class LegacyMeta(val name: String, val chars: Int)

    // --- persistence helpers ---

    private fun loadLibrary(): Library = runCatching {
        if (libraryFile.exists()) json.decodeFromString(Library.serializer(), libraryFile.readText())
        else Library()
    }.getOrElse { Library() }

    private fun persistLibrary(lib: Library) {
        libraryFile.writeText(json.encodeToString(Library.serializer(), lib))
    }

    private fun encryptedDoc(file: File): EncryptedFile = EncryptedFile.Builder(
        context,
        file,
        keys.masterKey,
        EncryptedFile.FileEncryptionScheme.AES256_GCM_HKDF_4KB,
    ).build()

    private fun writeEncrypted(file: File, text: String) {
        if (file.exists()) file.delete()
        encryptedDoc(file).openFileOutput().use { out -> out.write(text.toByteArray()) }
    }

    private fun readEncrypted(file: File): String =
        encryptedDoc(file).openFileInput().bufferedReader().use { it.readText() }

    // --- import helpers ---

    private fun isPdf(uri: Uri, displayName: String): Boolean {
        val mime = context.contentResolver.getType(uri)
        if (mime == "application/pdf") return true
        return displayName.endsWith(".pdf", ignoreCase = true)
    }

    private fun isImage(uri: Uri, displayName: String): Boolean {
        val mime = context.contentResolver.getType(uri)
        if (mime?.startsWith("image/") == true) return true
        val lower = displayName.lowercase()
        return lower.endsWith(".jpg") || lower.endsWith(".jpeg") ||
            lower.endsWith(".png") || lower.endsWith(".webp")
    }

    /** OCRs a single image file via ML Kit. */
    private suspend fun extractImageText(uri: Uri): String {
        val bitmap = context.contentResolver.openInputStream(uri).use { input ->
            requireNotNull(input) { "could not open image" }
            BitmapFactory.decodeStream(input)
                ?: throw IllegalArgumentException("Could not decode image.")
        }
        return try {
            ocr.recognize(bitmap).trim()
        } finally {
            bitmap.recycle()
        }
    }

    /**
     * Fallback for PDFs without extractable text (scanned pages, image-only).
     * Renders each page to a bitmap via the platform [PdfRenderer] and runs
     * OCR on it. PdfRenderer needs a seekable FileDescriptor, so we copy the
     * URI to a temp file first.
     */
    private suspend fun extractScannedPdfText(
        uri: Uri,
        onProgress: (ImportProgress) -> Unit,
    ): String {
        val temp = File(context.cacheDir, "ocr-${System.currentTimeMillis()}.pdf")
        try {
            context.contentResolver.openInputStream(uri).use { input ->
                requireNotNull(input) { "could not open PDF" }
                temp.outputStream().use { output -> input.copyTo(output) }
            }
            return ParcelFileDescriptor.open(temp, ParcelFileDescriptor.MODE_READ_ONLY).use { pfd ->
                PdfRenderer(pfd).use { renderer ->
                    val sb = StringBuilder()
                    val total = renderer.pageCount
                    for (i in 0 until total) {
                        onProgress(ImportProgress.OcrPage(page = i + 1, totalPages = total))
                        renderer.openPage(i).use { page ->
                            // 2x device density gives ML Kit enough resolution
                            // without exploding memory on long PDFs.
                            val w = page.width * 2
                            val h = page.height * 2
                            val bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
                            page.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                            try {
                                val pageText = ocr.recognize(bitmap).trim()
                                if (pageText.isNotEmpty()) {
                                    if (sb.isNotEmpty()) sb.append("\n\n")
                                    sb.append(pageText)
                                }
                            } finally {
                                bitmap.recycle()
                            }
                        }
                    }
                    sb.toString()
                }
            }
        } finally {
            temp.delete()
        }
    }

    private fun readText(uri: Uri): String =
        context.contentResolver.openInputStream(uri).use { input ->
            requireNotNull(input) { "could not open document" }
                .bufferedReader().readText()
        }

    private fun extractPdfText(uri: Uri): String {
        return context.contentResolver.openInputStream(uri).use { input ->
            requireNotNull(input) { "could not open PDF" }
            try {
                PDDocument.load(input).use { doc ->
                    require(!doc.isEncrypted) { "Encrypted PDFs aren't supported." }
                    PDFTextStripper().getText(doc)
                }
            } catch (e: IllegalArgumentException) {
                throw e
            } catch (e: Exception) {
                throw IllegalArgumentException("Could not parse PDF: ${e.message ?: "unknown error"}")
            }
        }
    }

    private companion object {
        const val MAX_CHARS = 500_000
    }
}
