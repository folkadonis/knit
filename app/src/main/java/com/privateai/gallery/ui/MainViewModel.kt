package com.privateai.gallery.ui

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.privateai.gallery.agent.AgentCatalog
import com.privateai.gallery.agent.AgentSpec
import com.privateai.gallery.data.ConversationStore
import com.privateai.gallery.data.ConversationSummary
import com.privateai.gallery.data.CustomAgentStore
import com.privateai.gallery.inference.InferenceBackend
import com.privateai.gallery.inference.InferenceService
import com.privateai.gallery.inference.LoadedModelState
import com.privateai.gallery.model.ModelCatalog
import com.privateai.gallery.model.ModelSpec
import com.privateai.gallery.model.SideloadedModelStore
import com.privateai.gallery.rag.KnowledgeAugmenter
import android.net.Uri
import android.provider.OpenableColumns
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.RandomAccessFile
import java.net.HttpURLConnection
import java.net.URL
import java.util.UUID
import javax.inject.Inject
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.decodeFromString

/** Which top-level tab is showing once a model is loaded. */
enum class MainTab { Home, Chats, Settings }

/** Top-level application state. Pre-load states have no bottom nav; post-load
 *  states (Tab + Chatting) share the loaded model. Chatting is a drill-in,
 *  not a tab — it temporarily replaces the tab strip. */
sealed interface AppState {
    data object CheckingModel : AppState
    /** First-launch welcome sequence — shown once, before the model picker. */
    data object Onboarding : AppState
    data class ChoosingModel(
        val models: List<ModelSpec>,
        val downloadedIds: Set<String>,
        /** Non-null when we bounced back here after a model failed to load,
         *  so the picker can show why before the user picks another. */
        val errorMessage: String? = null,
    ) : AppState
    data class Downloading(val percent: Int, val downloadedBytes: Long, val totalBytes: Long) : AppState
    data object LoadingModel : AppState
    /** Bottom-nav tab shell. The current tab decides what fills the body. */
    data class Tab(val current: MainTab) : AppState
    /** Drill-in chat for a single agent + a specific session. No bottom nav.
     *  [sessionId] of "" means "resume the most recent / default session". */
    data class Chatting(val agent: AgentSpec, val sessionId: String = "") : AppState
    /** Full-screen agent creation/editing form. [editing] is null for new agents. */
    data class CreatingAgent(val editing: AgentSpec? = null) : AppState
    /** Full-screen agent detail page. Back → Home; Chat → Chatting. */
    data class AgentDetail(val agent: AgentSpec) : AppState
    data class Error(val message: String) : AppState
}

@HiltViewModel
class MainViewModel @Inject constructor(
    @ApplicationContext private val context: Context,
    private val backend: InferenceBackend,
    private val loadedModel: LoadedModelState,
    private val sideloaded: SideloadedModelStore,
    private val conversations: ConversationStore,
    private val favoriteAgents: com.privateai.gallery.data.FavoriteAgents,
    private val customAgentStore: CustomAgentStore,
    private val knowledge: KnowledgeAugmenter,
    private val mcpSession: com.privateai.gallery.mcp.McpSessionManager,
    private val remoteConfig: com.privateai.gallery.inference.RemoteBackendConfig,
) : ViewModel() {

    /** Set of agent IDs the user has starred. UI sorts these to the top. */
    val favoriteAgentIds: StateFlow<Set<String>> = favoriteAgents.ids

    fun toggleFavoriteAgent(agentId: String) = favoriteAgents.toggle(agentId)

    /** Live list of user-created agents. Observe this in the UI for real-time updates. */
    val agents: StateFlow<List<AgentSpec>> = customAgentStore.agents

    private val _state = MutableStateFlow<AppState>(AppState.CheckingModel)
    val state: StateFlow<AppState> = _state.asStateFlow()

    private val prefs = context.getSharedPreferences("app_prefs", Context.MODE_PRIVATE)
    private val hfJson = Json { ignoreUnknownKeys = true }

    // Default OFF: don't gate first-run downloads on Wi-Fi. Users can opt in
    // via Settings if they want to protect mobile data on subsequent fetches.
    private val _wifiOnly = MutableStateFlow(prefs.getBoolean(KEY_WIFI_ONLY, false))
    val wifiOnly: StateFlow<Boolean> = _wifiOnly.asStateFlow()

    fun setWifiOnly(value: Boolean) {
        _wifiOnly.value = value
        prefs.edit().putBoolean(KEY_WIFI_ONLY, value).apply()
    }

    // Catalog entries with a real (non-placeholder) download URL.
    private val catalogModels: List<ModelSpec> =
        ModelCatalog.loadFromAssets(context).filter { !it.downloadUrl.contains("REPLACE") }

    /** Catalog + currently sideloaded models + the remote (laptop) model when
     *  it's enabled and configured. Recomputed on demand so the picker reflects
     *  sideload adds/removes and Settings changes immediately. */
    private fun availableModels(): List<ModelSpec> =
        catalogModels + sideloaded.models.value + listOfNotNull(remoteModelSpec())

    /** Synthetic ModelSpec for the laptop-hosted model — format "remote" routes
     *  the dispatcher to RemoteInferenceBackend. Null unless the user turned it
     *  on in Settings and filled in a server + model. */
    private fun remoteModelSpec(): ModelSpec? {
        val s = remoteConfig.current
        if (!s.enabled || !s.configured) return null
        return ModelSpec(
            modelId = REMOTE_MODEL_ID,
            displayName = "${s.model} · laptop",
            family = s.family,
            parametersB = 0.0,
            quantization = "remote",
            downloadUrl = "",
            fileSizeBytes = 0L,
            contextLength = com.privateai.gallery.inference.RemoteInferenceBackend.REMOTE_CONTEXT_TOKENS,
            checksumSha256 = "",
            minRamGb = 0.0,
            license = "",
            format = "remote",
        )
    }

    /** Look up an agent by id, for the Chats list which only has agent ids. */
    fun agentById(id: String): AgentSpec? = customAgentStore.agents.value.firstOrNull { it.agentId == id }

    /**
     * Resolves which session to open for an (agent, context). If a prior
     * session exists, returns its id so the chat resumes; otherwise returns
     * an empty string which the chat layer treats as "fresh session".
     */
    suspend fun resumeSessionId(agentId: String, contextKey: String): String =
        conversations.mostRecentSession(agentId, contextKey)?.sessionId ?: ""

    // The currently selected model. Null until the user picks one (or a persisted
    // selection is restored on init).
    private var modelSpec: ModelSpec? = null

    /** Display name of the currently selected/loaded model, for the chat top bar. */
    val currentModelName: String? get() = modelSpec?.displayName

    private fun fileFor(spec: ModelSpec): File =
        if (spec.hfRepo.isNotEmpty()) File(context.filesDir, "models/${spec.modelId}")
        else File(context.filesDir, "models/${spec.modelId}.task")

    private val modelFile: File?
        get() = modelSpec?.let { fileFor(it) }

    private fun savedModelId(): String? = prefs.getString("selected_model_id", null)

    private fun persistModelId(id: String) {
        prefs.edit().putString("selected_model_id", id).apply()
    }

    /** Ids of available models whose target file is fully downloaded.
     *  For catalog models with unknown size (fileSizeBytes==0) we only check existence. */
    private fun downloadedIds(): Set<String> =
        availableModels().filter { spec ->
            // Remote model has no local file — it's always "ready" when shown.
            if (spec.format == "remote") return@filter true
            val f = fileFor(spec)
            if (spec.hfRepo.isNotEmpty()) f.isDirectory && File(f, ".complete").exists()
            else f.exists() && if (spec.fileSizeBytes > 0L) f.length() == spec.fileSizeBytes else f.length() > 0L
        }.map { it.modelId }.toSet()

    private var downloadJob: Job? = null

    // Guards against starting the foreground service more than once if the flow
    // re-reaches Ready (e.g. retry/recheck while a model is already loaded).
    private var serviceStarted = false

    init {
        checkModel()
        refreshChats()
        // Remove DB sessions that belong to agents no longer in the catalog
        // (e.g. the 9 default agents that were cleared out). Runs once at startup;
        // harmless if the set is already clean.
        viewModelScope.launch {
            val knownIds = customAgentStore.agents.value.map { it.agentId }.toSet()
            conversations.deleteOrphanedSessions(knownIds)
        }
        // Connect any user-enabled MCP servers so their tools are available to
        // agents. No-op (clears tools) while the global switch is off — the
        // default — so a fresh install does zero network here.
        viewModelScope.launch {
            runCatching { mcpSession.refresh() }
        }
    }

    /** Re-runs the initial presence check. */
    fun retry() = checkModel()

    /** Marks onboarding done and proceeds to the model picker. */
    fun finishOnboarding() {
        prefs.edit().putBoolean(KEY_ONBOARDING_DONE, true).apply()
        _state.value = AppState.ChoosingModel(availableModels(), downloadedIds())
    }

    private fun checkModel() {
        downloadJob?.cancel()
        _state.value = AppState.CheckingModel
        viewModelScope.launch {
            val savedId = savedModelId()
            val saved = availableModels().firstOrNull { it.modelId == savedId }
            val savedFile = saved?.let { fileFor(it) }
            if (saved != null && savedFile != null && (
                if (saved.hfRepo.isNotEmpty()) savedFile.isDirectory && File(savedFile, ".complete").exists()
                else savedFile.exists() && if (saved.fileSizeBytes > 0L) savedFile.length() == saved.fileSizeBytes else savedFile.length() > 0L
            )) {
                modelSpec = saved
                loadModel()
            } else if (!prefs.getBoolean(KEY_ONBOARDING_DONE, false)) {
                _state.value = AppState.Onboarding
            } else {
                _state.value = AppState.ChoosingModel(availableModels(), downloadedIds())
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
        // Remote model: nothing to download — it lives on the laptop. Load
        // straight away (connection errors surface at load/generate).
        if (spec.format == "remote") {
            viewModelScope.launch { loadModel() }
            return
        }
        val file = fileFor(spec)
        val ready = if (spec.hfRepo.isNotEmpty()) file.isDirectory && File(file, ".complete").exists()
                    else file.exists() && if (spec.fileSizeBytes > 0L) file.length() == spec.fileSizeBytes else file.length() > 0L
        if (ready) {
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
        // Forget the agent selection too — when the user comes back from
        // picking a different model, they should see the agent picker
        // (different model can behave very differently per agent).
        prefs.edit().remove(KEY_SELECTED_AGENT).apply()
        viewModelScope.launch {
            try {
                withContext(Dispatchers.IO) { backend.unload() }
            } catch (e: Exception) {
                // Ignore unload failures; we're discarding the model anyway.
            }
            _state.value = AppState.ChoosingModel(availableModels(), downloadedIds())
        }
    }

    /** Activates an agent and ALWAYS opens a fresh, empty chat. Past chats stay
     *  in the Chats tab (reopen them via [openChat] on purpose). A non-empty
     *  sessionId tells the chat screen to skip resume and start clean. */
    fun selectAgent(agent: AgentSpec) {
        prefs.edit().putString(KEY_SELECTED_AGENT, agent.agentId).apply()
        _state.value = AppState.Chatting(agent, sessionId = java.util.UUID.randomUUID().toString())
    }

    /** Opens the detail page for an agent. Tap "Chat" on that screen to enter chat. */
    fun showAgentDetail(agent: AgentSpec) {
        _state.value = AppState.AgentDetail(agent)
    }

    /** Returns to Home from the agent detail page. */
    fun backFromAgentDetail() {
        _state.value = AppState.Tab(MainTab.Home)
    }

    /** True if [agentId] is one of the pre-seeded built-in agents (not user-created). */
    /** True for agents that ship as core defaults and shouldn't be deletable.
     *  Other seeded "starter" agents (Researcher, Engineer, Tax Helper, etc.)
     *  can be removed by the user; this gate only protects Quick Chat, Email
     *  Triage, and Doc Q&A. */
    fun isBuiltinAgent(agentId: String): Boolean =
        agentId in com.privateai.gallery.data.CustomAgentStore.DEFAULT_AGENT_IDS

    /** Starts a fresh session within the currently active chat. */
    fun startNewSession() {
        val current = _state.value as? AppState.Chatting ?: return
        _state.value = current.copy(sessionId = java.util.UUID.randomUUID().toString())
    }

    /** Returns to the Home tab without unloading the model. Forgets the
     *  persisted selection so the next launch shows Home rather than auto-
     *  resuming the same chat. */
    fun backToAgents() {
        prefs.edit().remove(KEY_SELECTED_AGENT).apply()
        _state.value = AppState.Tab(MainTab.Home)
    }

    /** Opens the agent creation form for a new agent. */
    fun startCreatingAgent() {
        _state.value = AppState.CreatingAgent(editing = null)
    }

    /** Opens the agent editing form pre-filled with [agent]. */
    fun startEditingAgent(agent: AgentSpec) {
        _state.value = AppState.CreatingAgent(editing = agent)
    }

    /** Back-press / cancel from the agent creation form — discard any
     *  in-progress draft and return to Home. */
    fun cancelCreatingAgent() {
        _state.value = AppState.Tab(MainTab.Home)
    }

    /**
     * Persists a new or edited agent and its optional knowledge text.
     * Knowledge is written to `files/agent_kb/<agentId>.txt` so
     * [KnowledgeAugmenter] can serve it on the next chat turn.
     */
    fun saveAgent(spec: AgentSpec, knowledgeText: String?, isEdit: Boolean) {
        if (knowledgeText != null) {
            val dir = File(context.filesDir, "agent_kb")
            dir.mkdirs()
            File(dir, "${spec.agentId}.txt").writeText(knowledgeText)
            knowledge.invalidateCache(spec.agentId)
        }
        if (isEdit) customAgentStore.update(spec) else customAgentStore.add(spec)
        _state.value = AppState.Tab(MainTab.Home)
    }

    /** Removes a custom agent and its knowledge file, then returns to Home. */
    fun deleteAgent(agentId: String) {
        customAgentStore.remove(agentId)
        knowledge.invalidateCache(agentId)
        File(context.filesDir, "agent_kb/$agentId.txt").delete()
        favoriteAgents.remove(agentId)
        _state.value = AppState.Tab(MainTab.Home)
    }

    /** Reads a document URI as plain text on IO dispatcher. Returns null on error. */
    suspend fun readKnowledgeFile(uri: Uri): String? = withContext(Dispatchers.IO) {
        runCatching {
            context.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }
        }.getOrNull()
    }

    /** Exposes the knowledge cache dir so the UI can check for existing files. */
    fun getKnowledgeDir(): java.io.File = File(context.filesDir, "agent_kb")

    /** Exposes the knowledge augmenter so the UI can call invalidateCache. */
    val knowledgeAugmenter: KnowledgeAugmenter get() = knowledge

    /** Switches the active bottom-nav tab. Triggers a refresh of the chats
     *  list when navigating into Chats so the list reflects whatever the
     *  user did in chat since the last visit. */
    fun selectTab(tab: MainTab) {
        _state.value = AppState.Tab(tab)
        if (tab == MainTab.Chats) refreshChats()
    }

    /** Live, Room-backed chat list. Re-emits on every conversation table
     *  insert/update/delete (including the touch inside ConversationStore.append),
     *  so Home's briefing and the Chats tab stay current without manual refreshes. */
    val chats: StateFlow<List<ConversationSummary>> = conversations.observeConversations()
        .stateIn(viewModelScope, kotlinx.coroutines.flow.SharingStarted.Eagerly, emptyList())

    /** Summary surfaced on the Home tab's briefing card. */
    data class Briefing(
        val totalChats: Int,
        val agentsUsed: Int,
        val mostRecent: ConversationSummary?,
        val mostRecentAgentName: String?,
    )

    val briefing: StateFlow<Briefing> = chats
        .map { list ->
            val mostRecent = list.firstOrNull()
            Briefing(
                totalChats = list.size,
                agentsUsed = list.map { it.agentId }.distinct().size,
                mostRecent = mostRecent,
                mostRecentAgentName = mostRecent?.agentId?.let { agentById(it)?.name },
            )
        }
        .stateIn(viewModelScope, kotlinx.coroutines.flow.SharingStarted.Eagerly, Briefing(0, 0, null, null))

    /** No-op now that chats is a live Flow. Kept so older call sites don't
     *  need to be ripped out — they're harmless. */
    fun refreshChats() = Unit

    /** Opens a specific session from the Chats tab. */
    fun openChat(summary: ConversationSummary) {
        val agent = agentById(summary.agentId) ?: return
        prefs.edit().putString(KEY_SELECTED_AGENT, agent.agentId).apply()
        _state.value = AppState.Chatting(agent, sessionId = summary.sessionId)
    }

    /** Renames a session. The live chats Flow re-emits automatically. */
    fun renameConversation(summary: ConversationSummary, newTitle: String) {
        val title = newTitle.trim()
        if (title.isEmpty()) return
        viewModelScope.launch {
            conversations.setTitle(summary.agentId, summary.contextKey, summary.sessionId, title)
        }
    }

    /** Deletes one session thread and refreshes the chats list. */
    fun deleteConversation(summary: ConversationSummary) {
        viewModelScope.launch {
            conversations.deleteSession(summary.agentId, summary.contextKey, summary.sessionId)
            refreshChats()
        }
    }

    /** Backwards-compat entry point used by older call sites: opens the
     *  Settings tab if a model is loaded. */
    fun openSettings() {
        _state.value = AppState.Tab(MainTab.Settings)
    }

    /** Backwards-compat: closes settings → returns to Home (or the model
     *  picker if there's no loaded model). */
    fun closeSettings() {
        _state.value = if (modelSpec != null) {
            AppState.Tab(MainTab.Home)
        } else {
            AppState.ChoosingModel(availableModels(), downloadedIds())
        }
    }

    /**
     * Total bytes used by downloaded model files. Cheap to compute on demand
     * (a handful of File.length() calls), so we don't bother to cache.
     */
    fun downloadedModelsTotalBytes(): Long =
        availableModels().sumOf { spec ->
            val f = fileFor(spec)
            if (spec.hfRepo.isNotEmpty()) {
                if (f.isDirectory) f.walkTopDown().filter { it.isFile }.sumOf { it.length() } else 0L
            } else {
                if (f.exists()) f.length() else 0L
            }
        }

    /**
     * Deletes every downloaded model file and forgets the saved selection.
     * Unloads the active model and returns to the model picker. Conversations
     * and the imported document are untouched.
     */
    fun wipeAllModelFiles() {
        downloadJob?.cancel()
        viewModelScope.launch {
            try {
                withContext(Dispatchers.IO) { backend.unload() }
            } catch (e: Exception) { /* ignore */ }
            withContext(Dispatchers.IO) {
                availableModels().forEach { spec ->
                    val f = fileFor(spec)
                    if (f.isDirectory) f.deleteRecursively() else f.delete()
                }
                File(context.filesDir, "models").listFiles()?.forEach { it.deleteRecursively() }
            }
            sideloaded.clearAll()
            modelSpec = null
            prefs.edit().remove("selected_model_id").apply()
            _state.value = AppState.ChoosingModel(availableModels(), downloadedIds())
        }
    }

    /**
     * Removes a single model: deletes its .gguf, unregisters it if it was
     * sideloaded, unloads the backend if this was the active model, and
     * refreshes the picker state.
     */
    fun removeModel(modelId: String) {
        downloadJob?.cancel()
        viewModelScope.launch {
            val wasActive = modelSpec?.modelId == modelId
            if (wasActive) {
                try {
                    withContext(Dispatchers.IO) { backend.unload() }
                } catch (e: Exception) { /* ignore */ }
                modelSpec = null
                prefs.edit().remove("selected_model_id").apply()
            }
            withContext(Dispatchers.IO) {
                val spec = availableModels().firstOrNull { it.modelId == modelId }
                spec?.let { s -> val f = fileFor(s); if (f.isDirectory) f.deleteRecursively() else f.delete() }
            }
            if (modelId.startsWith("sideloaded-")) {
                sideloaded.remove(modelId)
            }
            _state.value = AppState.ChoosingModel(availableModels(), downloadedIds())
        }
    }

    /**
     * Imports a user-picked .gguf file as a usable model. Copies the bytes
     * to private storage, registers it, and auto-loads it. Surfaces progress
     * via the existing [AppState.Downloading] state (same shape; semantically
     * a copy from disk rather than an HTTP fetch).
     */
    fun sideloadModel(uri: Uri) {
        if (downloadJob?.isActive == true) return
        downloadJob = viewModelScope.launch {
            try {
                val displayName = resolveDisplayName(uri)
                _state.value = AppState.Downloading(percent = 0, downloadedBytes = 0, totalBytes = 0)
                val spec = sideloaded.sideload(uri, displayName) { copied, total ->
                    val percent = if (total > 0) (copied * 100 / total).toInt() else 0
                    _state.value = AppState.Downloading(
                        percent = percent,
                        downloadedBytes = copied,
                        totalBytes = total.coerceAtLeast(copied),
                    )
                }
                modelSpec = spec
                persistModelId(spec.modelId)
                loadModel()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _state.value = AppState.Error(e.message ?: "Couldn't load that file.")
            }
        }
    }

    private fun resolveDisplayName(uri: Uri): String {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) {
                val name = c.getString(0)
                if (!name.isNullOrBlank()) return name
            }
        }
        return uri.lastPathSegment?.substringAfterLast('/') ?: "model.task"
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
                _state.value = AppState.Error(e.message ?: "Couldn't finish the download.")
            }
        }
    }

    private suspend fun downloadResumable() {
        val spec = modelSpec ?: return
        if (spec.hfRepo.isNotEmpty()) downloadMlcModel(spec) else downloadSingleFile(spec)
    }

    private suspend fun downloadSingleFile(spec: ModelSpec) {
        if (_wifiOnly.value && !isOnWifi()) {
            throw IllegalStateException("Wi-Fi only is on. Connect to Wi-Fi, or turn it off in Settings.")
        }
        val dest = fileFor(spec)
        dest.parentFile?.mkdirs()
        try {
            streamToFile(spec.downloadUrl, spec, dest)
        } catch (e: java.net.UnknownHostException) {
            // The primary host can't be resolved on this network — huggingface.co is
            // blocked or DNS-poisoned on some ISPs/regions. Retry the identical path on
            // the community mirror, which serves the same files.
            val mirror = mirrorUrlFor(spec.downloadUrl) ?: throw e
            streamToFile(mirror, spec, dest)
        } catch (e: java.net.ConnectException) {
            // Host resolves but the socket is refused/blocked — same mitigation.
            val mirror = mirrorUrlFor(spec.downloadUrl) ?: throw e
            streamToFile(mirror, spec, dest)
        }
    }

    /**
     * Rewrites a huggingface.co URL to the hf-mirror.com mirror (identical paths).
     * Matches the host exactly (not a substring) so only genuine HF URLs are rewritten,
     * and rebuilds the URL by host substitution rather than blind string replace.
     */
    private fun mirrorUrlFor(url: String): String? {
        val parsed = try { URL(url) } catch (e: Exception) { return null }
        if (!parsed.host.equals("huggingface.co", ignoreCase = true)) return null
        return URL(parsed.protocol, "hf-mirror.com", parsed.port, parsed.file).toString()
    }

    /** Streams [url] into [dest], resuming from any partial bytes already on disk. */
    private fun streamToFile(url: String, spec: ModelSpec, dest: File) {
        val catalogSize = spec.fileSizeBytes
        // Resume from wherever we left off, regardless of whether we know the total.
        var existing = if (dest.exists()) dest.length() else 0L
        if (catalogSize > 0L && existing > catalogSize) {
            dest.delete()
            existing = 0L
        }
        if (catalogSize > 0L && existing == catalogSize) return

        _state.value = AppState.Downloading(
            percent = if (catalogSize > 0) (existing * 100 / catalogSize).toInt() else 0,
            downloadedBytes = existing,
            totalBytes = catalogSize,
        )

        val conn = (URL(url).openConnection() as HttpURLConnection).apply {
            if (existing > 0) setRequestProperty("Range", "bytes=$existing-")
            connectTimeout = 30_000
            readTimeout = 30_000
            instanceFollowRedirects = true
        }
        try {
            conn.inputStream.use { input ->
                // Use Content-Length from response to show real progress when catalog size unknown.
                val responseLen = conn.contentLengthLong
                val total = when {
                    catalogSize > 0L -> catalogSize
                    responseLen > 0L -> existing + responseLen  // Range responses give remaining bytes
                    else -> 0L
                }
                if (total > 0L && total != catalogSize) {
                    _state.value = AppState.Downloading(
                        percent = if (total > 0) (existing * 100 / total).toInt() else 0,
                        downloadedBytes = existing,
                        totalBytes = total,
                    )
                }
                RandomAccessFile(dest, "rw").use { out ->
                    out.seek(existing)
                    val buf = ByteArray(64 * 1024)
                    var downloaded = existing
                    var lastEmitted = existing
                    while (true) {
                        if (downloadJob?.isActive == false) throw CancellationException()
                        val n = input.read(buf)
                        if (n < 0) break
                        out.write(buf, 0, n)
                        downloaded += n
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
    }

    private suspend fun downloadMlcModel(spec: ModelSpec) {
        if (_wifiOnly.value && !isOnWifi()) {
            throw IllegalStateException("Wi-Fi only is on. Connect to Wi-Fi, or turn it off in Settings.")
        }
        val destDir = fileFor(spec)
        withContext(Dispatchers.IO) { destDir.mkdirs() }

        val files = withContext(Dispatchers.IO) { fetchHfFileTree(spec.hfRepo) }
        val total = files.sumOf { it.size }
        var overallDownloaded = 0L

        _state.value = AppState.Downloading(0, 0, total)

        for (fileEntry in files) {
            if (downloadJob?.isActive == false) throw CancellationException()
            val dest = File(destDir, fileEntry.path)
            withContext(Dispatchers.IO) { dest.parentFile?.mkdirs() }

            val existingBytes = withContext(Dispatchers.IO) {
                if (dest.exists() && fileEntry.size > 0) dest.length() else 0L
            }

            if (existingBytes == fileEntry.size && fileEntry.size > 0) {
                overallDownloaded += fileEntry.size
                _state.value = AppState.Downloading(
                    percent = if (total > 0) (overallDownloaded * 100 / total).toInt() else 0,
                    downloadedBytes = overallDownloaded,
                    totalBytes = total,
                )
                continue
            }

            overallDownloaded += existingBytes
            val fileUrl = "https://huggingface.co/${spec.hfRepo}/resolve/main/${fileEntry.path}"
            val writtenBytes = withContext(Dispatchers.IO) {
                downloadFileSegment(fileUrl, dest, existingBytes, overallDownloaded, total)
            }
            overallDownloaded += writtenBytes
            _state.value = AppState.Downloading(
                percent = if (total > 0) (overallDownloaded * 100 / total).toInt() else 0,
                downloadedBytes = overallDownloaded,
                totalBytes = total,
            )
        }

        withContext(Dispatchers.IO) { File(destDir, ".complete").createNewFile() }
    }

    private fun fetchHfFileTree(hfRepo: String): List<HfFileEntry> {
        val url = "https://huggingface.co/api/models/$hfRepo/tree/main?limit=1000"
        val conn = URL(url).openConnection() as HttpURLConnection
        conn.connectTimeout = 30_000
        conn.readTimeout = 60_000
        return try {
            val body = conn.inputStream.bufferedReader().readText()
            hfJson.decodeFromString<List<HfFileEntry>>(body).filter { it.type == "file" }
        } finally {
            conn.disconnect()
        }
    }

    private fun downloadFileSegment(
        url: String,
        dest: File,
        skip: Long,
        overallBase: Long,
        overallTotal: Long,
    ): Long {
        var written = 0L
        val conn = (URL(url).openConnection() as HttpURLConnection).apply {
            if (skip > 0) setRequestProperty("Range", "bytes=$skip-")
            connectTimeout = 30_000
            readTimeout = 30_000
            instanceFollowRedirects = true
        }
        try {
            conn.inputStream.use { input ->
                RandomAccessFile(dest, "rw").use { out ->
                    out.seek(skip)
                    val buf = ByteArray(64 * 1024)
                    var lastEmitted = overallBase
                    while (true) {
                        if (downloadJob?.isActive == false) throw CancellationException()
                        val n = input.read(buf)
                        if (n < 0) break
                        out.write(buf, 0, n)
                        written += n
                        val nowOverall = overallBase + written
                        if (overallTotal > 0 && nowOverall - lastEmitted >= 1_000_000L) {
                            lastEmitted = nowOverall
                            _state.value = AppState.Downloading(
                                percent = (nowOverall * 100 / overallTotal).toInt(),
                                downloadedBytes = nowOverall,
                                totalBytes = overallTotal,
                            )
                        }
                    }
                }
            }
        } finally {
            conn.disconnect()
        }
        return written
    }

    private suspend fun loadModel() {
        val spec = modelSpec ?: run {
            _state.value = AppState.ChoosingModel(availableModels(), downloadedIds())
            return
        }
        _state.value = AppState.LoadingModel
        try {
            withContext(Dispatchers.IO) {
                // Always unload first: when switching models, the backend may still
                // hold the previous one and load() would silently keep using it.
                if (backend.isLoaded()) backend.unload()
                // The dispatcher picks llama.cpp (gguf) vs LiteRT-LM (task) by spec.format.
                (backend as? com.privateai.gallery.inference.DispatchingInferenceBackend)?.apply {
                    setFormat(spec.format)
                    setVision(spec.vision)
                }
                val mlcPath = if (spec.hfRepo.isNotEmpty()) "${fileFor(spec).absolutePath}|${spec.modelLib}"
                              else fileFor(spec).absolutePath
                backend.load(mlcPath, spec.contextLength)
            }
            loadedModel.family = spec.family
            // Matches llama.cpp's effective context cap (coerceIn 512..8192); LiteRT
            // also coerces to >=1024. The ContextBudgeter trims prompts to this.
            loadedModel.contextTokens = spec.contextLength.coerceIn(512, 8192)
            // Re-open the last-used agent if one is persisted and still present,
            // but in a FRESH chat (a new session id) — never the old thread. Past
            // chats live in the Chats tab. First-time users (or anyone who backed
            // out via the chat's Agents button) get the picker.
            val savedAgentId = prefs.getString(KEY_SELECTED_AGENT, null)
            val savedAgent = savedAgentId?.let { id -> customAgentStore.agents.value.firstOrNull { it.agentId == id } }
            _state.value = if (savedAgent != null) {
                AppState.Chatting(savedAgent, sessionId = java.util.UUID.randomUUID().toString())
            } else {
                AppState.Tab(MainTab.Home)
            }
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
            // Loading failed (corrupt/unsupported file, OOM, wrong format). Bounce
            // back to the model picker so the user can choose a different model,
            // and forget this selection so we don't auto-retry the broken one on
            // next launch (which would trap them in a load→fail loop).
            modelSpec = null
            prefs.edit().remove("selected_model_id").apply()
            val why = e.message?.takeIf { it.isNotBlank() } ?: "Couldn't load that model."
            _state.value = AppState.ChoosingModel(
                availableModels(), downloadedIds(),
                errorMessage = "$why  Pick a different model.",
            )
        }
    }

    private fun isOnWifi(): Boolean {
        val cm = context.getSystemService(ConnectivityManager::class.java) ?: return false
        val net = cm.activeNetwork ?: return false
        val caps = cm.getNetworkCapabilities(net) ?: return false
        return caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)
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

    private companion object {
        const val KEY_WIFI_ONLY = "wifi_only_downloads"
        const val KEY_SELECTED_AGENT = "selected_agent_id"
        const val KEY_ONBOARDING_DONE = "onboarding_done"
        const val REMOTE_MODEL_ID = "remote-ollama"
    }
}

@Serializable
private data class HfFileEntry(
    val type: String = "file",
    val path: String,
    val size: Long = 0L,
)
