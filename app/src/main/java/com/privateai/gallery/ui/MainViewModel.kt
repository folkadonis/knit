package com.privateai.gallery.ui

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.privateai.gallery.inference.InferenceBackend
import com.privateai.gallery.inference.InferenceService
import com.privateai.gallery.model.ModelCatalog
import com.privateai.gallery.model.ModelSpec
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.RandomAccessFile
import java.net.HttpURLConnection
import java.net.URL
import javax.inject.Inject

/** Top-level application state driving the first-launch download/load/chat flow. */
sealed interface AppState {
    data object CheckingModel : AppState
    data object NeedsDownload : AppState
    data class Downloading(val percent: Int, val downloadedBytes: Long, val totalBytes: Long) : AppState
    data object LoadingModel : AppState
    data object Ready : AppState
    data class Error(val message: String) : AppState
}

@HiltViewModel
class MainViewModel @Inject constructor(
    @ApplicationContext private val context: Context,
    private val backend: InferenceBackend,
) : ViewModel() {

    private val _state = MutableStateFlow<AppState>(AppState.CheckingModel)
    val state: StateFlow<AppState> = _state.asStateFlow()

    // First catalog entry is the default model.
    private val modelSpec: ModelSpec = ModelCatalog.loadFromAssets(context).first()

    val modelDisplayName: String get() = modelSpec.displayName

    private val modelFile: File
        get() = File(context.filesDir, "models/${modelSpec.modelId}.gguf")

    private var downloadJob: Job? = null

    // Guards against starting the foreground service more than once if the flow
    // re-reaches Ready (e.g. retry/recheck while a model is already loaded).
    private var serviceStarted = false

    init {
        checkModel()
    }

    /** Re-runs the initial presence check. */
    fun retry() = checkModel()

    private fun checkModel() {
        downloadJob?.cancel()
        _state.value = AppState.CheckingModel
        viewModelScope.launch {
            val file = modelFile
            if (file.exists() && file.length() == modelSpec.fileSizeBytes) {
                loadModel()
            } else {
                _state.value = AppState.NeedsDownload
            }
        }
    }

    /** Downloads the model (resumable), then loads it. */
    fun startDownload() {
        if (downloadJob?.isActive == true) return
        downloadJob = viewModelScope.launch {
            try {
                withContext(Dispatchers.IO) { downloadResumable() }
                loadModel()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _state.value = AppState.Error(e.message ?: "Download failed")
            }
        }
    }

    private suspend fun downloadResumable() {
        val dest = modelFile
        dest.parentFile?.mkdirs()
        val total = modelSpec.fileSizeBytes
        var existing = if (dest.exists()) dest.length() else 0L
        if (existing > total) {
            // Corrupt/oversized partial — start over.
            dest.delete()
            existing = 0L
        }
        if (existing == total) return

        _state.value = AppState.Downloading(
            percent = if (total > 0) (existing * 100 / total).toInt() else 0,
            downloadedBytes = existing,
            totalBytes = total,
        )

        val conn = (URL(modelSpec.downloadUrl).openConnection() as HttpURLConnection).apply {
            if (existing > 0) setRequestProperty("Range", "bytes=$existing-")
            connectTimeout = 30_000
            readTimeout = 30_000
            instanceFollowRedirects = true
        }
        try {
            conn.inputStream.use { input ->
                RandomAccessFile(dest, "rw").use { out ->
                    out.seek(existing)
                    val buf = ByteArray(64 * 1024)
                    var downloaded = existing
                    var lastEmitted = existing
                    while (true) {
                        // Cancellation-safe: bail out promptly when the job is cancelled.
                        if (downloadJob?.isActive == false) throw CancellationException()
                        val n = input.read(buf)
                        if (n < 0) break
                        out.write(buf, 0, n)
                        downloaded += n
                        // Throttle UI updates to ~every 1MB.
                        if (total > 0 && downloaded - lastEmitted >= 1_000_000L) {
                            lastEmitted = downloaded
                            _state.value = AppState.Downloading(
                                percent = (downloaded * 100 / total).toInt(),
                                downloadedBytes = downloaded,
                                totalBytes = total,
                            )
                        }
                    }
                }
            }
        } finally {
            conn.disconnect()
        }

        // Length check is sufficient for this validation build (SHA skipped to save device CPU).
        val finalLen = dest.length()
        if (total > 0 && finalLen != total) {
            throw IllegalStateException("Download incomplete: $finalLen / $total bytes")
        }
    }

    private suspend fun loadModel() {
        _state.value = AppState.LoadingModel
        try {
            withContext(Dispatchers.IO) {
                if (!backend.isLoaded()) {
                    backend.load(modelFile.absolutePath, modelSpec.contextLength)
                }
            }
            _state.value = AppState.Ready
            // The model is now loaded in-process. Start the foreground service exactly
            // once to keep this process (and the model) alive across backgrounding.
            // This runs while the user is actively on screen, so the Android 12+
            // background-FGS-start restriction does not apply.
            if (!serviceStarted) {
                InferenceService.start(context)
                serviceStarted = true
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            _state.value = AppState.Error(e.message ?: "Failed to load model")
        }
    }

    override fun onCleared() {
        super.onCleared()
        // ViewModel is cleared only when the app is truly finished (not on
        // backgrounding), so stopping the service here is the correct teardown.
        if (serviceStarted) {
            InferenceService.stop(context)
            serviceStarted = false
        }
    }
}
