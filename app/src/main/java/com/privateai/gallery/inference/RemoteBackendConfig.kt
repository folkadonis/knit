package com.privateai.gallery.inference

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
 * Config for the optional REMOTE backend — a model running on the user's own
 * laptop (Ollama or any OpenAI/Ollama-compatible server on the LAN) that the
 * phone talks to over the network.
 *
 * OFF BY DEFAULT and opt-in: enabling it means prompts leave the phone, unlike
 * the on-device backends. Plain http is allowed only for private-LAN addresses
 * (home Wi-Fi) — public hosts must be https. The API key (rarely needed for a
 * local Ollama) is stored in [EncryptedSharedPreferences].
 */
@Singleton
class RemoteBackendConfig @Inject constructor(
    @ApplicationContext context: Context,
    keyVault: KeyVault,
) {
    data class Settings(
        val enabled: Boolean = false,
        val baseUrl: String = "",
        val model: String = "",
        /** ChatTemplate family Knit applies before sending (raw mode) — must
         *  match the remote model so markers line up. */
        val family: String = "qwen",
        val apiKey: String = "",
    ) {
        val configured: Boolean get() = baseUrl.isNotBlank() && model.isNotBlank()
    }

    private val prefs by lazy {
        EncryptedSharedPreferences.create(
            context,
            PREFS_NAME,
            keyVault.masterKey,
            EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
            EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM,
        )
    }

    private val _settings = MutableStateFlow(load())
    val settings: StateFlow<Settings> = _settings.asStateFlow()

    /** Current value for the (non-Compose) backend to read at generate time. */
    val current: Settings get() = _settings.value

    fun setEnabled(on: Boolean) = persist(_settings.value.copy(enabled = on))

    /** Saves connection details. Returns an error message, or null on success. */
    fun save(baseUrl: String, model: String, family: String, apiKey: String): String? {
        val url = baseUrl.trim().trimEnd('/')
        val err = validateUrl(url)
        if (err != null) return err
        if (model.isBlank()) return "Model name is required (e.g. llama3.2, qwen3:1.7b)"
        persist(
            _settings.value.copy(
                baseUrl = url,
                model = model.trim(),
                family = family.trim().ifBlank { "qwen" },
                apiKey = apiKey.trim(),
            ),
        )
        return null
    }

    private fun persist(s: Settings) {
        prefs.edit()
            .putBoolean(K_ENABLED, s.enabled)
            .putString(K_URL, s.baseUrl)
            .putString(K_MODEL, s.model)
            .putString(K_FAMILY, s.family)
            .putString(K_KEY, s.apiKey)
            .apply()
        _settings.value = s
    }

    private fun load(): Settings = Settings(
        enabled = prefs.getBoolean(K_ENABLED, false),
        baseUrl = prefs.getString(K_URL, "").orEmpty(),
        model = prefs.getString(K_MODEL, "").orEmpty(),
        family = prefs.getString(K_FAMILY, "qwen").orEmpty().ifBlank { "qwen" },
        apiKey = prefs.getString(K_KEY, "").orEmpty(),
    )

    companion object {
        private const val PREFS_NAME = "remote_backend"
        private const val K_ENABLED = "enabled"
        private const val K_URL = "base_url"
        private const val K_MODEL = "model"
        private const val K_FAMILY = "family"
        private const val K_KEY = "api_key"

        /** Private-LAN + loopback ranges where plain http is acceptable. */
        private val LAN_HTTP = Regex(
            """^http://(localhost|127\.0\.0\.1|10\.\d{1,3}\.\d{1,3}\.\d{1,3}|192\.168\.\d{1,3}\.\d{1,3}|172\.(1[6-9]|2\d|3[01])\.\d{1,3}\.\d{1,3})(:\d+)?(/.*)?$""",
        )

        /** Null if [url] is acceptable, else a user-facing reason. */
        fun validateUrl(url: String): String? = when {
            url.isBlank() -> "Server URL is required"
            url.startsWith("https://") -> null
            LAN_HTTP.matches(url) -> null
            url.startsWith("http://") ->
                "Plain http is only allowed for a local-network address (192.168.x.x, 10.x, localhost). Use https for anything else."
            else -> "URL must start with http:// (LAN) or https://"
        }
    }
}
