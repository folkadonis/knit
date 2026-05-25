package com.privateai.gallery.ui

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.privateai.gallery.agent.AgentCatalog
import com.privateai.gallery.agent.AgentSpec
import com.privateai.gallery.inference.InferenceBackend
import com.privateai.gallery.inference.InferenceService
import com.privateai.gallery.inference.LoadedModelState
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
    data class ChoosingModel(val models: List<ModelSpec>, val downloadedIds: Set<String>) : AppState
    data class Downloading(val percent: Int, val downloadedBytes: Long, val totalBytes: Long) : AppState
    data object LoadingModel : AppState
    /** Model loaded; user is picking which agent (persona) to talk to. */
    data class ChoosingAgent(val agents: List<AgentSpec>) : AppState
    /** Model loaded and an agent is active; the chat screen is shown. */
    data class Chatting(val agent: AgentSpec) : AppState
    data class Error(val message: String) : AppState
}

@HiltViewModel
class MainViewModel @Inject constructor(
    @ApplicationContext private val context: Context,
    private val backend: InferenceBackend,
    private val loadedModel: LoadedModelState,
) : ViewModel() {

    private val _state = MutableStateFlow<AppState>(AppState.CheckingModel)
    val state: StateFlow<AppState> = _state.asStateFlow()

    private val prefs = context.getSharedPreferences("app_prefs", Context.MODE_PRIVATE)

    // Catalog entries that point at a real (non-placeholder) download URL.
    private val availableModels: List<ModelSpec> =
        ModelCatalog.loadFromAssets(context).filter { !it.downloadUrl.contains("REPLACE") }

    private val availableAgents: List<AgentSpec> = AgentCatalog.loadFromAssets(context)

    // The currently selected model. Null until the user picks one (or a persisted
    // selection is restored on init).
    private var modelSpec: ModelSpec? = null

    /** Display name of the currently selected/loaded model, for the chat top bar. */
    val currentModelName: String? get() = modelSpec?.displayName

    private fun fileFor(spec: ModelSpec): File =
        File(context.filesDir, "models/${spec.modelId}.gguf")

    private val modelFile: File?
        get() = modelSpec?.let { fileFor(it) }

    private fun savedModelId(): String? = prefs.getString("selected_model_id", null)

    private fun persistModelId(id: String) {
        prefs.edit().putString("selected_model_id", id).apply()
    }

    /** Ids of available models whose target file is fully downloaded (length matches). */
    private fun downloadedIds(): Set<String> =
        availableModels.filter { spec ->
            val f = fileFor(spec)
            f.exists() && f.length() == spec.fileSizeBytes
        }.map { it.modelId }.toSet()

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
            val savedId = savedModelId()
            val saved = availableModels.firstOrNull { it.modelId == savedId }
            val savedFile = saved?.let { fileFor(it) }
            if (saved != null && savedFile != null &&
                savedFile.exists() && savedFile.length() == saved.fileSizeBytes
            ) {
                modelSpec = saved
                loadModel()
            } else {
                _state.value = AppState.ChoosingModel(availableModels, downloadedIds())
            }
        }
    }

    /**
     * Picks a model. Persists the selection. If the file is already downloaded it
     * loads immediately; otherwise it starts the download (which loads on completion).
     */
    fun selectModel(spec: ModelSpec) {
        modelSpec = spec
        persistModelId(spec.modelId)
        val file = fileFor(spec)
        if (file.exists() && file.length() == spec.fileSizeBytes) {
            viewModelScope.launch { loadModel() }
        } else {
            startDownload()
        }
    }

    /**
     * Unloads the current model and returns to the model picker. Keeps the
     * foreground service alive (the process must stay up so the next model can load).
     */
    fun switchModel() {
        downloadJob?.cancel()
        viewModelScope.launch {
            try {
                withContext(Dispatchers.IO) { backend.unload() }
            } catch (e: Exception) {
                // Ignore unload failures; we're discarding the model anyway.
            }
            _state.value = AppState.ChoosingModel(availableModels, downloadedIds())
        }
    }

    /** Activates an agent and shows the chat screen. */
    fun selectAgent(agent: AgentSpec) {
        _state.value = AppState.Chatting(agent)
    }

    /** Returns to the agent picker without unloading the model. */
    fun backToAgents() {
        _state.value = AppState.ChoosingAgent(availableAgents)
    }

    /** Downloads the model (resumable), then loads it. */
    fun startDownload() {
        if (modelSpec == null) return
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
        val spec = modelSpec ?: return
        val dest = fileFor(spec)
        dest.parentFile?.mkdirs()
        val total = spec.fileSizeBytes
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

        val conn = (URL(spec.downloadUrl).openConnection() as HttpURLConnection).apply {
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
        val spec = modelSpec ?: run {
            _state.value = AppState.ChoosingModel(availableModels, downloadedIds())
            return
        }
        _state.value = AppState.LoadingModel
        try {
            withContext(Dispatchers.IO) {
                // Always unload first: when switching models, the backend may still
                // hold the previous one and load() would silently keep using it.
                if (backend.isLoaded()) backend.unload()
                backend.load(fileFor(spec).absolutePath, spec.contextLength)
            }
            loadedModel.family = spec.family
            _state.value = AppState.ChoosingAgent(availableAgents)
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
