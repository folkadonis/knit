package com.privateai.gallery.ui.chat

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.privateai.gallery.inference.InferenceBackend
import com.privateai.gallery.inference.PromptBuilder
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

    fun send(text: String) {
        _uiState.update { it.copy(messages = it.messages + ChatMessage("user", text), generating = true) }
        val prompt = PromptBuilder.build(
            systemPrompt = "You are a helpful assistant.",
            vars = emptyMap(),
            history = _uiState.value.messages.map { it.role to it.content },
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
}
