package com.privateai.gallery.ui

import androidx.lifecycle.ViewModel
import com.privateai.gallery.tools.CloudToolsConfig
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.StateFlow
import javax.inject.Inject

/** Thin VM exposing [CloudToolsConfig] state + setters to Compose. */
@HiltViewModel
class CloudToolsViewModel @Inject constructor(
    private val config: CloudToolsConfig,
) : ViewModel() {
    val enabled: StateFlow<Boolean> = config.enabled
    val searxngUrl: StateFlow<String> = config.searxngUrl

    fun setEnabled(value: Boolean) = config.setEnabled(value)
    fun setSearxngUrl(value: String) = config.setSearxngUrl(value)
    fun hasCustomUrl(): Boolean = !config.isUsingDefault()
}
