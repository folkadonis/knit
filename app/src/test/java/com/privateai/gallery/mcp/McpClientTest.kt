package com.privateai.gallery.mcp

import com.google.common.truth.Truth.assertThat
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlin.test.Test

// ── Task A1 smoke: types compile ─────────────────────────────────────────────

class McpTypesTest {

    @Test
    fun `JsonRpcRequest holds id, method, params`() {
        val req = JsonRpcRequest(id = 1, method = "tools/list", params = null)
        assertThat(req.id).isEqualTo(1)
        assertThat(req.method).isEqualTo("tools/list")
        assertThat(req.params).isNull()
    }

    @Test
    fun `McpTool holds name description and inputSchema`() {
        val schema = buildJsonObject {
            put("type", "object")
        }
        val tool = McpTool(
            name = "do_thing",
            description = "Does a thing",
            inputSchema = schema,
        )
        assertThat(tool.name).isEqualTo("do_thing")
        assertThat(tool.description).isEqualTo("Does a thing")
        assertThat(tool.inputSchema).isEqualTo(schema)
    }

    @Test
    fun `McpResult holds text and isError`() {
        val ok = McpResult(text = "hello", isError = false)
        assertThat(ok.text).isEqualTo("hello")
        assertThat(ok.isError).isFalse()

        val err = McpResult(text = "boom", isError = true)
        assertThat(err.isError).isTrue()
    }
}

// ── Task A2: FakeTransport + McpClient ───────────────────────────────────────

class FakeTransport(private val responses: Map<String, JsonElement>) : McpTransport {
    val calls = mutableListOf<Pair<String, JsonObject?>>()

    override suspend fun rpc(method: String, params: JsonObject?): JsonElement {
        calls += method to params
        return responses[method] ?: error("no canned response for $method")
    }
}

class McpClientTest {

    private fun makeTransport(): FakeTransport {
        val initResponse = buildJsonObject {
            put("protocolVersion", "2024-11-05")
            put("serverInfo", buildJsonObject {
                put("name", "test-server")
                put("version", "1.0")
            })
        }

        val toolsListResponse = buildJsonObject {
            put("tools", kotlinx.serialization.json.JsonArray(
                listOf(
                    buildJsonObject {
                        put("name", "search")
                        put("description", "Search the web")
                        put("inputSchema", buildJsonObject {
                            put("type", "object")
                            put("properties", buildJsonObject {
                                put("query", buildJsonObject { put("type", "string") })
                            })
                            put("required", kotlinx.serialization.json.JsonArray(
                                listOf(kotlinx.serialization.json.JsonPrimitive("query"))
                            ))
                        })
                    }
                )
            ))
        }

        val toolsCallResponse = buildJsonObject {
            put("content", kotlinx.serialization.json.JsonArray(
                listOf(
                    buildJsonObject {
                        put("type", "text")
                        put("text", "Result text A")
                    },
                    buildJsonObject {
                        put("type", "text")
                        put("text", "Result text B")
                    }
                )
            ))
            put("isError", kotlinx.serialization.json.JsonPrimitive(false))
        }

        return FakeTransport(
            mapOf(
                "initialize" to initResponse,
                "tools/list" to toolsListResponse,
                "tools/call" to toolsCallResponse,
            )
        )
    }

    @Test
    fun `initialize sends initialize RPC`() = kotlinx.coroutines.test.runTest {
        val transport = makeTransport()
        val client = McpClient(transport)
        client.initialize()
        assertThat(transport.calls.map { it.first }).contains("initialize")
    }

    @Test
    fun `toolsList returns parsed McpTools`() = kotlinx.coroutines.test.runTest {
        val transport = makeTransport()
        val client = McpClient(transport)
        client.initialize()
        val tools = client.toolsList()

        assertThat(tools).hasSize(1)
        assertThat(tools[0].name).isEqualTo("search")
        assertThat(tools[0].description).isEqualTo("Search the web")
        assertThat(tools[0].inputSchema).isNotNull()
    }

    @Test
    fun `toolsList skips a malformed entry missing a name`() = kotlinx.coroutines.test.runTest {
        val listResponse = buildJsonObject {
            put("tools", kotlinx.serialization.json.JsonArray(listOf(
                buildJsonObject { put("name", "good"); put("description", "ok") },
                buildJsonObject { put("description", "no name here") }, // malformed → skipped
            )))
        }
        val transport = FakeTransport(mapOf(
            "initialize" to buildJsonObject { put("protocolVersion", "2024-11-05") },
            "tools/list" to listResponse,
        ))
        val client = McpClient(transport)
        client.initialize()
        val tools = client.toolsList()
        assertThat(tools).hasSize(1)
        assertThat(tools.single().name).isEqualTo("good")
    }

    @Test
    fun `callTool joins text parts into McpResult`() = kotlinx.coroutines.test.runTest {
        val transport = makeTransport()
        val client = McpClient(transport)
        client.initialize()

        val result = client.callTool("search", buildJsonObject { put("query", "kotlin") })
        assertThat(result.text).isEqualTo("Result text A Result text B")
        assertThat(result.isError).isFalse()
    }

    @Test
    fun `callTool with isError true yields McpResult with isError true`() = kotlinx.coroutines.test.runTest {
        val errorResponse = buildJsonObject {
            put("content", kotlinx.serialization.json.JsonArray(
                listOf(buildJsonObject {
                    put("type", "text")
                    put("text", "something broke")
                })
            ))
            put("isError", kotlinx.serialization.json.JsonPrimitive(true))
        }
        val transport = FakeTransport(
            mapOf(
                "initialize" to buildJsonObject { put("protocolVersion", "2024-11-05") },
                "tools/call" to errorResponse,
            )
        )
        val client = McpClient(transport)
        client.initialize()
        val result = client.callTool("bad_tool", buildJsonObject {})
        assertThat(result.isError).isTrue()
        assertThat(result.text).isEqualTo("something broke")
    }
}
