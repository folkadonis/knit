package com.privateai.gallery.voice

import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Downloads + tracks the VITS-LJSpeech TTS voice (sherpa-onnx int8 build).
 *
 * Chosen because it's lexicon-based — just 3 files (model + lexicon + tokens,
 * ~40 MB), no espeak-ng-data directory (other voices need 355 files). Lands in
 * filesDir/tts/vits-ljs/.
 */
@Singleton
class TtsModelStore @Inject constructor(
    @ApplicationContext private val context: Context,
) {
    data class Progress(val downloadedBytes: Long, val totalBytes: Long, val done: Boolean)

    private val _progress = MutableStateFlow<Progress?>(null)
    val progress: StateFlow<Progress?> = _progress.asStateFlow()

    private val dir: File get() = File(context.filesDir, "tts/vits-ljs").apply { mkdirs() }
    val modelFile: File get() = File(dir, "vits-ljs.int8.onnx")
    val lexiconFile: File get() = File(dir, "lexicon.txt")
    val tokensFile: File get() = File(dir, "tokens.txt")

    fun isReady(): Boolean =
        modelFile.exists() && modelFile.length() > 0 &&
            lexiconFile.exists() && lexiconFile.length() > 0 &&
            tokensFile.exists() && tokensFile.length() > 0

    suspend fun ensureDownloaded() = withContext(Dispatchers.IO) {
        if (isReady()) { _progress.value = Progress(0, 0, true); return@withContext }
        val targets = listOf(
            BASE + "vits-ljs.int8.onnx" to modelFile,
            BASE + "lexicon.txt" to lexiconFile,
            BASE + "tokens.txt" to tokensFile,
        )
        var total = 0L
        for ((url, dest) in targets) {
            total += if (dest.exists() && dest.length() > 0) dest.length() else contentLength(url)
        }
        var soFar = 0L
        for ((url, dest) in targets) {
            if (dest.exists() && dest.length() > 0) { soFar += dest.length(); continue }
            soFar += downloadFile(url, dest) { chunk ->
                _progress.value = Progress(soFar + chunk, total, false)
            }
        }
        _progress.value = Progress(total, total, true)
    }

    private fun contentLength(url: String): Long {
        val conn = (URL(url).openConnection() as HttpURLConnection).apply {
            requestMethod = "HEAD"; instanceFollowRedirects = true; connectTimeout = 20_000
        }
        return try { conn.contentLengthLong.coerceAtLeast(0) } catch (_: Throwable) { 0 } finally { conn.disconnect() }
    }

    private fun downloadFile(url: String, dest: File, onChunk: (Long) -> Unit): Long {
        val tmp = File(dest.absolutePath + ".part")
        val conn = (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = 30_000; readTimeout = 60_000; instanceFollowRedirects = true
        }
        try {
            conn.inputStream.use { input ->
                tmp.outputStream().use { out ->
                    val buf = ByteArray(64 * 1024)
                    var written = 0L; var lastEmit = 0L
                    while (true) {
                        val n = input.read(buf); if (n < 0) break
                        out.write(buf, 0, n); written += n
                        if (written - lastEmit >= 1_000_000L) { lastEmit = written; onChunk(written) }
                    }
                    onChunk(written)
                }
            }
            if (!tmp.renameTo(dest)) { tmp.copyTo(dest, overwrite = true); tmp.delete() }
            return dest.length()
        } catch (e: Throwable) {
            tmp.delete(); throw e
        } finally {
            conn.disconnect()
        }
    }

    fun delete() {
        modelFile.delete(); lexiconFile.delete(); tokensFile.delete()
        _progress.value = null
    }

    private companion object {
        const val BASE = "https://huggingface.co/csukuangfj/vits-ljs/resolve/main/"
    }
}
