package com.privateai.gallery.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.privateai.gallery.mcp.McpCatalog
import com.privateai.gallery.mcp.McpConfig
import com.privateai.gallery.mcp.McpSessionManager
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import javax.inject.Inject

/** Backs the Settings → Connections (MCP) section: server CRUD + connect status. */
@HiltViewModel
class McpSettingsViewModel @Inject constructor(
    private val config: McpConfig,
    private val session: McpSessionManager,
) : ViewModel() {

    val enabled: StateFlow<Boolean> = config.enabled
    val servers: StateFlow<List<McpConfig.McpServer>> = config.servers

    private val _statuses = MutableStateFlow<List<McpSessionManager.ServerStatus>>(emptyList())
    /** Last refresh outcome per server (tool count or error), for the UI. */
    val statuses: StateFlow<List<McpSessionManager.ServerStatus>> = _statuses.asStateFlow()

    private val _busy = MutableStateFlow(false)
    val busy: StateFlow<Boolean> = _busy.asStateFlow()

    init {
        // Populate per-server statuses the moment the section opens, so servers
        // show "Connected · N tools" without the user having to tap Reconnect.
        // No-op (clears tools) while the global switch is off.
        if (config.enabled.value) refresh()
    }

    fun setEnabled(on: Boolean) {
        config.setEnabled(on)
        refresh()
    }

    /** Curated provider directory shown in the "Browse catalog" UI. */
    val catalog: List<McpCatalog.Entry> = McpCatalog.entries

    /** Returns an error message, or null on success (then reconnects). */
    fun addServer(name: String, url: String, token: String): String? {
        val err = config.addServer(name, url, token)
        if (err == null) refresh()
        return err
    }

    /**
     * Connects a provider from the catalog: builds the URL/token from the
     * user's key (+ slug) and stores it. Returns an error message or null.
     */
    fun addFromCatalog(entry: McpCatalog.Entry, apiKey: String, slug: String): String? {
        val conn = McpCatalog.buildConnection(entry, apiKey, slug)
            .getOrElse { return it.message ?: "Invalid connection details" }
        return addServer(conn.name, conn.url, conn.token)
    }

    fun removeServer(id: String) {
        config.removeServer(id)
        refresh()
    }

    fun setServerEnabled(id: String, on: Boolean) {
        config.setServerEnabled(id, on)
        refresh()
    }

    /** Reconnects all enabled servers and updates per-server statuses. */
    fun refresh() {
        viewModelScope.launch {
            _busy.value = true
            _statuses.value = runCatching { session.refresh() }.getOrDefault(emptyList())
            _busy.value = false
        }
    }
}
