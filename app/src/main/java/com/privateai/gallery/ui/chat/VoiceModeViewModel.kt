package com.privateai.gallery.ui.chat

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.privateai.gallery.voice.VoiceAssistant
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import javax.inject.Inject

/**
 * Drives the hands-free Voice Mode overlay: downloads the voice models if
 * needed, then runs the VoiceAssistant listen→transcribe→respond→speak loop
 * until the overlay closes.
 */
@HiltViewModel
class VoiceModeViewModel @Inject constructor(
    private val assistant: VoiceAssistant,
) : ViewModel() {

    val phase: StateFlow<VoiceAssistant.Phase> = assistant.phase
    val lastHeard: StateFlow<String> = assistant.lastHeard

    private val _preparing = MutableStateFlow(false)
    val preparing: StateFlow<Boolean> = _preparing.asStateFlow()

    private val _error = MutableStateFlow<String?>(null)
    val error: StateFlow<String?> = _error.asStateFlow()

    private var job: Job? = null

    fun start(respond: suspend (String) -> String) {
        if (job?.isActive == true) return
        _error.value = null
        job = viewModelScope.launch {
            try {
                if (!assistant.modelsReady()) {
                    _preparing.value = true
                    assistant.ensureModels()
                    _preparing.value = false
                }
                assistant.run(respond)
            } catch (e: Exception) {
                _error.value = e.message ?: "Voice mode failed"
            } finally {
                _preparing.value = false
            }
        }
    }

    /** Tap-to-interrupt — cut the current spoken reply, back to listening. */
    fun interrupt() = assistant.interrupt()

    fun stop() {
        job?.cancel()
        job = null
    }

    override fun onCleared() {
        super.onCleared()
        stop()
    }
}
