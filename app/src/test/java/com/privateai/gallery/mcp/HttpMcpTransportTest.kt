package com.privateai.gallery.mcp

import com.google.common.truth.Truth.assertThat
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlin.test.Test
import kotlin.test.assertFailsWith

/** Pure tests for the transport's envelope/SSE parsing (no network). */
class HttpMcpTransportTest {

    private val json = Json { ignoreUnknownKeys = true }
    private fun obj(s: String): JsonObject = json.decodeFromString(JsonObject.serializer(), s)

    @Test
    fun `unwrapEnvelope returns the result payload`() {
        val out = HttpMcpTransport.unwrapEnvelope(
            obj("""{"jsonrpc":"2.0","id":1,"result":{"protocolVersion":"2024-11-05"}}"""),
        )
        assertThat(out.jsonObject["protocolVersion"]!!.jsonPrimitive.content)
            .isEqualTo("2024-11-05")
    }

    @Test
    fun `unwrapEnvelope throws McpRpcException on a json-rpc error`() {
        val e = assertFailsWith<McpRpcException> {
            HttpMcpTransport.unwrapEnvelope(
                obj("""{"jsonrpc":"2.0","id":2,"error":{"code":-32601,"message":"Method not found"}}"""),
            )
        }
        assertThat(e.error.code).isEqualTo(-32601)
        assertThat(e.error.message).isEqualTo("Method not found")
    }

    @Test
    fun `extractSseResponse finds the event matching the request id`() {
        val stream = """
            event: message
            data: {"jsonrpc":"2.0","id":7,"result":{"ok":false}}

            event: message
            data: {"jsonrpc":"2.0","id":8,"result":{"ok":true}}

        """.trimIndent()
        val match = HttpMcpTransport.extractSseResponse(stream, 8)
        assertThat(match).isNotNull()
        assertThat(match!!["result"]!!.jsonObject["ok"]!!.jsonPrimitive.content).isEqualTo("true")
    }

    @Test
    fun `extractSseResponse joins multi-line data and skips junk events`() {
        val stream = "data: not-json\n\n" +
            "data: {\"jsonrpc\":\"2.0\",\n" +
            "data: \"id\":3,\"result\":{\"v\":42}}\n\n"
        val match = HttpMcpTransport.extractSseResponse(stream, 3)
        assertThat(match).isNotNull()
        assertThat(match!!["result"]!!.jsonObject["v"]!!.jsonPrimitive.content).isEqualTo("42")
    }

    @Test
    fun `extractSseResponse returns null when no id matches`() {
        assertThat(
            HttpMcpTransport.extractSseResponse("""data: {"jsonrpc":"2.0","id":1,"result":{}}""" + "\n\n", 99),
        ).isNull()
    }

    @Test
    fun `constructor rejects plain http for non-localhost`() {
        assertFailsWith<IllegalArgumentException> { HttpMcpTransport("http://example.com/mcp") }
        // Localhost variants are allowed for dev (adb reverse / emulator).
        HttpMcpTransport("http://127.0.0.1:8080/mcp")
        HttpMcpTransport("https://mcp.example.com/mcp")
    }
}
