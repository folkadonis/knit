package com.privateai.gallery.tools

import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Opt-in "Cloud tools" mode.
 *
 * Off by default. When on, agents that emit a `web_search` tool call route
 * through the user-configured SearXNG endpoint — the only way the chat layer
 * ever reaches the network. The toggle is loud-on-purpose: the chat top bar
 * shows an indicator and the privacy bullet in Settings softens accordingly.
 *
 * Endpoint is user-supplied (their own self-hosted instance or a known
 * public one). No default — picking for the user would either point at
 * someone else's free service or pretend a default is "safe".
 */
@Singleton
class CloudToolsConfig @Inject constructor(
    @ApplicationContext context: Context,
) {
    private val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    private val _enabled = MutableStateFlow(prefs.getBoolean(KEY_ENABLED, false))
    val enabled: StateFlow<Boolean> = _enabled.asStateFlow()

    private val _searxngUrl = MutableStateFlow(prefs.getString(KEY_SEARXNG_URL, "") ?: "")
    val searxngUrl: StateFlow<String> = _searxngUrl.asStateFlow()

    fun setEnabled(value: Boolean) {
        _enabled.value = value
        prefs.edit().putBoolean(KEY_ENABLED, value).apply()
    }

    fun setSearxngUrl(value: String) {
        val trimmed = value.trim().trimEnd('/')
        _searxngUrl.value = trimmed
        prefs.edit().putString(KEY_SEARXNG_URL, trimmed).apply()
    }

    /** True if the tool can actually run right now (toggle on AND URL set). */
    fun isWebSearchReady(): Boolean =
        _enabled.value && _searxngUrl.value.isNotBlank()

    private companion object {
        const val PREFS = "cloud_tools_prefs"
        const val KEY_ENABLED = "enabled"
        const val KEY_SEARXNG_URL = "searxng_url"
    }
}
