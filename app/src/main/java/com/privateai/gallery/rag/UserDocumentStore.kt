package com.privateai.gallery.rag

import android.content.Context
import android.net.Uri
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
import javax.inject.Inject
import javax.inject.Singleton

/**
 * One user-imported document at a time, surfaced through a stable agent id.
 *
 * The text content is written to an [EncryptedFile] (AES-256-GCM) keyed off
 * the Android Keystore-backed [KeyVault.masterKey] — same protection profile
 * as the conversation DB. The document never leaves the device, and is
 * unreadable from a phone backup or root pull without the Keystore root.
 *
 * Replacing the document discards the prior one. A small plaintext metadata
 * file (filename + char count, no content) is kept alongside so the UI can
 * show the document chip without having to decrypt on every launch.
 */
@Singleton
class UserDocumentStore @Inject constructor(
    @ApplicationContext private val context: Context,
    private val keys: KeyVault,
) {
    data class Imported(val fileName: String, val charCount: Int)

    @Serializable
    private data class Meta(val name: String, val chars: Int)

    private val json = Json { ignoreUnknownKeys = true }

    private val _imported = MutableStateFlow<Imported?>(null)
    val imported: StateFlow<Imported?> = _imported.asStateFlow()

    private val docFile: File get() = File(context.filesDir, "user_doc.enc")
    private val metaFile: File get() = File(context.filesDir, "user_doc.meta")

    // Legacy files from before encryption. Migrated on first use.
    private val legacyDocFile: File get() = File(context.filesDir, "user_doc.txt")
    private val legacyNameFile: File get() = File(context.filesDir, "user_doc.name")

    private var index: Retriever? = null
    private val lock = Mutex()

    init {
        // Cheap synchronous restore of the chip metadata. Migration of any
        // legacy plaintext doc happens lazily inside [retriever]/[importFromUri]
        // because it does file I/O and needs to run off the main thread.
        if (metaFile.exists()) {
            runCatching {
                val m = json.decodeFromString(Meta.serializer(), metaFile.readText())
                _imported.value = Imported(m.name, m.chars)
            }
        } else if (legacyDocFile.exists() && legacyNameFile.exists()) {
            // Surface the legacy doc immediately; the actual migration runs
            // on next retriever() / importFromUri() call.
            val name = runCatching { legacyNameFile.readText() }.getOrNull() ?: "document.txt"
            _imported.value = Imported(name, legacyDocFile.length().toInt())
        }
    }

    /**
     * Imports a file picked via SAF. PDFs are extracted via PdfBox; everything
     * else is read as UTF-8 text. The result is written to the encrypted
     * on-disk file (replacing any previous import) and the in-memory retriever
     * is invalidated so the next query rebuilds it.
     */
    suspend fun importFromUri(uri: Uri, displayName: String): Int = withContext(Dispatchers.IO) {
        val text = if (isPdf(uri, displayName)) extractPdfText(uri) else readText(uri)
        require(text.isNotBlank()) {
            if (isPdf(uri, displayName)) {
                "No extractable text in this PDF — probably scanned pages (images). OCR is not supported yet."
            } else "document is empty"
        }
        val truncated = if (text.length > MAX_CHARS) text.substring(0, MAX_CHARS) else text

        lock.withLock {
            writeEncrypted(truncated)
            writeMeta(displayName, truncated.length)
            index = null
            // Migration done implicitly: any legacy files are stale once the
            // user picks a new doc — wipe them.
            deleteLegacy()
        }
        _imported.value = Imported(displayName, truncated.length)
        truncated.length
    }

    /** Removes the imported document. */
    suspend fun clear() = withContext(Dispatchers.IO) {
        lock.withLock {
            index = null
            docFile.delete()
            metaFile.delete()
            deleteLegacy()
            _imported.value = null
        }
    }

    /** Returns a built retriever, lazily building it on first use. */
    suspend fun retriever(): Retriever? = lock.withLock {
        if (index != null) return@withLock index
        migrateLegacyIfNeeded()
        val text = readDocOrNull() ?: return@withLock null
        val chunks = Chunker.chunk(text)
        if (chunks.isEmpty()) return@withLock null
        Bm25Index(chunks).also { index = it }
    }

    // --- internal ---

    private fun readDocOrNull(): String? = when {
        docFile.exists() -> readEncrypted()
        legacyDocFile.exists() -> legacyDocFile.readText()
        else -> null
    }

    /**
     * Reads any pre-encryption plaintext doc, writes it back encrypted, and
     * deletes the originals. Safe to call repeatedly — no-op when there's
     * nothing to migrate. Caller must hold [lock].
     */
    private fun migrateLegacyIfNeeded() {
        if (docFile.exists()) return // already encrypted
        if (!legacyDocFile.exists()) return
        val text = legacyDocFile.readText()
        val name = runCatching { legacyNameFile.readText() }.getOrNull() ?: "document.txt"
        writeEncrypted(text)
        writeMeta(name, text.length)
        deleteLegacy()
        _imported.value = Imported(name, text.length)
    }

    private fun deleteLegacy() {
        legacyDocFile.delete()
        legacyNameFile.delete()
    }

    private fun encryptedDoc(): EncryptedFile = EncryptedFile.Builder(
        context,
        docFile,
        keys.masterKey,
        EncryptedFile.FileEncryptionScheme.AES256_GCM_HKDF_4KB,
    ).build()

    private fun writeEncrypted(text: String) {
        // EncryptedFile.openFileOutput throws if the target already exists; we
        // always wipe first so writes are idempotent.
        if (docFile.exists()) docFile.delete()
        encryptedDoc().openFileOutput().use { out -> out.write(text.toByteArray()) }
    }

    private fun readEncrypted(): String =
        encryptedDoc().openFileInput().bufferedReader().use { it.readText() }

    private fun writeMeta(name: String, chars: Int) {
        metaFile.writeText(json.encodeToString(Meta.serializer(), Meta(name, chars)))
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

    private companion object {
        // ~200 pages of typical text. Past this, BM25 retrieval gets noisy and
        // memory/chunking time isn't worth it for the rare gigantic doc.
        const val MAX_CHARS = 500_000
    }
}
