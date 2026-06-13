package com.privateai.gallery.voice

import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Downloads + tracks the Silero VAD model (single ~1.8 MB onnx) used for
 * hands-free turn detection in voice mode. Tiny enough that we just fetch it
 * silently the first time voice mode is entered.
 */
@Singleton
class VadModelStore @Inject constructor(
    @ApplicationContext private val context: Context,
) {
    private val dir: File get() = File(context.filesDir, "vad").apply { mkdirs() }
    val modelFile: File get() = File(dir, "silero_vad.onnx")

    fun isReady(): Boolean = modelFile.exists() && modelFile.length() > 0

    suspend fun ensureDownloaded() = withContext(Dispatchers.IO) {
        if (isReady()) return@withContext
        val tmp = File(modelFile.absolutePath + ".part")
        val conn = (URL(URL_VAD).openConnection() as HttpURLConnection).apply {
            connectTimeout = 30_000; readTimeout = 60_000; instanceFollowRedirects = true
        }
        try {
            conn.inputStream.use { input -> tmp.outputStream().use { input.copyTo(it) } }
            if (!tmp.renameTo(modelFile)) { tmp.copyTo(modelFile, overwrite = true); tmp.delete() }
        } catch (e: Throwable) {
            tmp.delete(); throw e
        } finally {
            conn.disconnect()
        }
    }

    private companion object {
        const val URL_VAD = "https://huggingface.co/csukuangfj/vad/resolve/main/silero_vad.onnx"
    }
}
