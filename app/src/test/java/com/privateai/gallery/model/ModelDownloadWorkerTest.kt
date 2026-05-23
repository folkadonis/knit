package com.privateai.gallery.model

import androidx.test.core.app.ApplicationProvider
import androidx.work.ListenableWorker
import androidx.work.testing.TestListenableWorkerBuilder
import androidx.work.workDataOf
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okio.Buffer
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File
import java.security.MessageDigest

@RunWith(RobolectricTestRunner::class)
class ModelDownloadWorkerTest {

    private fun sha256(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }

    @Test
    fun downloadsAndVerifiesChecksum() = runBlocking {
        val ctx = ApplicationProvider.getApplicationContext<android.content.Context>()
        val payload = "hello-model-bytes".toByteArray()
        val sha = sha256(payload)
        val server = MockWebServer().apply {
            enqueue(MockResponse().setBody(Buffer().write(payload)))
            start()
        }
        val url = server.url("/model.gguf").toString()
        val dest = File(ctx.cacheDir, "test.gguf").apply { delete() }

        val worker = TestListenableWorkerBuilder<ModelDownloadWorker>(ctx)
            .setInputData(workDataOf(
                ModelDownloadWorker.KEY_URL to url,
                ModelDownloadWorker.KEY_DEST to dest.absolutePath,
                ModelDownloadWorker.KEY_SHA to sha,
                ModelDownloadWorker.KEY_SIZE to payload.size.toLong(),
            )).build()

        val result = worker.doWork()
        server.shutdown()

        assertThat(result).isEqualTo(ListenableWorker.Result.success())
        assertThat(dest.readBytes()).isEqualTo(payload)
    }

    @Test
    fun failsOnChecksumMismatch() = runBlocking {
        val ctx = ApplicationProvider.getApplicationContext<android.content.Context>()
        val payload = "some-bytes".toByteArray()
        val server = MockWebServer().apply {
            enqueue(MockResponse().setBody(Buffer().write(payload)))
            start()
        }
        val url = server.url("/model.gguf").toString()
        val dest = File(ctx.cacheDir, "bad.gguf").apply { delete() }

        val worker = TestListenableWorkerBuilder<ModelDownloadWorker>(ctx)
            .setInputData(workDataOf(
                ModelDownloadWorker.KEY_URL to url,
                ModelDownloadWorker.KEY_DEST to dest.absolutePath,
                ModelDownloadWorker.KEY_SHA to "deadbeef",
                ModelDownloadWorker.KEY_SIZE to payload.size.toLong(),
            )).build()

        val result = worker.doWork()
        server.shutdown()

        assertThat(result).isEqualTo(ListenableWorker.Result.failure(
            workDataOf(ModelDownloadWorker.KEY_ERROR to "checksum_mismatch")))
        assertThat(dest.exists()).isFalse()
    }
}
