package com.privateai.gallery.model

import android.content.Context
import android.net.Uri
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Persistent registry of user-sideloaded GGUF model files.
 *
 * Files live next to catalog models in `files/models/`. A small index file
 * `files/sideloaded.json` remembers their display names and (guessed) chat
 * family so they survive process death and can be picked from the model
 * picker just like a downloaded catalog model.
 *
 * Purpose: when network access to model hosts is blocked (DNS failures on
 * certain Indian carriers, school/office Wi-Fi blocking huggingface.co,
 * etc.), the user can grab a GGUF on another device and import it via SAF.
 */
@Singleton
class SideloadedModelStore @Inject constructor(
    @ApplicationContext private val context: Context,
) {
    @Serializable
    private data class Entry(
        val modelId: String,
        val displayName: String,
        val family: String,
        val fileSizeBytes: Long,
    )

    @Serializable
    private data class Index(val entries: List<Entry> = emptyList())

    private val json = Json { ignoreUnknownKeys = true }
    private val indexFile: File get() = File(context.filesDir, "sideloaded.json")
    private val modelsDir: File get() = File(context.filesDir, "models").apply { mkdirs() }

    private val _models = MutableStateFlow(loadIndex().toModelSpecs())
    val models: StateFlow<List<ModelSpec>> = _models.asStateFlow()

    /**
     * Copies the picked GGUF into private storage and registers it.
     *
     * [onProgress] is invoked with bytes copied so the caller can render a
     * percentage; total is the file size when known (-1 if unknown).
     */
    suspend fun sideload(
        uri: Uri,
        displayName: String,
        onProgress: (copied: Long, total: Long) -> Unit = { _, _ -> },
    ): ModelSpec = withContext(Dispatchers.IO) {
        val modelId = "sideloaded-${UUID.randomUUID()}"
        val dest = File(modelsDir, "$modelId.gguf")
        val total = sizeOf(uri)

        try {
            context.contentResolver.openInputStream(uri).use { input ->
                requireNotNull(input) { "could not open file" }
                dest.outputStream().use { output ->
                    val buf = ByteArray(64 * 1024)
                    var copied = 0L
                    var lastEmit = 0L
                    while (true) {
                        val n = input.read(buf)
                        if (n < 0) break
                        output.write(buf, 0, n)
                        copied += n
                        if (copied - lastEmit >= 1_000_000L) {
                            lastEmit = copied
                            onProgress(copied, total)
                        }
                    }
                    onProgress(copied, total)
                }
            }
        } catch (e: Exception) {
            dest.delete()
            throw e
        }

        val family = guessFamily(displayName)
        val entry = Entry(
            modelId = modelId,
            displayName = displayName.removeSuffix(".gguf"),
            family = family,
            fileSizeBytes = dest.length(),
        )
        val updated = loadIndex().entries + entry
        persistIndex(Index(updated))
        _models.value = Index(updated).toModelSpecs()
        entry.toModelSpec()
    }

    /** Removes a sideloaded model: deletes the file and unregisters the entry. */
    suspend fun remove(modelId: String) = withContext(Dispatchers.IO) {
        val current = loadIndex()
        if (current.entries.none { it.modelId == modelId }) return@withContext
        File(modelsDir, "$modelId.gguf").delete()
        val updated = Index(current.entries.filterNot { it.modelId == modelId })
        persistIndex(updated)
        _models.value = updated.toModelSpecs()
    }

    /** Wipes every sideloaded model. Called from "Delete all downloaded models". */
    suspend fun clearAll() = withContext(Dispatchers.IO) {
        loadIndex().entries.forEach { File(modelsDir, "${it.modelId}.gguf").delete() }
        indexFile.delete()
        _models.value = emptyList()
    }

    private fun sizeOf(uri: Uri): Long {
        context.contentResolver.query(uri, arrayOf(android.provider.OpenableColumns.SIZE), null, null, null)?.use { c ->
            if (c.moveToFirst() && !c.isNull(0)) return c.getLong(0)
        }
        return -1L
    }

    private fun loadIndex(): Index = runCatching {
        if (indexFile.exists()) json.decodeFromString(Index.serializer(), indexFile.readText())
        else Index()
    }.getOrElse { Index() }

    private fun persistIndex(index: Index) {
        indexFile.writeText(json.encodeToString(Index.serializer(), index))
    }

    private fun Index.toModelSpecs(): List<ModelSpec> = entries.map { it.toModelSpec() }

    private fun Entry.toModelSpec(): ModelSpec = ModelSpec(
        modelId = modelId,
        displayName = displayName,
        family = family,
        parametersB = 0.0, // unknown without parsing the GGUF header
        quantization = "unknown",
        downloadUrl = "", // already on disk
        fileSizeBytes = fileSizeBytes,
        contextLength = 4096, // wrapper uses its own fixed context anyway
        checksumSha256 = "",
        minRamGb = 0.0,
        license = "user-supplied",
    )

    companion object {
        /**
         * Best-effort chat family guess from filename. The chat template
         * dispatcher only knows qwen and llama today; everything else falls
         * back to qwen (often readable but suboptimal). Users can re-sideload
         * with a renamed file if the guess is wrong.
         */
        fun guessFamily(name: String): String {
            val lower = name.lowercase()
            return when {
                "llama" in lower -> "llama"
                "qwen" in lower -> "qwen"
                else -> "qwen" // default — works passably for many ChatML-trained models
            }
        }
    }
}
