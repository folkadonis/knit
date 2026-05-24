package com.privateai.gallery.rag

import android.content.Context
import android.net.Uri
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
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

/**
 * One user-imported document at a time, surfaced through a stable agent id.
 * The picked file is copied into app-private storage so it survives restarts
 * even if the source URI loses permission. Replacing the document discards
 * the prior one.
 *
 * The document never leaves the device — same privacy guarantee as bundled
 * knowledge files.
 */
@Singleton
class UserDocumentStore @Inject constructor(
    @ApplicationContext private val context: Context,
) {
    data class Imported(val fileName: String, val charCount: Int)

    private val _imported = MutableStateFlow<Imported?>(null)
    val imported: StateFlow<Imported?> = _imported.asStateFlow()

    private val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    private val docFile: File get() = File(context.filesDir, "user_doc.txt")
    private val nameFile: File get() = File(context.filesDir, "user_doc.name")

    private var index: Retriever? = null
    private val lock = Mutex()

    init {
        // Restore the previously imported document, if any.
        if (docFile.exists() && nameFile.exists()) {
            val name = runCatching { nameFile.readText() }.getOrNull() ?: "document.txt"
            val len = docFile.length().toInt()
            _imported.value = Imported(fileName = name, charCount = len)
        }
    }

    /** True if there is an imported doc whose retriever is built and ready. */
    suspend fun hasReadyIndex(): Boolean = lock.withLock { index != null }

    /**
     * Imports a file picked via SAF. Reads bytes via ContentResolver, extracts
     * text (PDF → PdfBox; everything else → assume UTF-8 text), copies to
     * internal storage, then rebuilds the in-memory retriever.
     * Returns the file size in chars.
     */
    suspend fun importFromUri(uri: Uri, displayName: String): Int = withContext(Dispatchers.IO) {
        val text = if (isPdf(uri, displayName)) extractPdfText(uri) else readText(uri)
        require(text.isNotBlank()) {
            if (isPdf(uri, displayName)) {
                "No extractable text in this PDF — probably scanned pages (images). OCR is not supported yet."
            } else "document is empty"
        }
        val truncated = if (text.length > MAX_CHARS) text.substring(0, MAX_CHARS) else text

        docFile.writeText(truncated)
        nameFile.writeText(displayName)
        lock.withLock { index = null } // force rebuild on next retrieve
        prefs.edit().putLong(KEY_IMPORTED_AT, System.currentTimeMillis()).apply()

        _imported.value = Imported(fileName = displayName, charCount = truncated.length)
        truncated.length
    }

    private fun isPdf(uri: Uri, displayName: String): Boolean {
        val mime = context.contentResolver.getType(uri)
        if (mime == "application/pdf") return true
        return displayName.endsWith(".pdf", ignoreCase = true)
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

    /** Removes the imported document. */
    suspend fun clear() = withContext(Dispatchers.IO) {
        lock.withLock {
            index = null
            docFile.delete()
            nameFile.delete()
            prefs.edit().remove(KEY_IMPORTED_AT).apply()
            _imported.value = null
        }
    }

    /** Returns a built retriever, lazily building it on first use. */
    suspend fun retriever(): Retriever? = lock.withLock {
        if (index != null) return@withLock index
        if (!docFile.exists()) return@withLock null
        val text = withContext(Dispatchers.IO) { docFile.readText() }
        val chunks = Chunker.chunk(text)
        if (chunks.isEmpty()) return@withLock null
        Bm25Index(chunks).also { index = it }
    }

    private companion object {
        const val PREFS = "user_doc_prefs"
        const val KEY_IMPORTED_AT = "imported_at"
        // ~200 pages of typical text. Past this, BM25 retrieval gets noisy and
        // memory/chunking time isn't worth it for the rare gigantic doc.
        const val MAX_CHARS = 500_000
    }
}
