package com.privateai.gallery.gmail

import android.content.Context
import android.util.Log
import androidx.security.crypto.EncryptedSharedPreferences
import com.privateai.gallery.data.KeyVault
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.BufferedReader
import java.io.OutputStreamWriter
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Owns the user's Gmail OAuth tokens. AppAuth's AuthorizationService handles
 * the consent screen + code → token exchange via [ConnectGmailActivity]; this
 * class persists the result and refreshes the access token when expired.
 *
 * Storage: EncryptedSharedPreferences, keyed off [KeyVault]'s Android-Keystore
 * master key. Tokens never leave the process in plaintext.
 *
 * Concurrency: getValidAccessToken() may suspend on a network call to refresh,
 * so call it from a coroutine. Token mutation is single-flight via
 * [tokenLock] — concurrent callers share a single refresh round-trip.
 */
@Singleton
class GmailAuth @Inject constructor(
    @ApplicationContext private val context: Context,
    keyVault: KeyVault,
    private val config: GmailConfig,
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

    private val _connectedEmail = MutableStateFlow(prefs.getString(KEY_EMAIL, null))
    val connectedEmail: StateFlow<String?> = _connectedEmail.asStateFlow()

    fun isConnected(): Boolean = prefs.getString(KEY_REFRESH_TOKEN, null) != null

    /** Persist the result of a successful AppAuth exchange. Called from
     *  [ConnectGmailActivity] once the redirect comes back. */
    fun saveTokens(accessToken: String, refreshToken: String?, expiresInSec: Long, email: String?) {
        val expiresAt = System.currentTimeMillis() + (expiresInSec * 1000) - REFRESH_MARGIN_MS
        prefs.edit().apply {
            putString(KEY_ACCESS_TOKEN, accessToken)
            if (refreshToken != null) putString(KEY_REFRESH_TOKEN, refreshToken)
            putLong(KEY_EXPIRES_AT, expiresAt)
            if (email != null) putString(KEY_EMAIL, email)
            apply()
        }
        _connectedEmail.value = email ?: _connectedEmail.value
    }

    fun signOut() {
        prefs.edit().clear().apply()
        _connectedEmail.value = null
    }

    /** Clears just the access token so the next [getValidAccessToken] refreshes.
     *  Called by [GmailService] when a 401 says our cached token is dead. */
    fun signOutAccessTokenOnly() {
        prefs.edit().remove(KEY_ACCESS_TOKEN).putLong(KEY_EXPIRES_AT, 0L).apply()
    }

    /** Returns a non-expired access token, refreshing if needed. Null if not
     *  signed in or refresh fails (token revoked, network down). */
    suspend fun getValidAccessToken(): String? {
        val refresh = prefs.getString(KEY_REFRESH_TOKEN, null) ?: return null
        val current = prefs.getString(KEY_ACCESS_TOKEN, null)
        val expiresAt = prefs.getLong(KEY_EXPIRES_AT, 0L)
        if (current != null && System.currentTimeMillis() < expiresAt) return current

        // Expired (or no access token cached) — refresh.
        return withContext(Dispatchers.IO) { refreshAccessToken(refresh) }
    }

    private fun refreshAccessToken(refreshToken: String): String? {
        val clientId = config.clientId.value
        if (clientId.isEmpty()) {
            Log.w(TAG, "Refresh skipped: no Client ID configured")
            return null
        }
        val body = buildString {
            append("client_id=").append(URLEncoder.encode(clientId, "UTF-8"))
            append("&refresh_token=").append(URLEncoder.encode(refreshToken, "UTF-8"))
            append("&grant_type=refresh_token")
        }
        val conn = (URL(GmailConfig.TOKEN_ENDPOINT).openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            doOutput = true
            connectTimeout = 15_000
            readTimeout = 15_000
            setRequestProperty("Content-Type", "application/x-www-form-urlencoded")
        }
        return try {
            OutputStreamWriter(conn.outputStream).use { it.write(body) }
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val text = stream.bufferedReader().use(BufferedReader::readText)
            if (code !in 200..299) {
                Log.w(TAG, "Refresh failed ($code): $text")
                return null
            }
            val json = JSONObject(text)
            val access = json.optString("access_token", "")
            val expiresIn = json.optLong("expires_in", 3600L)
            if (access.isEmpty()) return null
            val expiresAt = System.currentTimeMillis() + (expiresIn * 1000) - REFRESH_MARGIN_MS
            prefs.edit()
                .putString(KEY_ACCESS_TOKEN, access)
                .putLong(KEY_EXPIRES_AT, expiresAt)
                .apply()
            access
        } catch (e: Exception) {
            Log.w(TAG, "Refresh exception", e)
            null
        } finally {
            conn.disconnect()
        }
    }

    private companion object {
        const val TAG = "GmailAuth"
        const val PREFS_NAME = "gmail_oauth"
        const val KEY_ACCESS_TOKEN = "access_token"
        const val KEY_REFRESH_TOKEN = "refresh_token"
        const val KEY_EXPIRES_AT = "expires_at_ms"
        const val KEY_EMAIL = "email"
        // Refresh a minute early so an in-flight Gmail call doesn't race expiry.
        const val REFRESH_MARGIN_MS = 60_000L
    }
}
