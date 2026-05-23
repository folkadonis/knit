package com.privateai.gallery.ui.chat

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.privateai.gallery.inference.InferenceBackend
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
 * Holds a separate in-memory conversation per agent for the lifetime of the
 * process. Switching agents within a session restores that agent's history;
 * histories are lost when the app/process dies (persistence is a later plan).
 */
@HiltViewModel
class ChatViewModel @Inject constructor(
    private val backend: InferenceBackend,
) : ViewModel() {

    private val histories = mutableMapOf<String, MutableList<ChatMessage>>()
    private var currentAgentId: String? = null
    private var currentSystemPrompt: String = "You are a helpful assistant."

    private val _uiState = MutableStateFlow(ChatUiState())
    val uiState: StateFlow<ChatUiState> = _uiState.asStateFlow()

    /** Activates an agent. Restores its prior history (or starts an empty one). */
    fun setAgent(agentId: String, systemPrompt: String) {
        currentAgentId = agentId
        currentSystemPrompt = systemPrompt
        val history = histories.getOrPut(agentId) { mutableListOf() }
        _uiState.value = ChatUiState(messages = history.toList())
    }

    /** Clears ALL agent histories. Used when the model is unloaded/switched. */
    fun clearAll() {
        histories.clear()
        currentAgentId = null
        _uiState.value = ChatUiState()
    }

    fun send(text: String) {
        val agentId = currentAgentId ?: return
        val history = histories.getOrPut(agentId) { mutableListOf() }

        // Rolling window: only the most recent turns are re-fed to the model so the
        // prompt stays within the context/batch limits. Older turns remain visible
        // in the UI but are dropped from the prompt.
        val priorTurns = history.map { it.role to it.content }.takeLast(MAX_HISTORY_TURNS)

        history += ChatMessage("user", text)
        _uiState.value = ChatUiState(messages = history.toList(), generating = true)

        val prompt = buildChatMlPrompt(
            systemPrompt = currentSystemPrompt,
            history = priorTurns,
            userMessage = text,
        )

        viewModelScope.launch {
            history += ChatMessage("assistant", "")
            val assistantIndex = history.size - 1
            _uiState.value = ChatUiState(messages = history.toList(), generating = true)
            val sb = StringBuilder()
            try {
                backend.generate(prompt).collect { token ->
                    sb.append(token)
                    history[assistantIndex] = ChatMessage("assistant", sb.toString())
                    // Guard against the user switching agents mid-stream: only push
                    // updates if this is still the active agent's history.
                    if (currentAgentId == agentId) {
                        _uiState.update { it.copy(messages = history.toList()) }
                    }
                }
            } finally {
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
