package com.privateai.gallery.mcp

import kotlinx.serialization.json.JsonObject

/**
 * One tool advertised by a remote MCP server, as returned by the `tools/list` RPC.
 *
 * @param name        Unique tool name (used as the RPC identifier in `tools/call`).
 * @param description Human-readable description forwarded to the model's tool prompt.
 * @param inputSchema Raw JSON-Schema object describing the tool's arguments.
 *                    Passed to [McpSchemaMapper] to produce a [com.privateai.gallery.tools.ToolSchema].
 */
data class McpTool(
    val name: String,
    val description: String,
    val inputSchema: JsonObject,
)

/**
 * Result of a `tools/call` RPC.
 *
 * The MCP spec allows multiple content parts; [McpClient] joins all `type=text`
 * parts into a single [text] string separated by spaces.
 *
 * @param text    Joined text from all text-type content parts.
 * @param isError True when the server set `isError: true` in the call response,
 *                indicating a tool-level error (distinct from a JSON-RPC transport error).
 */
data class McpResult(
    val text: String,
    val isError: Boolean,
)

/**
 * One readable resource advertised by a remote MCP server (`resources/list`).
 *
 * @param uri         Opaque identifier passed back to `resources/read`.
 * @param name        Human-readable label.
 * @param description Optional summary.
 * @param mimeType    Optional MIME type (e.g. "text/plain"); blank when unknown.
 */
data class McpResource(
    val uri: String,
    val name: String,
    val description: String = "",
    val mimeType: String = "",
)
