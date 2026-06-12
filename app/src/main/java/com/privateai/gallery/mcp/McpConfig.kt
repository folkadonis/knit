package com.privateai.gallery.mcp

import android.content.Context
import androidx.security.crypto.EncryptedSharedPreferences
import com.privateai.gallery.data.KeyVault
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton

/**
 * User-configured remote MCP servers (Settings → Connections).
 *
 * OFF BY DEFAULT and opt-in per server: connecting an MCP server sends tool
 * calls (and their arguments) to that server — data leaves the phone for those
 * tools, unlike everything else in Knit. The Settings UI labels this clearly.
 * URLs must be https (localhost excepted, for dev); tokens are stored only in
 * [EncryptedSharedPreferences].
 */
@Singleton
class McpConfig @Inject constructor(
    @ApplicationContext context: Context,
    keyVault: KeyVault,
) {
    @Serializable
    data class McpServer(
        val id: String,
        val name: String,
        val url: String,
        val token: String = "",
        val enabled: Boolean = true,
    )

    private val json = Json { ignoreUnknownKeys = true }

    private val prefs by lazy {
        EncryptedSharedPreferences.create(
            context,
            PREFS_NAME,
            keyVault.masterKey,
            EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
            EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM,
        )
    }

    private val _enabled = MutableStateFlow(prefs.getBoolean(KEY_ENABLED, false))
    /** Global MCP switch. False by default — Knit stays fully on-device until
     *  the user explicitly turns connections on. */
    val enabled: StateFlow<Boolean> = _enabled.asStateFlow()

    private val _servers = MutableStateFlow(loadServers())
    val servers: StateFlow<List<McpServer>> = _servers.asStateFlow()

    fun setEnabled(on: Boolean) {
        prefs.edit().putBoolean(KEY_ENABLED, on).apply()
        _enabled.value = on
    }

    /** Adds a server. Returns null and stores it on success, or an error string. */
    fun addServer(name: String, url: String, token: String): String? {
        val trimmedUrl = url.trim()
        val lower = trimmedUrl.lowercase()
        val isLocal = listOf("127.0.0.1", "localhost", "10.0.2.2").any { lower.startsWith("http://$it") }
        if (!lower.startsWith("https://") && !isLocal) {
            return "URL must start with https:// (http is allowed only for localhost)"
        }
        val server = McpServer(
            id = UUID.randomUUID().toString(),
            name = name.trim().ifBlank { trimmedUrl.removePrefix("https://").take(24) },
            url = trimmedUrl,
            token = token.trim(),
        )
        persist(_servers.value + server)
        return null
    }

    fun removeServer(id: String) = persist(_servers.value.filterNot { it.id == id })

    fun setServerEnabled(id: String, on: Boolean) =
        persist(_servers.value.map { if (it.id == id) it.copy(enabled = on) else it })

    private fun persist(list: List<McpServer>) {
        prefs.edit().putString(KEY_SERVERS, json.encodeToString(list)).apply()
        _servers.value = list
    }

    private fun loadServers(): List<McpServer> =
        runCatching {
            json.decodeFromString<List<McpServer>>(prefs.getString(KEY_SERVERS, null) ?: return emptyList())
        }.getOrDefault(emptyList())

    private companion object {
        const val PREFS_NAME = "mcp_config"
        const val KEY_ENABLED = "enabled"
        const val KEY_SERVERS = "servers"
    }
}
