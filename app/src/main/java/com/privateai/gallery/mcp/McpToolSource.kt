package com.privateai.gallery.mcp

import com.privateai.gallery.tools.Tool
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject

/**
 * Bridges an MCP server's advertised tools into Knit [Tool] instances.
 *
 * Each [McpTool] returned by the server is wrapped as a [Tool] whose:
 * - [Tool.name] and [Tool.description] come directly from the MCP advertisement.
 * - [Tool.schema] is produced by [McpSchemaMapper.toToolSchema] so that the runtime
 *   can validate and coerce arguments before forwarding them to the server.
 * - [Tool.execute] delegates to [McpClient.callTool] and translates the
 *   [McpResult] into a plain [JsonObject]: `{"result":"..."}` on success or
 *   `{"error":"..."}` when [McpResult.isError] is true.
 */
object McpToolSource {

    /**
     * Calls [McpClient.toolsList] and converts every advertised tool into a
     * Knit [Tool] that dispatches back through [client] at call time.
     *
     * @param client An already-initialized [McpClient].
     * @return One [Tool] per tool the server advertises; empty when the server
     *         has no tools or the transport returns an empty list.
     */
    suspend fun toTools(client: McpClient): List<Tool> {
        val mcpTools = client.toolsList()
        return mcpTools.map { mcpTool ->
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
        }
    }
}
