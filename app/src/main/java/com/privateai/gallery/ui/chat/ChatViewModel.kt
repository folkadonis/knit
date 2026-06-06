package com.privateai.gallery.ui.chat

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.privateai.gallery.data.ConversationStore
import com.privateai.gallery.inference.ChatTemplates
import com.privateai.gallery.inference.InferenceBackend
import com.privateai.gallery.inference.LoadedModelState
import com.privateai.gallery.rag.KnowledgeAugmenter
import com.privateai.gallery.tools.CloudToolsAccess
import com.privateai.gallery.tools.ToolCallParser
import com.privateai.gallery.tools.ToolRegistry
import com.privateai.gallery.tools.ARTIFACTS_PROMPT_ADDENDUM
import com.privateai.gallery.tools.ON_DEVICE_TOOLS_ADDENDUM
import com.privateai.gallery.tools.WEB_SEARCH_PROMPT_ADDENDUM
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import javax.inject.Inject

data class ChatMessage(
    val role: String,
    val content: String,
    /** Wall-clock milliseconds the model spent generating this reply. Null for user turns or while still streaming. */
    val latencyMs: Long? = null,
    /** Tokens (model-side stream chunks) emitted to produce this reply. Null for user turns or while still streaming. */
    val tokens: Int? = null,
    /** Time-to-first-token in ms — how long until the model emitted its first
     *  chunk (prompt-processing latency). In-memory only; not persisted. */
    val ttftMs: Long? = null,
)

/** A scoping triple identifying one chat session. */
internal data class SessionKey(val agentId: String, val contextKey: String, val sessionId: String)

data class ChatUiState(
    val messages: List<ChatMessage> = emptyList(),
    val generating: Boolean = false,
    /** Auto-generated title from the first user message; null until set. */
    val title: String? = null,
)

/**
 * Per-session conversation state.
 *
 * Sessions are keyed by (agentId, contextKey, sessionId). The first send into
 * an empty session auto-titles it from the user's text (first ~40 chars). The
 * UI is cleared at the *start* of [setAgent] so switching agents never
 * flashes the previous thread's messages on screen.
 */
@HiltViewModel
class ChatViewModel @Inject constructor(
    private val backend: InferenceBackend,
    private val store: ConversationStore,
    private val knowledge: KnowledgeAugmenter,
    private val loadedModel: LoadedModelState,
    private val tools: ToolRegistry,
    private val cloud: CloudToolsAccess,
    private val voicePrefs: com.privateai.gallery.voice.VoicePrefs,
    private val ttsModels: com.privateai.gallery.voice.TtsModelStore,
    private val synthesizer: com.privateai.gallery.voice.VoiceSynthesizer,
    private val voiceAssistant: com.privateai.gallery.voice.VoiceAssistant,
    private val generationSettings: com.privateai.gallery.inference.GenerationSettings,
) : ViewModel() {

    /** Reply text from the agent, for hands-free voice mode. */
    suspend fun voiceReply(text: String): String = sendAndAwaitReply(text)

    private val histories = mutableMapOf<SessionKey, MutableList<ChatMessage>>()
    private val titles = mutableMapOf<SessionKey, String?>()
    /** Per-session "use web search" toggle. Lives only in memory — flips off when the process dies. */
    private val webSearchPerSession = mutableMapOf<SessionKey, Boolean>()
    private var current: SessionKey? = null
    private var currentSystemPrompt: String = "You are a helpful assistant."
    private var currentUsesTools: Boolean = false
    /** Mirrors AgentSpec.skipGlobalToolAddendum for the currently-active session. */
    private var currentSkipGlobalToolAddendum: Boolean = false
    /** Mirrors AgentSpec.speaksReplies — when true, this agent reads replies aloud. */
    private var currentSpeaksReplies: Boolean = false

    private val _uiState = MutableStateFlow(ChatUiState())
    val uiState: StateFlow<ChatUiState> = _uiState.asStateFlow()

    private val _webSearchOn = MutableStateFlow(false)
    /** True when the active session has the in-chat web search toggle on. */
    val webSearchOn: StateFlow<Boolean> = _webSearchOn.asStateFlow()

    private val _expandedArtifact = MutableStateFlow<ArtifactContent?>(null)
    val expandedArtifact: StateFlow<ArtifactContent?> = _expandedArtifact.asStateFlow()

    fun expandArtifact(content: ArtifactContent) { _expandedArtifact.value = content }
    fun closeArtifact() { _expandedArtifact.value = null }

    /** Handle to the in-flight send() coroutine so [stop] can cancel it. */
    private var activeJob: Job? = null

    /**
     * Activates an (agent, context, session) conversation. Suspends so the
     * caller (a Compose LaunchedEffect) awaits the load before the user can
     * interact. The UI is cleared *immediately* before the suspend point so
     * the previous agent's messages never linger on screen.
     */
    suspend fun setAgent(
        agentId: String,
        systemPrompt: String,
        usesTools: Boolean = false,
        skipGlobalToolAddendum: Boolean = false,
        speaksReplies: Boolean = false,
        context: String = "",
        sessionId: String = "",
    ) {
        // Cancel any in-flight generation from the previous session immediately.
        // Without this the old job's finally block races with the new session's
        // state, causing generating=false to fire at the wrong time and
        // persisted turns to land in the wrong session's DB row.
        activeJob?.cancel()
        activeJob = null
        _expandedArtifact.value = null

        val key = SessionKey(agentId, context, sessionId)
        // When the conversation changes (different agent or a new chat), drop any
        // backend-held conversation state so this session starts with no
        // carried-over context. Stateful backends (LiteRT-LM) keep a KV cache
        // between turns; without this, a new chat would inherit the previous
        // one's history. Stateless backends (llama.cpp) treat it as a no-op.
        val sessionChanged = current != key
        if (sessionChanged) {
            runCatching { backend.resetSession() }
        }
        current = key
        currentSystemPrompt = systemPrompt
        currentUsesTools = usesTools
        currentSkipGlobalToolAddendum = skipGlobalToolAddendum
        currentSpeaksReplies = speaksReplies

        // Clear UI synchronously before any I/O so old messages never flash.
        _uiState.value = ChatUiState(messages = emptyList(), title = titles[key])
        _webSearchOn.value = webSearchPerSession[key] == true

        if (histories[key] == null) {
            val loaded = store.load(agentId, context, sessionId).map {
                ChatMessage(it.role, it.content, latencyMs = it.latencyMs, tokens = it.tokens)
            }
            histories[key] = loaded.toMutableList()
        }
        // Only push if this is still the active session (user may have
        // tapped elsewhere during the load).
        if (current == key) {
            _uiState.value = ChatUiState(messages = histories[key]!!.toList(), title = titles[key])
        }
    }

    /** Cancels the in-flight reply, if any. The partial text already streamed
     *  is preserved on screen and persisted (via [NonCancellable] cleanup). */
    fun stop() {
        activeJob?.cancel()
    }

    /** Renders the active session as a markdown transcript suitable for
     *  ACTION_SEND. Returns an empty string if no session is active or it has
     *  no turns yet. */
    fun shareableMarkdown(agentName: String): String {
        val key = current ?: return ""
        val history = histories[key].orEmpty()
        if (history.isEmpty()) return ""
        val title = titles[key] ?: "Untitled chat"
        return buildString {
            appendLine("# $title")
            appendLine()
            appendLine("With $agentName")
            appendLine()
            history.forEach { msg ->
                val who = if (msg.role == "user") "You" else agentName
                appendLine("**$who:**")
                appendLine(msg.content)
                appendLine()
            }
        }.trimEnd()
    }

    /** Toggles web search for the active session. No-op if no session is active. */
    fun setWebSearch(on: Boolean) {
        val key = current ?: return
        webSearchPerSession[key] = on
        _webSearchOn.value = on
    }

    /** Renames the active session. Persists immediately. */
    fun updateTitle(newTitle: String) {
        val key = current ?: return
        val trimmed = newTitle.trim()
        if (trimmed.isBlank()) return
        titles[key] = trimmed
        _uiState.update { it.copy(title = trimmed) }
        viewModelScope.launch {
            store.setTitle(key.agentId, key.contextKey, key.sessionId, trimmed)
        }
    }

    /** Clears all in-memory caches AND the persisted store. Called on model switch. */
    fun clearAll() {
        histories.clear()
        titles.clear()
        current = null
        _uiState.value = ChatUiState()
        viewModelScope.launch { store.clearAll() }
    }

    fun send(text: String) {
        if (current == null) return
        activeJob = viewModelScope.launch { runTurn(text) }
    }

    /**
     * Voice-mode entry point: runs a full agent turn and returns the reply
     * text. Same pipeline as [send] (the exchange shows up in chat history +
     * is persisted), but suspends so the VoiceAssistant can speak the result.
     * Runs on the caller's coroutine so cancelling voice mode cancels it.
     */
    suspend fun sendAndAwaitReply(text: String): String {
        val key = current ?: return ""
        runTurn(text)
        return histories[key]?.lastOrNull { it.role == "assistant" }?.content.orEmpty()
    }

    /** Shared turn pipeline used by both [send] and [sendAndAwaitReply]. */
    private suspend fun runTurn(text: String) {
        val key = current ?: return
        // Per-session web toggle gates on the global Cloud tools switch. If the
        // user flipped Cloud tools off in Settings, in-chat toggles are inert
        // (the tool itself will also return the disabled error).
        val webOn = webSearchPerSession[key] == true && cloud.enabled.value
        val toolsAddendum = if (currentUsesTools && !currentSkipGlobalToolAddendum) ON_DEVICE_TOOLS_ADDENDUM else ""
        val baseSystemPrompt = when {
            webOn -> currentSystemPrompt + ARTIFACTS_PROMPT_ADDENDUM + toolsAddendum + WEB_SEARCH_PROMPT_ADDENDUM
            else -> currentSystemPrompt + ARTIFACTS_PROMPT_ADDENDUM + toolsAddendum
        }
        val usesTools = currentUsesTools || webOn
        val history = histories.getOrPut(key) { mutableListOf() }

        // Auto-title from the first user message if this session is still untitled.
        val isFirstMessage = history.isEmpty()
        val newTitle = if (isFirstMessage && titles[key].isNullOrBlank()) deriveTitle(text) else null

        // Rolling window: only the most recent turns are re-fed to the model.
        val priorTurns = history.map { it.role to it.content }.takeLast(MAX_HISTORY_TURNS)

        history += ChatMessage("user", text)
        if (newTitle != null) titles[key] = newTitle
        _uiState.value = ChatUiState(
            messages = history.toList(),
            generating = true,
            title = titles[key],
        )

        store.append(
            agentId = key.agentId,
            contextKey = key.contextKey,
            sessionId = key.sessionId,
            role = "user",
            content = text,
            title = newTitle,
        )
        runAssistantTurn(key, history, baseSystemPrompt, usesTools, priorTurns, text)
    }

    /**
     * Pulls the last user message back for editing. Removes that user turn
     * (and the assistant reply that followed it, if any) from history AND
     * the persisted store; returns the user text so the caller can put it
     * back in the input field. Returns null if there's no user turn or a
     * reply is currently streaming.
     */
    fun editLastUser(): String? {
        val key = current ?: return null
        if (_uiState.value.generating) return null
        val history = histories[key] ?: return null
        val lastUserIdx = history.indexOfLast { it.role == "user" }
        if (lastUserIdx == -1) return null
        val userText = history[lastUserIdx].content
        val turnsToDrop = history.size - lastUserIdx

        // Strip from memory + UI.
        repeat(turnsToDrop) { history.removeAt(history.size - 1) }
        _uiState.value = ChatUiState(
            messages = history.toList(),
            title = titles[key],
        )

        // Strip from store. NonCancellable so a Compose recomposition that
        // somehow cancels this scope mid-deletion doesn't half-finish it.
        viewModelScope.launch {
            withContext(NonCancellable) {
                repeat(turnsToDrop) {
                    store.deleteLastTurn(key.agentId, key.contextKey, key.sessionId)
                }
            }
        }
        return userText
    }

    /**
     * Drops the most recent assistant reply from the active session and
     * re-runs generation against the same user message. Useful when the
     * previous answer was bad; gives a fresh draw without retyping.
     */
    fun regenerateLast() {
        val key = current ?: return
        val history = histories[key] ?: return
        // Find the last assistant turn. If there isn't one, nothing to do.
        val lastAssistantIdx = history.indexOfLast { it.role == "assistant" }
        if (lastAssistantIdx == -1) return
        // The user message that prompted that reply must exist before it.
        val lastUserIdx = (lastAssistantIdx - 1 downTo 0).firstOrNull { history[it].role == "user" } ?: return
        val userText = history[lastUserIdx].content

        val webOn = webSearchPerSession[key] == true && cloud.enabled.value
        val toolsAddendum = if (currentUsesTools && !currentSkipGlobalToolAddendum) ON_DEVICE_TOOLS_ADDENDUM else ""
        val baseSystemPrompt = when {
            webOn -> currentSystemPrompt + ARTIFACTS_PROMPT_ADDENDUM + toolsAddendum + WEB_SEARCH_PROMPT_ADDENDUM
            else -> currentSystemPrompt + ARTIFACTS_PROMPT_ADDENDUM + toolsAddendum
        }
        val usesTools = currentUsesTools || webOn
        // Prior turns are everything strictly BEFORE the last user message;
        // the user message itself is fed in as userText via runAssistantTurn.
        val priorTurns = history.take(lastUserIdx)
            .map { it.role to it.content }
            .takeLast(MAX_HISTORY_TURNS)

        // Drop the last assistant turn from memory + UI.
        history.removeAt(lastAssistantIdx)
        _uiState.value = ChatUiState(
            messages = history.toList(),
            generating = true,
            title = titles[key],
        )

        activeJob = viewModelScope.launch {
            // Drop the persisted row too. If the user stops mid-regenerate the
            // finally block in runAssistantTurn will re-persist whatever streamed.
            withContext(NonCancellable) {
                store.deleteLastTurn(key.agentId, key.contextKey, key.sessionId)
            }
            runAssistantTurn(key, history, baseSystemPrompt, usesTools, priorTurns, userText)
        }
    }

    /** Streams one assistant reply against the given context, updates the UI
     *  live, tracks stats, and persists on completion or cancellation. */
    private suspend fun runAssistantTurn(
        key: SessionKey,
        history: MutableList<ChatMessage>,
        baseSystemPrompt: String,
        usesTools: Boolean,
        priorTurns: List<Pair<String, String>>,
        userText: String,
    ) {
        val systemForThisTurn = knowledge.augment(key.agentId, baseSystemPrompt, userText)
        val template = ChatTemplates.forFamily(loadedModel.family)
        history += ChatMessage("assistant", "")
        val assistantIndex = history.size - 1
        // Push the empty bubble immediately so the loader appears the moment
        // the user sends, rather than waiting for the first streamed token.
        if (current == key) {
            _uiState.update { it.copy(messages = history.toList()) }
        }

        val updateLive: (String) -> Unit = { partial ->
            history[assistantIndex] = ChatMessage("assistant", partial)
            if (current == key) {
                _uiState.update { it.copy(messages = history.toList()) }
            }
        }

        // Track total tokens + wall-clock time across all generation passes
        // (one pass for plain chat, one-per-iteration for tool loops).
        val tokenCounter = intArrayOf(0)
        val startedAt = System.nanoTime()
        // Captured on the first streamed chunk → time-to-first-token.
        val firstTokenAt = longArrayOf(0L)
        val onToken: () -> Unit = {
            if (firstTokenAt[0] == 0L) firstTokenAt[0] = System.nanoTime()
            tokenCounter[0] = tokenCounter[0] + 1
        }

        try {
            val produced = if (usesTools) {
                runToolLoop(template, systemForThisTurn, priorTurns, userText, updateLive, onToken)
            } else {
                val turns = priorTurns + ("user" to userText)
                generateOnce(
                    buildBudgetedPrompt(template, systemForThisTurn, turns),
                    template.stopMarkers,
                    updateLive,
                    onToken,
                )
            }
            history[assistantIndex] = history[assistantIndex].copy(content = produced)
        } finally {
            val elapsedMs = (System.nanoTime() - startedAt) / 1_000_000L
            val ttftMs = if (firstTokenAt[0] != 0L) (firstTokenAt[0] - startedAt) / 1_000_000L else null
            history[assistantIndex] = history[assistantIndex].copy(
                latencyMs = elapsedMs,
                tokens = tokenCounter[0],
                ttftMs = ttftMs,
            )
            if (current == key) {
                _uiState.update { it.copy(messages = history.toList(), generating = false) }
            }
            val final = history[assistantIndex]
            if (final.content.isNotEmpty()) {
                withContext(NonCancellable) {
                    store.append(
                        agentId = key.agentId,
                        contextKey = key.contextKey,
                        sessionId = key.sessionId,
                        role = "assistant",
                        content = final.content,
                        latencyMs = final.latencyMs,
                        tokens = final.tokens,
                    )
                }
                maybeSpeak(final.content)
            }
        }
    }

    /** Speaks the reply aloud if "speak replies" is on and the TTS voice is
     *  downloaded. Strips artifact/tool fences so we don't read code/JSON. Fire
     *  and forget on a separate coroutine so it never blocks the chat. */
    private fun maybeSpeak(content: String) {
        // In hands-free voice mode the VoiceAssistant speaks the reply itself —
        // skip here to avoid double audio.
        if (voiceAssistant.phase.value != com.privateai.gallery.voice.VoiceAssistant.Phase.IDLE) return
        // Speak when the global toggle is on OR this agent has speech mode on.
        if (!(voicePrefs.speakReplies.value || currentSpeaksReplies) || !ttsModels.isReady()) return
        val spoken = content
            .replace(Regex("```[\\s\\S]*?```"), " code block. ")
            .replace(Regex("<[^>]+>"), " ")
            .replace(Regex("\\{\\\"tool\\\"[\\s\\S]*?\\}"), " ")
            .trim()
        if (spoken.isEmpty()) return
        viewModelScope.launch {
            try {
                if (!synthesizer.isLoaded()) {
                    synthesizer.load(
                        modelPath = ttsModels.modelFile.absolutePath,
                        lexiconPath = ttsModels.lexiconFile.absolutePath,
                        tokensPath = ttsModels.tokensFile.absolutePath,
                    )
                }
                synthesizer.speak(spoken.take(1000)) // cap so a huge reply doesn't monopolise audio
            } catch (_: Exception) { /* speaking is best-effort */ }
        }
    }

    /** Stops any in-progress spoken reply. */
    fun stopSpeaking() = synthesizer.stop()

    /** True when the loaded model is a vision LLM that can take an image. */
    fun supportsImages(): Boolean =
        (backend as? com.privateai.gallery.inference.DispatchingInferenceBackend)?.supportsImages() == true

    /** Queue an image (PNG/JPEG bytes) to attach to the next message. */
    fun attachImage(bytes: ByteArray?) {
        (backend as? com.privateai.gallery.inference.DispatchingInferenceBackend)?.setPendingImage(bytes)
    }

    private fun deriveTitle(firstMessage: String): String {
        val trimmed = firstMessage.trim().replace(Regex("\\s+"), " ")
        return if (trimmed.length <= MAX_TITLE_CHARS) trimmed
        else trimmed.substring(0, MAX_TITLE_CHARS).trimEnd() + "…"
    }

    /**
     * Streams generation into [updateLive]. If the model opens its reply with
     * a `{` it is probably emitting a tool-call JSON — we suppress UI updates
     * so the user never sees raw JSON flash on screen.
     */
    /** Builds the prompt with history/system trimmed to the loaded model's
     *  context window. Parity-preserving: a prompt already within budget is
     *  built unchanged. */
    private fun buildBudgetedPrompt(
        template: com.privateai.gallery.inference.ChatTemplate,
        system: String,
        turns: List<Pair<String, String>>,
    ): String {
        val b = com.privateai.gallery.inference.ContextBudgeter.fit(
            system, turns, loadedModel.contextTokens,
        )
        return template.build(b.systemPrompt, b.turns)
    }

    private suspend fun generateOnce(
        prompt: String,
        stopMarkers: List<String>,
        updateLive: (String) -> Unit,
        onToken: () -> Unit = {},
    ): String {
        val sb = StringBuilder()
        var suppressLive = false
        var decided = false
        backend.generate(prompt, generationSettings.current, stopMarkers).collect { token ->
            onToken()
            sb.append(token)
            if (!decided) {
                val trimmed = sb.trimStart()
                if (trimmed.isNotEmpty()) {
                    suppressLive = trimmed[0] == '{' || trimmed.startsWith("```")
                    decided = true
                    if (suppressLive) updateLive("")
                }
            }
            if (!suppressLive) updateLive(sb.toString())
        }
        return sb.toString()
    }

    private suspend fun runToolLoop(
        template: com.privateai.gallery.inference.ChatTemplate,
        systemPrompt: String,
        priorTurns: List<Pair<String, String>>,
        userText: String,
        updateLive: (String) -> Unit,
        onToken: () -> Unit = {},
    ): String {
        val turns = (priorTurns + ("user" to userText)).toMutableList()
        var iterations = 0
        var lastOutput = ""
        while (iterations <= MAX_TOOL_ITERATIONS) {
            val prompt = buildBudgetedPrompt(template, systemPrompt, turns)
            val output = generateOnce(prompt, template.stopMarkers, updateLive, onToken).trim()
            lastOutput = output

            val call = ToolCallParser.parse(output)
            if (call == null) {
                // If the model clearly tried to emit JSON but it didn't parse,
                // give it one more shot inside the iteration cap rather than
                // showing the broken JSON to the user as a "reply".
                if (ToolCallParser.looksLikeBrokenToolCall(output) && iterations < MAX_TOOL_ITERATIONS) {
                    turns += "assistant" to output
                    turns += "user" to
                        "That wasn't valid JSON. Reply with exactly ONE JSON object on its own, " +
                        "shaped like {\"tool\":\"<name>\",\"args\":{...}}. Try again."
                    iterations++
                    continue
                }
                return output
            }

            // Show which tool is running while we wait for the result.
            updateLive("🔧 `${call.tool}`…")
            val result = tools.dispatch(call.tool, call.args)
            updateLive("")   // clear before the model starts its next reply
            // Cap the result injected back into context so a large payload (e.g. a
            // full inbox listing) can't blow past a 4K-context model's window over
            // a multi-step tool loop.
            val resultStr = result.toString().let {
                if (it.length > MAX_TOOL_RESULT_CHARS) it.take(MAX_TOOL_RESULT_CHARS) + "…(truncated)" else it
            }
            turns += "assistant" to output
            // IMPORTANT: do NOT tell the model to "reply in plain language" here —
            // that prematurely ends multi-step workflows (the model would stop after
            // the first tool). Let it decide: another tool call, or the final reply.
            turns += "user" to ("Tool result for ${call.tool}: $resultStr\n\n" +
                "If your instructions require another step, emit the next single tool-call " +
                "JSON now. Otherwise, write your final reply to the user in plain language " +
                "(no JSON).")
            iterations++
        }
        val fallback = "(stopped after $MAX_TOOL_ITERATIONS tool calls)\n\n$lastOutput"
        updateLive(fallback)
        return fallback
    }

    private companion object {
        const val MAX_HISTORY_TURNS = 6
        // High enough for the Email Triage workflow: 1 list + ~10 set_priority
        // + ~5 create_draft. The loop also exits naturally as soon as the
        // model emits text instead of a tool call, so this is a safety cap,
        // not an expected length.
        const val MAX_TOOL_ITERATIONS = 25
        // Cap on a single tool result fed back into the prompt. Keeps a big inbox
        // listing or document fetch from overflowing small context windows.
        const val MAX_TOOL_RESULT_CHARS = 2200
        const val MAX_TITLE_CHARS = 40
    }
}
