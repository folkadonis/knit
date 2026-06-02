package com.privateai.gallery.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.privateai.gallery.voice.SttModelStore
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class VoiceSettingsViewModel @Inject constructor(
    private val sttModels: SttModelStore,
) : ViewModel() {

    private val _ready = MutableStateFlow(sttModels.isReady())
    val ready: StateFlow<Boolean> = _ready.asStateFlow()

    val progress: StateFlow<SttModelStore.Progress?> = sttModels.progress

    private val _error = MutableStateFlow<String?>(null)
    val error: StateFlow<String?> = _error.asStateFlow()

    private val _downloading = MutableStateFlow(false)
    val downloading: StateFlow<Boolean> = _downloading.asStateFlow()

    fun download() {
        if (_downloading.value) return
        _error.value = null
        _downloading.value = true
        viewModelScope.launch {
            try {
                sttModels.ensureDownloaded()
                _ready.value = sttModels.isReady()
            } catch (e: Exception) {
                _error.value = e.message ?: "Download failed"
            } finally {
                _downloading.value = false
            }
        }
    }

    fun delete() {
        sttModels.delete()
        _ready.value = false
    }
}
