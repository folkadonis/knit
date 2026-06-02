package com.privateai.gallery.voice

import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Persisted voice preferences. Currently just "speak replies" — when on (and
 * the TTS voice is downloaded), the chat layer speaks each assistant reply
 * aloud as it completes. OFF by default (don't surprise users with audio).
 */
@Singleton
class VoicePrefs @Inject constructor(
    @ApplicationContext context: Context,
) {
    private val prefs = context.getSharedPreferences("voice_prefs", Context.MODE_PRIVATE)

    private val _speakReplies = MutableStateFlow(prefs.getBoolean(KEY_SPEAK, false))
    val speakReplies: StateFlow<Boolean> = _speakReplies.asStateFlow()

    fun setSpeakReplies(value: Boolean) {
        prefs.edit().putBoolean(KEY_SPEAK, value).apply()
        _speakReplies.value = value
    }

    private companion object {
        const val KEY_SPEAK = "speak_replies"
    }
}
