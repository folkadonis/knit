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

@HiltViewModel
class ChatViewModel @Inject constructor(
    private val backend: InferenceBackend,
) : ViewModel() {
    private val _uiState = MutableStateFlow(ChatUiState())
    val uiState: StateFlow<ChatUiState> = _uiState.asStateFlow()

    /** Resets the conversation. Used when switching models. */
    fun clear() {
        _uiState.value = ChatUiState()
    }

    fun send(text: String) {
        // Rolling window: only the most recent turns are re-fed to the model so the
        // prompt stays within the context/batch limits. Older turns remain visible
        // in the UI but are dropped from the prompt. (Without this, a long chat grows
        // the prompt until it exceeds the model context and replies come back empty.)
        val priorTurns = _uiState.value.messages
            .map { it.role to it.content }
            .takeLast(MAX_HISTORY_TURNS)
        _uiState.update { it.copy(messages = it.messages + ChatMessage("user", text), generating = true) }
        val prompt = buildChatMlPrompt(
            systemPrompt = "You are a helpful assistant.",
            history = priorTurns,
            userMessage = text,
        )
        viewModelScope.launch {
            _uiState.update { it.copy(messages = it.messages + ChatMessage("assistant", "")) }
            val sb = StringBuilder()
            try {
                backend.generate(prompt).collect { token ->
                    sb.append(token)
                    _uiState.update { st ->
                        val msgs = st.messages.toMutableList()
                        msgs[msgs.lastIndex] = ChatMessage("assistant", sb.toString())
                        st.copy(messages = msgs)
                    }
                }
            } finally {
                _uiState.update { it.copy(generating = false) }
            }
        }
    }

    /**
     * Builds a Qwen ChatML prompt. The vendored llama.cpp wrapper tokenizes the raw
     * string with no chat template, so the ChatML markers must be supplied here.
     *
     * Format:
     *   <|im_start|>system\n{system}<|im_end|>\n
     *   (for each prior turn) <|im_start|>{role}\n{content}<|im_end|>\n
     *   <|im_start|>user\n{userMessage}<|im_end|>\n
     *   <|im_start|>assistant\n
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
        // Most recent role/content turns re-fed to the model each request.
        const val MAX_HISTORY_TURNS = 6
    }
}
