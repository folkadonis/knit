package com.privateai.gallery.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.privateai.gallery.inference.RemoteBackendConfig
import com.privateai.gallery.inference.RemoteInferenceBackend
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import javax.inject.Inject

/** Backs Settings → Remote model (laptop). */
@HiltViewModel
class RemoteModelViewModel @Inject constructor(
    private val config: RemoteBackendConfig,
    private val backend: RemoteInferenceBackend,
) : ViewModel() {

    val settings: StateFlow<RemoteBackendConfig.Settings> = config.settings

    private val _testResult = MutableStateFlow<String?>(null)
    /** Null = untested; "OK" = reachable; else an error message. */
    val testResult: StateFlow<String?> = _testResult.asStateFlow()

    private val _testing = MutableStateFlow(false)
    val testing: StateFlow<Boolean> = _testing.asStateFlow()

    fun setEnabled(on: Boolean) {
        config.setEnabled(on)
        _testResult.value = null
    }

    /** Returns an error message, or null on success. */
    fun save(baseUrl: String, model: String, family: String, apiKey: String): String? {
        val err = config.save(baseUrl, model, family, apiKey)
        if (err == null) _testResult.value = null
        return err
    }

    fun test() {
        viewModelScope.launch {
            _testing.value = true
            _testResult.value = backend.testConnection()?.let { it } ?: "OK"
            _testing.value = false
        }
    }

    /** ChatTemplate families the remote model can be tagged with. */
    val families: List<String> = listOf("qwen", "llama", "gemma", "phi4", "mistral")
}
