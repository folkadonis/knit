package com.privateai.gallery.ui

import androidx.lifecycle.ViewModel
import com.privateai.gallery.inference.GenerationParams
import com.privateai.gallery.inference.GenerationSettings
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.StateFlow
import javax.inject.Inject

@HiltViewModel
class GenerationSettingsViewModel @Inject constructor(
    private val settings: GenerationSettings,
) : ViewModel() {
    val params: StateFlow<GenerationParams> = settings.params

    fun setTemperature(v: Float) = settings.setTemperature(v)
    fun setTopK(v: Int) = settings.setTopK(v)
    fun setTopP(v: Float) = settings.setTopP(v)
    fun setMaxTokens(v: Int) = settings.setMaxTokens(v)
    fun setRepeatPenalty(v: Float) = settings.setRepeatPenalty(v)
    fun reset() = settings.resetToDefaults()
}
