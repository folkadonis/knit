package com.privateai.gallery.ui.chat

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.privateai.gallery.data.ConversationStore
import com.privateai.gallery.inference.ChatTemplates
import com.privateai.gallery.inference.InferenceBackend
import com.privateai.gallery.inference.LoadedModelState
import com.privateai.gallery.rag.KnowledgeAugmenter
import com.privateai.gallery.tools.ToolCallParser
import com.privateai.gallery.tools.ToolRegistry
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

data class ChatMessage(val role: String, val content: String)
data class ChatUiState(val messages: List<ChatMessage> = emptyList(), val generating: Boolean = false)

/**
 * Per-agent conversation. Histories are kept in memory for fast switching and
 * persisted via [ConversationStore] so they survive process death.
 *
 * Write strategy: the user turn is persisted immediately; the assistant turn is
 * persisted once on completion (no per-token writes). If the process dies
 * mid-generation the user message is preserved and the in-flight reply is lost.
 *
 * Tool-using agents go through an iterated generate→tool→generate loop; the
 * tool calls themselves are not shown in the UI (would be jarring JSON), only
 * the natural-language final reply. Non-tool agents stay on the streaming path.
 */
@HiltViewModel
class ChatViewModel @Inject constructor(
    private val backend: InferenceBackend,
    private val store: ConversationStore,
    private val knowledge: KnowledgeAugmenter,
    private val loadedModel: LoadedModelState,
) : ViewModel() {

    /** Composite cache key: (agentId, contextKey). */
    private val histories = mutableMapOf<Pair<String, String>, MutableList<ChatMessage>>()
    private var currentAgentId: String? = null
    private var currentContextKey: String = ""
    private var currentSystemPrompt: String = "You are a helpful assistant."
    private var currentUsesTools: Boolean = false

    private val _uiState = MutableStateFlow(ChatUiState())
    val uiState: StateFlow<ChatUiState> = _uiState.asStateFlow()

    /**
     * Activates an (agent, context) conversation. Most agents leave [context]
     * empty and get a single thread; the BYO document agent passes its active
     * document id so each doc has its own thread.
     *
     * Restores prior history from the in-memory cache (fast path on
     * session-internal switches) or from the store (cold path). Suspending so
     * the caller (a Compose [LaunchedEffect]) awaits the load before the user
     * can interact, preventing a race where [send] would clobber the
     * still-loading history.
     */
    suspend fun setAgent(
        agentId: String,
        systemPrompt: String,
        usesTools: Boolean = false,
        context: String = "",
    ) {
        currentAgentId = agentId
        currentContextKey = context
        currentSystemPrompt = systemPrompt
        currentUsesTools = usesTools
        val key = agentId to context
        if (histories[key] == null) {
            val loaded = store.load(agentId, context).map { ChatMessage(it.role, it.content) }
            histories[key] = loaded.toMutableList()
        }
        _uiState.value = ChatUiState(messages = histories[key]!!.toList())
    }

    /**
     * Clears all in-memory histories AND the persisted store. Called when the
     * user switches models — a different model would produce inconsistent
     * continuations of the same conversation.
     */
    fun clearAll() {
        histories.clear()
        currentAgentId = null
        currentContextKey = ""
        _uiState.value = ChatUiState()
        viewModelScope.launch { store.clearAll() }
    }

    fun send(text: String) {
        val agentId = currentAgentId ?: return
        val contextKey = currentContextKey
        val baseSystemPrompt = currentSystemPrompt
        val usesTools = currentUsesTools
        val key = agentId to contextKey
        val history = histories.getOrPut(key) { mutableListOf() }

        // Rolling window: only the most recent turns are re-fed to the model so the
        // prompt stays within the context/batch limits.
        val priorTurns = history.map { it.role to it.content }.takeLast(MAX_HISTORY_TURNS)

        history += ChatMessage("user", text)
        _uiState.value = ChatUiState(messages = history.toList(), generating = true)

        viewModelScope.launch {
            store.append(agentId, contextKey, "user", text)

            val systemForThisTurn = knowledge.augment(agentId, baseSystemPrompt, text)
            // Pick the chat template for whatever model is currently loaded.
            // Resolved per-turn so a mid-session model switch is picked up.
            val template = ChatTemplates.forFamily(loadedModel.family)
            history += ChatMessage("assistant", "")
            val assistantIndex = history.size - 1

            val updateLive: (String) -> Unit = { partial ->
                history[assistantIndex] = ChatMessage("assistant", partial)
                if (currentAgentId == agentId && currentContextKey == contextKey) {
                    _uiState.update { it.copy(messages = history.toList()) }
                }
            }

            val finalText = try {
                if (usesTools) {
                    runToolLoop(template, systemForThisTurn, priorTurns, text, updateLive)
                } else {
                    val turns = priorTurns + ("user" to text)
                    generateOnce(template.build(systemForThisTurn, turns), template.stopMarkers, updateLive)
                }
            } finally {
                if (currentAgentId == agentId && currentContextKey == contextKey) {
                    _uiState.update { it.copy(generating = false) }
                }
            }

            if (finalText.isNotEmpty()) {
                store.append(agentId, contextKey, "assistant", finalText)
            }
        }
    }

    /**
     * Streams generation into [updateLive]. If the model opens its reply with a
     * `{` it is probably emitting a tool-call JSON — we suppress UI updates so
     * the user never sees raw JSON flash on screen. Returns the full final text
     * either way so the caller can inspect it for a tool call.
     */
    private suspend fun generateOnce(
        prompt: String,
        stopMarkers: List<String>,
        updateLive: (String) -> Unit,
    ): String {
        val sb = StringBuilder()
        var suppressLive = false
        var decided = false
        backend.generate(prompt, stopMarkers = stopMarkers).collect { token ->
            sb.append(token)
            if (!decided) {
                val trimmed = sb.trimStart()
                if (trimmed.isNotEmpty()) {
                    suppressLive = trimmed[0] == '{' || trimmed.startsWith("```")
                    decided = true
                    if (suppressLive) updateLive("") // wipe any partial garbage already shown
                }
            }
            if (!suppressLive) updateLive(sb.toString())
        }
        return sb.toString()
    }

    /**
     * Iterated tool loop. Generates, parses the model's reply for a tool call,
     * runs it locally, feeds the result back as a synthetic `user` turn, and
     * repeats. Bails out with whatever the model said last if no tool call
     * appears or the iteration cap is reached.
     */
    private suspend fun runToolLoop(
        template: com.privateai.gallery.inference.ChatTemplate,
        systemPrompt: String,
        priorTurns: List<Pair<String, String>>,
        userText: String,
        updateLive: (String) -> Unit,
    ): String {
        val turns = (priorTurns + ("user" to userText)).toMutableList()
        var iterations = 0
        var lastOutput = ""
        while (iterations <= MAX_TOOL_ITERATIONS) {
            val prompt = template.build(systemPrompt, turns)
            val output = generateOnce(prompt, template.stopMarkers, updateLive).trim()
            lastOutput = output

            val call = ToolCallParser.parse(output)
            if (call == null) {
                // Final natural-language reply (already streamed to UI by generateOnce).
                return output
            }

            // Execute the tool locally and feed the result back as a user turn.
            // Using the user role (instead of a "tool" role) keeps the prompt
            // shape consistent with what the model was trained on.
            val result = ToolRegistry.dispatch(call.tool, call.args)
            turns += "assistant" to output
            turns += "user" to "Tool result for ${call.tool}: $result. Now reply to the user in plain language."
            iterations++
        }
        // Loop cap hit: surface whatever the model produced last so the user
        // sees something rather than silence.
        val fallback = "(stopped after $MAX_TOOL_ITERATIONS tool calls)\n\n$lastOutput"
        updateLive(fallback)
        return fallback
    }

    private companion object {
        const val MAX_HISTORY_TURNS = 6
        const val MAX_TOOL_ITERATIONS = 3
    }
}
