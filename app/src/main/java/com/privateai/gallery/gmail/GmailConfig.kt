package com.privateai.gallery.gmail

import android.content.Context
import androidx.security.crypto.EncryptedSharedPreferences
import com.privateai.gallery.data.KeyVault
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Per-user OAuth config. The user pastes the Client ID of their own Google
 * Cloud OAuth client in Settings; we never embed a developer Client ID in
 * the APK.
 *
 * The redirect scheme is fixed by the manifestPlaceholder (see build.gradle.kts)
 * — the user must register that URI in their Google Cloud project's
 * "Web Application" OAuth client.
 *
 * Endpoints, scopes, and the Gmail REST base are all constants here because
 * they're inherent to Google's API, not user-tunable.
 */
@Singleton
class GmailConfig @Inject constructor(
    @ApplicationContext context: Context,
    keyVault: KeyVault,
) {
    private val prefs by lazy {
        EncryptedSharedPreferences.create(
            context,
            PREFS_NAME,
            keyVault.masterKey,
            EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
            EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM,
        )
    }

    private val _clientId = MutableStateFlow(prefs.getString(KEY_CLIENT_ID, null).orEmpty())

    /** Current OAuth Client ID, or empty if the user hasn't configured one. */
    val clientId: StateFlow<String> = _clientId.asStateFlow()

    fun setClientId(id: String) {
        val trimmed = id.trim()
        prefs.edit().putString(KEY_CLIENT_ID, trimmed).apply()
        _clientId.value = trimmed
    }

    fun clearClientId() {
        prefs.edit().remove(KEY_CLIENT_ID).apply()
        _clientId.value = ""
    }

    fun hasClientId(): Boolean = _clientId.value.isNotEmpty()

    /**
     * The OAuth redirect URI, DERIVED from the current client ID.
     *
     * Google installed/desktop OAuth clients accept exactly one custom-scheme
     * redirect: the "reversed client ID". For client ID
     *   123-abc.apps.googleusercontent.com
     * the redirect is
     *   com.googleusercontent.apps.123-abc:/oauth2redirect
     *
     * Deriving it means the redirect always matches the entered client, so we
     * never hit redirect_uri_mismatch. The catch: the manifest intent-filter
     * scheme is static (set in build.gradle.kts → appAuthRedirectScheme), so
     * the OS only routes the post-consent intent back to us when the entered
     * client's reversed scheme equals the baked manifest scheme. Switching to
     * a different Google project therefore needs a one-line manifest change +
     * rebuild. Within one project, key rotation just works.
     */
    fun redirectUri(): String = "${reversedScheme(_clientId.value)}:/oauth2redirect"

    companion object {
        /** Strips the .apps.googleusercontent.com suffix and reverses to the
         *  com.googleusercontent.apps.<id> scheme Google expects. */
        fun reversedScheme(clientId: String): String {
            val bare = clientId.trim().removeSuffix(".apps.googleusercontent.com")
            return "com.googleusercontent.apps.$bare"
        }

        const val AUTH_ENDPOINT = "https://accounts.google.com/o/oauth2/v2/auth"
        const val TOKEN_ENDPOINT = "https://oauth2.googleapis.com/token"

        val SCOPES = listOf(
            "https://www.googleapis.com/auth/gmail.readonly",
            "https://www.googleapis.com/auth/gmail.modify",
            "https://www.googleapis.com/auth/gmail.send",
            "openid",
            "email",
        )

        const val GMAIL_API_BASE = "https://gmail.googleapis.com/gmail/v1/users/me"

        private const val PREFS_NAME = "gmail_config"
        private const val KEY_CLIENT_ID = "client_id"
    }
}
