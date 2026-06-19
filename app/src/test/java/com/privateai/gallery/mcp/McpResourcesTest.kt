package com.privateai.gallery.mcp

import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlin.test.Test

/**
 * Tests for MCP resources: client parsing + the synthetic resource tools that
 * [McpToolSource] adds when a server supports `resources/list`.
 * Uses [FakeTransport] (declared in McpClientTest.kt, same package).
 */
class McpResourcesTest {

    private val initResponse = buildJsonObject { put("protocolVersion", "2024-11-05") }

    private val resourcesListResponse = buildJsonObject {
        put("resources", JsonArray(listOf(
            buildJsonObject {
                put("uri", "file:///notes.txt")
                put("name", "Notes")
                put("description", "Meeting notes")
                put("mimeType", "text/plain")
            },
            buildJsonObject { put("uri", "file:///todo.md") }, // name defaults to uri
        )))
    }

    private val resourcesReadResponse = buildJsonObject {
        put("contents", JsonArray(listOf(
            buildJsonObject { put("uri", "file:///notes.txt"); put("text", "line one") },
            buildJsonObject { put("uri", "file:///notes.txt"); put("text", "line two") },
        )))
    }

    private val emptyToolsList = buildJsonObject { put("tools", JsonArray(emptyList())) }

    @Test
    fun `resourcesList parses uri name description and defaults name to uri`() = runTest {
        val client = McpClient(FakeTransport(mapOf(
            "initialize" to initResponse,
            "resources/list" to resourcesListResponse,
        )))
        client.initialize()
        val resources = client.resourcesList()
        assertThat(resources).hasSize(2)
        assertThat(resources[0].uri).isEqualTo("file:///notes.txt")
        assertThat(resources[0].name).isEqualTo("Notes")
        assertThat(resources[1].name).isEqualTo("file:///todo.md")
    }

    @Test
    fun `readResource joins text content parts`() = runTest {
        val client = McpClient(FakeTransport(mapOf(
            "initialize" to initResponse,
            "resources/read" to resourcesReadResponse,
        )))
        client.initialize()
        val result = client.readResource("file:///notes.txt")
        assertThat(result.text).isEqualTo("line one\n\nline two")
        assertThat(result.isError).isFalse()
    }

    @Test
    fun `toTools adds prefixed resource tools when the server supports resources`() = runTest {
        val client = McpClient(FakeTransport(mapOf(
            "initialize" to initResponse,
            "tools/list" to emptyToolsList,
            "resources/list" to resourcesListResponse,
            "resources/read" to resourcesReadResponse,
        )))
        client.initialize()

        val tools = McpToolSource.toTools(client, serverLabel = "My Server!")
        val names = tools.map { it.name }
        assertThat(names).containsExactly("myserver.list_resources", "myserver.read_resource")

        // Names must satisfy the strict MCP tool-name shape used at registration.
        names.forEach { assertThat(com.privateai.gallery.tools.MCP_TOOL_NAME_RE.matches(it)).isTrue() }

        val read = tools.first { it.name.endsWith("read_resource") }
        val ok = read.execute(buildJsonObject { put("uri", "file:///notes.txt") })
        assertThat(ok["result"]).isEqualTo(JsonPrimitive("line one\n\nline two"))

        val missing = read.execute(buildJsonObject {})
        assertThat(missing.containsKey("error")).isTrue()
    }

    @Test
    fun `toTools adds no resource tools when the server lacks resource support`() = runTest {
        // No "resources/list" canned → the probe throws → no resource tools.
        val client = McpClient(FakeTransport(mapOf(
            "initialize" to initResponse,
            "tools/list" to emptyToolsList,
        )))
        client.initialize()
        val tools = McpToolSource.toTools(client, serverLabel = "plain")
        assertThat(tools).isEmpty()
    }
}
