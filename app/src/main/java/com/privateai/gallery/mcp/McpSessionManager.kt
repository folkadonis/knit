package com.privateai.gallery.mcp

import com.privateai.gallery.tools.RealToolRegistry
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Connects the configured MCP servers and publishes their tools into the
 * [RealToolRegistry] (which drops built-in name collisions and keeps local
 * tools authoritative — see its setMcpTools).
 *
 * Deliberately pull-based: [refresh] is invoked on app start and whenever the
 * user changes the Connections settings — no background reconnect loops. With
 * the global switch off (the default) it simply clears any MCP tools.
 */
@Singleton
class McpSessionManager @Inject constructor(
    private val config: McpConfig,
    private val registry: RealToolRegistry,
) {
    /** Outcome of connecting one configured server. */
    data class ServerStatus(val name: String, val toolCount: Int, val error: String? = null)

    /**
     * (Re)connects every enabled server, replaces the registry's MCP tools with
     * the union of their tools, and returns a per-server status for the UI.
     * Failures are isolated: one unreachable server doesn't block the others.
     */
    suspend fun refresh(): List<ServerStatus> {
        if (!config.enabled.value) {
            registry.setMcpTools(emptyList())
            return emptyList()
        }
        val statuses = mutableListOf<ServerStatus>()
        val allTools = mutableListOf<com.privateai.gallery.tools.Tool>()
        for (server in config.servers.value.filter { it.enabled }) {
            try {
                val client = McpClient(HttpMcpTransport(server.url, server.token))
                client.initialize()
                val tools = McpToolSource.toTools(client, server.name)
                allTools += tools
                statuses += ServerStatus(server.name, tools.size)
            } catch (e: Exception) {
                statuses += ServerStatus(server.name, 0, e.message ?: "connection failed")
            }
        }
        registry.setMcpTools(allTools)
        return statuses
    }
}
