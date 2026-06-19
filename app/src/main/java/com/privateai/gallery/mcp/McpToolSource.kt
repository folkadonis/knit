package com.privateai.gallery.mcp

import com.privateai.gallery.tools.ArgSpec
import com.privateai.gallery.tools.ArgType
import com.privateai.gallery.tools.Tool
import com.privateai.gallery.tools.ToolSchema
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject

/**
 * Bridges an MCP server's advertised tools (and resources) into Knit [Tool]s.
 *
 * Each [McpTool] returned by the server is wrapped as a [Tool] whose:
 * - [Tool.name] and [Tool.description] come directly from the MCP advertisement.
 * - [Tool.schema] is produced by [McpSchemaMapper.toToolSchema] so that the runtime
 *   can validate and coerce arguments before forwarding them to the server.
 * - [Tool.execute] delegates to [McpClient.callTool] and translates the
 *   [McpResult] into a plain [JsonObject]: `{"result":"..."}` on success or
 *   `{"error":"..."}` when [McpResult.isError] is true.
 *
 * If the server also exposes resources (`resources/list`), two synthetic tools
 * are added so agents can browse and read them on demand through the same tool
 * mechanism: `<prefix>.list_resources` and `<prefix>.read_resource`. The prefix
 * is derived from the user's server label, keeping the names unique per server.
 */
object McpToolSource {

    /**
     * Calls [McpClient.toolsList] (and probes resources) and converts everything
     * into Knit [Tool]s that dispatch back through [client] at call time.
     *
     * @param client      An already-initialized [McpClient].
     * @param serverLabel The user's label for this server; used to namespace the
     *                    synthetic resource tools so two servers don't collide.
     * @return One [Tool] per advertised tool, plus resource tools when supported.
     */
    suspend fun toTools(client: McpClient, serverLabel: String = ""): List<Tool> {
        val tools = client.toolsList().map { mcpTool ->
            Tool(
                name = mcpTool.name,
                description = mcpTool.description,
                example = "",
                schema = McpSchemaMapper.toToolSchema(mcpTool.inputSchema),
                execute = { args: JsonObject ->
                    val result = client.callTool(mcpTool.name, args)
                    if (result.isError) {
                        buildJsonObject { put("error", JsonPrimitive(result.text)) }
                    } else {
                        buildJsonObject { put("result", JsonPrimitive(result.text)) }
                    }
                },
            )
        }.toMutableList()

        // Probe resources. A server without resource support replies with a
        // method-not-found error → we simply add no resource tools.
        val supportsResources = runCatching { client.resourcesList() }.isSuccess
        if (supportsResources) {
            val prefix = resourcePrefix(serverLabel)
            val label = serverLabel.ifBlank { "this" }
            tools += Tool(
                name = "$prefix.list_resources",
                description = "List readable resources exposed by the $label MCP server (returns uri — name per line).",
                example = "",
                execute = {
                    val list = client.resourcesList()
                    val text = if (list.isEmpty()) "no resources available"
                    else list.joinToString("\n") { "${it.uri} — ${it.name}" }
                    buildJsonObject { put("result", JsonPrimitive(text)) }
                },
            )
            tools += Tool(
                name = "$prefix.read_resource",
                description = "Read a resource from the $label MCP server by its uri (get the uri from $prefix.list_resources).",
                example = "",
                schema = ToolSchema(listOf(ArgSpec("uri", ArgType.STRING, required = true))),
                execute = { args: JsonObject ->
                    val uri = (args["uri"] as? JsonPrimitive)?.content.orEmpty()
                    if (uri.isBlank()) {
                        buildJsonObject { put("error", JsonPrimitive("uri is required")) }
                    } else {
                        val result = client.readResource(uri)
                        buildJsonObject { put("result", JsonPrimitive(result.text)) }
                    }
                },
            )
        }
        return tools
    }

    /** Alphanumeric, length-capped prefix for synthetic resource tool names,
     *  so the result matches the strict MCP tool-name shape. */
    private fun resourcePrefix(serverLabel: String): String {
        val clean = serverLabel.lowercase().filter { it.isLetterOrDigit() }.take(40)
        return clean.ifBlank { "mcp" }
    }
}
