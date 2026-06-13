package com.privateai.gallery.inference

import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Persisted, user-tunable [GenerationParams]. The chat layer reads [current]
 * when it kicks off each turn, so changes take effect on the next message
 * without reloading the model.
 */
@Singleton
class GenerationSettings @Inject constructor(
    @ApplicationContext context: Context,
) {
    private val prefs = context.getSharedPreferences("generation_prefs", Context.MODE_PRIVATE)

    private val _params = MutableStateFlow(load())
    val params: StateFlow<GenerationParams> = _params.asStateFlow()

    val current: GenerationParams get() = _params.value

    fun setTemperature(v: Float) = update { it.copy(temperature = v.coerceIn(GenerationParams.TEMP_MIN, GenerationParams.TEMP_MAX)) }
    fun setTopK(v: Int) = update { it.copy(topK = v.coerceIn(GenerationParams.TOPK_MIN, GenerationParams.TOPK_MAX)) }
    fun setTopP(v: Float) = update { it.copy(topP = v.coerceIn(GenerationParams.TOPP_MIN, GenerationParams.TOPP_MAX)) }
    fun setMaxTokens(v: Int) = update { it.copy(maxTokens = v.coerceIn(GenerationParams.MAXTOK_MIN, GenerationParams.MAXTOK_MAX)) }
    fun setRepeatPenalty(v: Float) = update { it.copy(repeatPenalty = v.coerceIn(GenerationParams.PENALTY_MIN, GenerationParams.PENALTY_MAX)) }

    fun resetToDefaults() {
        _params.value = GenerationParams.DEFAULT
        persist(_params.value)
    }

    private inline fun update(transform: (GenerationParams) -> GenerationParams) {
        val next = transform(_params.value)
        _params.value = next
        persist(next)
    }

    private fun persist(p: GenerationParams) {
        prefs.edit()
            .putFloat(K_TEMP, p.temperature)
            .putInt(K_TOPK, p.topK)
            .putFloat(K_TOPP, p.topP)
            .putInt(K_MAXTOK, p.maxTokens)
            .putFloat(K_PENALTY, p.repeatPenalty)
            .apply()
    }

    private fun load(): GenerationParams {
        val d = GenerationParams.DEFAULT
        // One-time migration: early builds defaulted maxTokens to 2048, which let
        // models ramble for ~200s on CPU. Pull any old stored value down to the
        // new sensible default once (the user can still raise it in Settings).
        if (prefs.getInt(K_VERSION, 0) < 1) {
            val storedMax = prefs.getInt(K_MAXTOK, d.maxTokens)
            if (storedMax > 1024) {
                prefs.edit().putInt(K_MAXTOK, d.maxTokens).putInt(K_VERSION, 1).apply()
            } else {
                prefs.edit().putInt(K_VERSION, 1).apply()
            }
        }
        return GenerationParams(
            temperature = prefs.getFloat(K_TEMP, d.temperature),
            topK = prefs.getInt(K_TOPK, d.topK),
            topP = prefs.getFloat(K_TOPP, d.topP),
            maxTokens = prefs.getInt(K_MAXTOK, d.maxTokens),
            repeatPenalty = prefs.getFloat(K_PENALTY, d.repeatPenalty),
        )
    }

    private companion object {
        const val K_TEMP = "temperature"
        const val K_TOPK = "top_k"
        const val K_TOPP = "top_p"
        const val K_MAXTOK = "max_tokens"
        const val K_PENALTY = "repeat_penalty"
        const val K_VERSION = "settings_version"
    }
}
