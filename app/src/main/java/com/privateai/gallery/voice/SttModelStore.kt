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
 * Downloads + tracks the Whisper-tiny.en STT model (sherpa-onnx int8 build).
 *
 * Three files land in filesDir/stt/whisper-tiny/: encoder, decoder, tokens
 * (~101 MB total, one-time). Kept separate from the LLM model catalog since
 * STT is a different engine (sherpa-onnx, not llama.cpp / LiteRT-LM).
 */
@Singleton
class SttModelStore @Inject constructor(
    @ApplicationContext private val context: Context,
) {
    data class Progress(val downloadedBytes: Long, val totalBytes: Long, val done: Boolean)

    private val _progress = MutableStateFlow<Progress?>(null)
    val progress: StateFlow<Progress?> = _progress.asStateFlow()

    private val dir: File get() = File(context.filesDir, "stt/whisper-tiny").apply { mkdirs() }
    val encoderFile: File get() = File(dir, "encoder.int8.onnx")
    val decoderFile: File get() = File(dir, "decoder.int8.onnx")
    val tokensFile: File get() = File(dir, "tokens.txt")

    fun isReady(): Boolean =
        encoderFile.exists() && encoderFile.length() > 0 &&
            decoderFile.exists() && decoderFile.length() > 0 &&
            tokensFile.exists() && tokensFile.length() > 0

    /** Downloads the three model files if missing. Idempotent — already-present
     *  files are skipped. Emits aggregate progress. Throws on network failure. */
    suspend fun ensureDownloaded() = withContext(Dispatchers.IO) {
        if (isReady()) {
            _progress.value = Progress(0, 0, done = true)
            return@withContext
        }
        val targets = listOf(
            BASE + "tiny.en-encoder.int8.onnx" to encoderFile,
            BASE + "tiny.en-decoder.int8.onnx" to decoderFile,
            BASE + "tiny.en-tokens.txt" to tokensFile,
        )
        // Pre-compute total from Content-Length so the bar is accurate.
        var total = 0L
        for ((url, dest) in targets) {
            total += if (dest.exists() && dest.length() > 0) dest.length() else contentLength(url)
        }
        var soFar = 0L
        for ((url, dest) in targets) {
            if (dest.exists() && dest.length() > 0) { soFar += dest.length(); continue }
            soFar += downloadFile(url, dest) { chunk ->
                _progress.value = Progress(soFar + chunk, total, done = false)
            }
        }
        _progress.value = Progress(total, total, done = true)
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
                    var written = 0L
                    var lastEmit = 0L
                    while (true) {
                        val n = input.read(buf)
                        if (n < 0) break
                        out.write(buf, 0, n)
                        written += n
                        if (written - lastEmit >= 1_000_000L) { lastEmit = written; onChunk(written) }
                    }
                    onChunk(written)
                }
            }
            if (!tmp.renameTo(dest)) {
                tmp.copyTo(dest, overwrite = true); tmp.delete()
            }
            return dest.length()
        } catch (e: Throwable) {
            tmp.delete()
            throw e
        } finally {
            conn.disconnect()
        }
    }

    fun delete() {
        encoderFile.delete(); decoderFile.delete(); tokensFile.delete()
        _progress.value = null
    }

    private companion object {
        // sherpa-onnx whisper-tiny.en int8 build, individual files (no tarball).
        const val BASE = "https://huggingface.co/csukuangfj/sherpa-onnx-whisper-tiny.en/resolve/main/"
    }
}
