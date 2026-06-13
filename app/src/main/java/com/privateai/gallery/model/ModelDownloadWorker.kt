package com.privateai.gallery.model

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.RandomAccessFile
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

class ModelDownloadWorker(ctx: Context, params: WorkerParameters) : CoroutineWorker(ctx, params) {

    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        val url = inputData.getString(KEY_URL) ?: return@withContext Result.failure()
        val destPath = inputData.getString(KEY_DEST) ?: return@withContext Result.failure()
        val expectedSha = inputData.getString(KEY_SHA) ?: return@withContext Result.failure()
        val totalBytes = inputData.getLong(KEY_SIZE, -1L)

        val dest = File(destPath)
        try {
            downloadResumable(url, dest, totalBytes)
            if (!sha256(dest).equals(expectedSha, ignoreCase = true)) {
                dest.delete()
                return@withContext Result.failure(workDataOf(KEY_ERROR to "checksum_mismatch"))
            }
            Result.success()
        } catch (e: Exception) {
            // Partial file is preserved on disk so the next attempt resumes.
            Result.retry()
        }
    }

    private fun downloadResumable(url: String, dest: File, totalBytes: Long) {
        val existing = if (dest.exists()) dest.length() else 0L
        if (totalBytes > 0 && existing == totalBytes) return
        val conn = (URL(url).openConnection() as HttpURLConnection).apply {
            if (existing > 0) setRequestProperty("Range", "bytes=$existing-")
            connectTimeout = 30_000
            readTimeout = 30_000
        }
        conn.inputStream.use { input ->
            RandomAccessFile(dest, "rw").use { out ->
                out.seek(existing)
                val buf = ByteArray(64 * 1024)
                var downloaded = existing
                while (true) {
                    val n = input.read(buf)
                    if (n < 0) break
                    out.write(buf, 0, n)
                    downloaded += n
                    if (totalBytes > 0) {
                        setProgressAsync(workDataOf(KEY_PROGRESS to (downloaded * 100 / totalBytes).toInt()))
                    }
                }
            }
        }
    }

    private fun sha256(file: File): String {
        val md = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { stream ->
            val buf = ByteArray(64 * 1024)
            while (true) {
                val n = stream.read(buf)
                if (n < 0) break
                md.update(buf, 0, n)
            }
        }
        return md.digest().joinToString("") { "%02x".format(it) }
    }

    companion object {
        const val KEY_URL = "url"; const val KEY_DEST = "dest"; const val KEY_SHA = "sha"
        const val KEY_SIZE = "size"; const val KEY_PROGRESS = "progress"; const val KEY_ERROR = "error"
    }
}
