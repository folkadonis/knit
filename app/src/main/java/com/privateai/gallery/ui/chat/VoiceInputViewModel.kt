package com.privateai.gallery.ui.chat

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.privateai.gallery.voice.AudioRecorder
import com.privateai.gallery.voice.SttModelStore
import com.privateai.gallery.voice.VoiceTranscriber
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import javax.inject.Inject

/**
 * Drives the chat mic button's on-device speech-to-text. Holds the three
 * voice singletons and exposes a small state machine the input bar renders.
 */
@HiltViewModel
class VoiceInputViewModel @Inject constructor(
    private val recorder: AudioRecorder,
    private val transcriber: VoiceTranscriber,
    private val sttModels: SttModelStore,
) : ViewModel() {

    enum class State { IDLE, RECORDING, TRANSCRIBING }

    private val _state = MutableStateFlow(State.IDLE)
    val state: StateFlow<State> = _state.asStateFlow()

    val downloadProgress: StateFlow<SttModelStore.Progress?> = sttModels.progress

    fun isModelReady(): Boolean = sttModels.isReady()

    /** Downloads the Whisper model (~101 MB). Safe to call repeatedly. */
    fun downloadModel(onError: (String) -> Unit) {
        viewModelScope.launch {
            try {
                sttModels.ensureDownloaded()
            } catch (e: Exception) {
                onError(e.message ?: "Voice model download failed")
            }
        }
    }

    /**
     * Tap-to-toggle. First tap (IDLE) starts recording; the recording loop
     * runs until [stopAndTranscribe] flips the recorder off, then we load the
     * model if needed, transcribe, and hand the text back via [onText].
     */
    fun startRecording(onError: (String) -> Unit) {
        if (_state.value != State.IDLE) return
        if (!sttModels.isReady()) {
            onError("Download the voice model first (Settings → Voice).")
            return
        }
        _state.value = State.RECORDING
        viewModelScope.launch {
            try {
                val samples = recorder.record(maxSeconds = 30)
                // recorder.record returns once stop() flips the flag (or cap hit)
                _state.value = State.TRANSCRIBING
                if (!transcriber.isLoaded()) {
                    transcriber.load(
                        encoderPath = sttModels.encoderFile.absolutePath,
                        decoderPath = sttModels.decoderFile.absolutePath,
                        tokensPath = sttModels.tokensFile.absolutePath,
                    )
                }
                val text = if (samples.isNotEmpty()) transcriber.transcribe(samples) else ""
                pendingText.value = text
            } catch (e: Exception) {
                onError(e.message ?: "Transcription failed")
            } finally {
                _state.value = State.IDLE
            }
        }
    }

    /** Flips the recorder off; the coroutine in [startRecording] then proceeds
     *  to transcribe. */
    fun stopRecording() {
        if (_state.value == State.RECORDING) recorder.stop()
    }

    /** One-shot channel of transcribed text for the UI to consume + clear. */
    val pendingText = MutableStateFlow<String?>(null)
    fun consumePending(): String? {
        val t = pendingText.value
        pendingText.value = null
        return t
    }
}
