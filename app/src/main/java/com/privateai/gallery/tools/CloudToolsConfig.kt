package com.privateai.gallery.tools

import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Read-only view of [CloudToolsConfig] for consumers that only need to ask
 * "is cloud tools on right now". Extracted so unit tests (the chat layer) can
 * stub it without standing up SharedPreferences.
 */
interface CloudToolsAccess {
    val enabled: StateFlow<Boolean>
}

/**
 * Opt-in "Cloud tools" mode.
 *
 * Off by default. When on, agents that emit a `web_search` tool call route
 * through a SearXNG endpoint — the only way the chat layer ever reaches the
 * network. The toggle is loud-on-purpose: the chat top bar shows an indicator
 * and the privacy bullet in Settings softens accordingly.
 *
 * Ships with a public-instance default ([DEFAULT_URL]) so the feature works
 * the moment the toggle flips on. Users who want full privacy can paste
 * their own self-hosted SearXNG URL; saving blank reverts to the default.
 */
@Singleton
class CloudToolsConfig @Inject constructor(
    @ApplicationContext context: Context,
) : CloudToolsAccess {
    private val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    private val _enabled = MutableStateFlow(prefs.getBoolean(KEY_ENABLED, false))
    override val enabled: StateFlow<Boolean> = _enabled.asStateFlow()

    private val _searxngUrl = MutableStateFlow(loadUrl())
    val searxngUrl: StateFlow<String> = _searxngUrl.asStateFlow()

    /** True when the active URL is the bundled public default, not user-set. */
    fun isUsingDefault(): Boolean = _searxngUrl.value == DEFAULT_URL &&
        prefs.getString(KEY_SEARXNG_URL, "").isNullOrBlank()

    fun setEnabled(value: Boolean) {
        _enabled.value = value
        prefs.edit().putBoolean(KEY_ENABLED, value).apply()
    }

    /** Persists [value]. Blank input clears the override and falls back to [DEFAULT_URL]. */
    fun setSearxngUrl(value: String) {
        val trimmed = value.trim().trimEnd('/')
        if (trimmed.isBlank()) {
            prefs.edit().remove(KEY_SEARXNG_URL).apply()
            _searxngUrl.value = DEFAULT_URL
        } else {
            prefs.edit().putString(KEY_SEARXNG_URL, trimmed).apply()
            _searxngUrl.value = trimmed
        }
    }

    /** True if the tool can actually run right now (toggle on AND URL non-empty). */
    fun isWebSearchReady(): Boolean =
        _enabled.value && _searxngUrl.value.isNotBlank()

    private fun loadUrl(): String {
        val saved = prefs.getString(KEY_SEARXNG_URL, "")?.trim().orEmpty()
        return if (saved.isBlank()) DEFAULT_URL else saved
    }

    companion object {
        /** Public SearXNG instance bundled as the starter endpoint. */
        const val DEFAULT_URL = "https://serxng-deployment-production.up.railway.app"
        private const val PREFS = "cloud_tools_prefs"
        private const val KEY_ENABLED = "enabled"
        private const val KEY_SEARXNG_URL = "searxng_url"
    }
}
