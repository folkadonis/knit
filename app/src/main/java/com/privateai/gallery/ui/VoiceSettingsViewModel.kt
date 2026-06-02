package com.privateai.gallery.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.privateai.gallery.voice.SttModelStore
import com.privateai.gallery.voice.TtsModelStore
import com.privateai.gallery.voice.VoiceSynthesizer
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class VoiceSettingsViewModel @Inject constructor(
    private val sttModels: SttModelStore,
    private val ttsModels: TtsModelStore,
    private val synthesizer: VoiceSynthesizer,
    private val voicePrefs: com.privateai.gallery.voice.VoicePrefs,
) : ViewModel() {

    val speakReplies: StateFlow<Boolean> = voicePrefs.speakReplies
    fun setSpeakReplies(value: Boolean) = voicePrefs.setSpeakReplies(value)

    // ---- STT (speech-to-text) ----
    private val _sttReady = MutableStateFlow(sttModels.isReady())
    val sttReady: StateFlow<Boolean> = _sttReady.asStateFlow()
    val sttProgress: StateFlow<SttModelStore.Progress?> = sttModels.progress
    private val _sttDownloading = MutableStateFlow(false)
    val sttDownloading: StateFlow<Boolean> = _sttDownloading.asStateFlow()

    // ---- TTS (text-to-speech) ----
    private val _ttsReady = MutableStateFlow(ttsModels.isReady())
    val ttsReady: StateFlow<Boolean> = _ttsReady.asStateFlow()
    val ttsProgress: StateFlow<TtsModelStore.Progress?> = ttsModels.progress
    private val _ttsDownloading = MutableStateFlow(false)
    val ttsDownloading: StateFlow<Boolean> = _ttsDownloading.asStateFlow()

    private val _error = MutableStateFlow<String?>(null)
    val error: StateFlow<String?> = _error.asStateFlow()

    fun downloadStt() {
        if (_sttDownloading.value) return
        _error.value = null; _sttDownloading.value = true
        viewModelScope.launch {
            try { sttModels.ensureDownloaded(); _sttReady.value = sttModels.isReady() }
            catch (e: Exception) { _error.value = e.message ?: "STT download failed" }
            finally { _sttDownloading.value = false }
        }
    }

    fun deleteStt() { sttModels.delete(); _sttReady.value = false }

    fun downloadTts() {
        if (_ttsDownloading.value) return
        _error.value = null; _ttsDownloading.value = true
        viewModelScope.launch {
            try { ttsModels.ensureDownloaded(); _ttsReady.value = ttsModels.isReady() }
            catch (e: Exception) { _error.value = e.message ?: "TTS download failed" }
            finally { _ttsDownloading.value = false }
        }
    }

    fun deleteTts() { synthesizer.release(); ttsModels.delete(); _ttsReady.value = false }

    /** Synthesizes + plays a short sample to prove the engine works on device. */
    fun testVoice() {
        viewModelScope.launch {
            try {
                if (!synthesizer.isLoaded()) {
                    synthesizer.load(
                        modelPath = ttsModels.modelFile.absolutePath,
                        lexiconPath = ttsModels.lexiconFile.absolutePath,
                        tokensPath = ttsModels.tokensFile.absolutePath,
                    )
                }
                synthesizer.speak("Hi, this is Knit speaking. On-device text to speech is working.")
            } catch (e: Exception) {
                _error.value = e.message ?: "Voice test failed"
            }
        }
    }
}
