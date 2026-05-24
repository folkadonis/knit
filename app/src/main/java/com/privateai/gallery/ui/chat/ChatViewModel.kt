package com.privateai.gallery.ui.chat

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.privateai.gallery.data.ConversationStore
import com.privateai.gallery.inference.InferenceBackend
import com.privateai.gallery.rag.KnowledgeAugmenter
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
 */
@HiltViewModel
class ChatViewModel @Inject constructor(
    private val backend: InferenceBackend,
    private val store: ConversationStore,
    private val knowledge: KnowledgeAugmenter,
) : ViewModel() {

    private val histories = mutableMapOf<String, MutableList<ChatMessage>>()
    private var currentAgentId: String? = null
    private var currentSystemPrompt: String = "You are a helpful assistant."

    private val _uiState = MutableStateFlow(ChatUiState())
    val uiState: StateFlow<ChatUiState> = _uiState.asStateFlow()

    /**
     * Activates an agent. Restores its prior history from the in-memory cache
     * (fast path on session-internal switches) or from the store (cold path on
     * first activation after process start). Suspending so the caller (a
     * Compose [LaunchedEffect]) awaits the load before the user can interact,
     * preventing a race where [send] would clobber the still-loading history.
     */
    suspend fun setAgent(agentId: String, systemPrompt: String) {
        currentAgentId = agentId
        currentSystemPrompt = systemPrompt
        if (histories[agentId] == null) {
            val loaded = store.load(agentId).map { ChatMessage(it.role, it.content) }
            histories[agentId] = loaded.toMutableList()
        }
        _uiState.value = ChatUiState(messages = histories[agentId]!!.toList())
    }

    /**
     * Clears all in-memory histories AND the persisted store. Called when the
     * user switches models — a different model would produce inconsistent
     * continuations of the same conversation.
     */
    fun clearAll() {
        histories.clear()
        currentAgentId = null
        _uiState.value = ChatUiState()
        viewModelScope.launch { store.clearAll() }
    }

    fun send(text: String) {
        val agentId = currentAgentId ?: return
        val baseSystemPrompt = currentSystemPrompt
        val history = histories.getOrPut(agentId) { mutableListOf() }

        // Rolling window: only the most recent turns are re-fed to the model so the
        // prompt stays within the context/batch limits. Older turns remain visible
        // in the UI but are dropped from the prompt.
        val priorTurns = history.map { it.role to it.content }.takeLast(MAX_HISTORY_TURNS)

        history += ChatMessage("user", text)
        _uiState.value = ChatUiState(messages = history.toList(), generating = true)

        viewModelScope.launch {
            // Persist the user turn before generation begins so it survives a
            // mid-generation process death.
            store.append(agentId, "user", text)

            // Pull in retrieved knowledge for agents that have a bundled file.
            // For everyone else this is a no-op pass-through.
            val systemForThisTurn = knowledge.augment(agentId, baseSystemPrompt, text)
            val prompt = buildChatMlPrompt(
                systemPrompt = systemForThisTurn,
                history = priorTurns,
                userMessage = text,
            )

            history += ChatMessage("assistant", "")
            val assistantIndex = history.size - 1
            _uiState.value = ChatUiState(messages = history.toList(), generating = true)

            val sb = StringBuilder()
            try {
                backend.generate(prompt).collect { token ->
                    sb.append(token)
                    history[assistantIndex] = ChatMessage("assistant", sb.toString())
                    if (currentAgentId == agentId) {
                        _uiState.update { it.copy(messages = history.toList()) }
                    }
                }
            } finally {
                // Persist the final assistant message (even on cancellation, so
                // partial replies aren't silently lost) and clear the spinner.
                val finalText = sb.toString()
                if (finalText.isNotEmpty()) {
                    store.append(agentId, "assistant", finalText)
                }
                if (currentAgentId == agentId) {
                    _uiState.update { it.copy(generating = false) }
                }
            }
        }
    }

    /**
     * Builds a Qwen ChatML prompt. The vendored llama.cpp wrapper tokenizes the raw
     * string with no chat template, so the ChatML markers must be supplied here.
     */
    private fun buildChatMlPrompt(
        systemPrompt: String,
        history: List<Pair<String, String>>,
        userMessage: String,
    ): String {
        val sb = StringBuilder()
        sb.append("<|im_start|>system\n").append(systemPrompt).append("<|im_end|>\n")
        history.forEach { (role, content) ->
            sb.append("<|im_start|>").append(role).append("\n").append(content).append("<|im_end|>\n")
        }
        sb.append("<|im_start|>user\n").append(userMessage).append("<|im_end|>\n")
        sb.append("<|im_start|>assistant\n")
        return sb.toString()
    }

    private companion object {
        const val MAX_HISTORY_TURNS = 6
    }
}
