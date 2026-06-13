package com.privateai.gallery.mcp

import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlin.test.Test

/**
 * Unit tests for [McpToolSource.toTools].
 *
 * Uses [FakeTransport] (declared in McpClientTest.kt, same package) to avoid any
 * real network I/O.
 */
class McpToolSourceTest {

    // ── helpers ──────────────────────────────────────────────────────────────

    /** Minimal initialize response accepted by McpClient. */
    private val initResponse = buildJsonObject {
        put("protocolVersion", "2024-11-05")
    }

    /**
     * Builds a canned tools/list response that advertises a single tool named
     * "greet" with one required STRING arg "name".
     */
    private fun makeListResponse() = buildJsonObject {
        put("tools", JsonArray(listOf(
            buildJsonObject {
                put("name", "greet")
                put("description", "Say hello to someone")
                put("inputSchema", buildJsonObject {
                    put("type", "object")
                    put("properties", buildJsonObject {
                        put("name", buildJsonObject {
                            put("type", "string")
                            put("description", "The person to greet")
                        })
                    })
                    put("required", JsonArray(listOf(JsonPrimitive("name"))))
                })
            }
        )))
    }

    /**
     * Canned tools/call success response: one text part, isError=false.
     */
    private fun makeCallSuccessResponse(text: String) = buildJsonObject {
        put("content", JsonArray(listOf(
            buildJsonObject {
                put("type", "text")
                put("text", text)
            }
        )))
        put("isError", JsonPrimitive(false))
    }

    /**
     * Canned tools/call error response: one text part, isError=true.
     */
    private fun makeCallErrorResponse(text: String) = buildJsonObject {
        put("content", JsonArray(listOf(
            buildJsonObject {
                put("type", "text")
                put("text", text)
            }
        )))
        put("isError", JsonPrimitive(true))
    }

    // ── tests ─────────────────────────────────────────────────────────────────

    @Test
    fun `toTools returns one Tool per advertised McpTool with correct name`() = runTest {
        val transport = FakeTransport(mapOf(
            "initialize" to initResponse,
            "tools/list" to makeListResponse(),
        ))
        val client = McpClient(transport)
        client.initialize()

        val tools = McpToolSource.toTools(client)

        assertThat(tools).hasSize(1)
        assertThat(tools[0].name).isEqualTo("greet")
        assertThat(tools[0].description).isEqualTo("Say hello to someone")
        assertThat(tools[0].example).isEmpty()
    }

    @Test
    fun `toTools maps inputSchema to a schema with the declared STRING arg`() = runTest {
        val transport = FakeTransport(mapOf(
            "initialize" to initResponse,
            "tools/list" to makeListResponse(),
        ))
        val client = McpClient(transport)
        client.initialize()

        val tools = McpToolSource.toTools(client)

        assertThat(tools).hasSize(1)
        val schema = tools[0].schema
        assertThat(schema.args).hasSize(1)
        val arg = schema.args[0]
        assertThat(arg.name).isEqualTo("name")
        assertThat(arg.type).isEqualTo(com.privateai.gallery.tools.ArgType.STRING)
        assertThat(arg.required).isTrue()
    }

    @Test
    fun `execute returns result JSON on a successful MCP tool call`() = runTest {
        val transport = FakeTransport(mapOf(
            "initialize" to initResponse,
            "tools/list" to makeListResponse(),
            "tools/call" to makeCallSuccessResponse("Hello, World!"),
        ))
        val client = McpClient(transport)
        client.initialize()

        val tools = McpToolSource.toTools(client)
        val args = buildJsonObject { put("name", "World") }
        val result = tools[0].execute(args)

        assertThat(result["result"]).isEqualTo(JsonPrimitive("Hello, World!"))
        assertThat(result.containsKey("error")).isFalse()
    }

    @Test
    fun `execute returns error JSON when the MCP result isError is true`() = runTest {
        val transport = FakeTransport(mapOf(
            "initialize" to initResponse,
            "tools/list" to makeListResponse(),
            "tools/call" to makeCallErrorResponse("something went wrong"),
        ))
        val client = McpClient(transport)
        client.initialize()

        val tools = McpToolSource.toTools(client)
        val args = buildJsonObject { put("name", "oops") }
        val result = tools[0].execute(args)

        assertThat(result["error"]).isEqualTo(JsonPrimitive("something went wrong"))
        assertThat(result.containsKey("result")).isFalse()
    }
}
