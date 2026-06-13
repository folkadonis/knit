package com.privateai.gallery.mcp

import com.google.common.truth.Truth.assertThat
import kotlin.test.Test

class McpCatalogTest {

    private val composio = McpCatalog.entryById("composio")!!
    private val smithery = McpCatalog.entryById("smithery")!!

    @Test
    fun `bearer gateway stores the key as token and a fixed url`() {
        val conn = McpCatalog.buildConnection(composio, apiKey = "sk_live_123").getOrThrow()
        assertThat(conn.url).isEqualTo("https://connect.composio.dev/mcp")
        assertThat(conn.token).isEqualTo("sk_live_123")
        assertThat(conn.name).isEqualTo("Composio")
    }

    @Test
    fun `query-key registry embeds the slug and url-encoded key, no bearer token`() {
        val conn = McpCatalog.buildConnection(smithery, apiKey = "a b/c", slug = "Exa").getOrThrow()
        assertThat(conn.url).isEqualTo("https://server.smithery.ai/exa/mcp?api_key=a+b%2Fc")
        assertThat(conn.token).isEmpty()
        assertThat(conn.name).isEqualTo("Smithery server: exa")
    }

    @Test
    fun `missing key is rejected with the provider's key label`() {
        val err = McpCatalog.buildConnection(composio, apiKey = "  ").exceptionOrNull()
        assertThat(err).isNotNull()
        assertThat(err!!.message).contains("Composio API key")
    }

    @Test
    fun `missing slug is rejected for a registry entry`() {
        val err = McpCatalog.buildConnection(smithery, apiKey = "k", slug = "").exceptionOrNull()
        assertThat(err!!.message).contains("slug")
    }

    @Test
    fun `malformed slug is rejected (no injection of query or path)`() {
        val err = McpCatalog.buildConnection(smithery, apiKey = "k", slug = "evil?x=1&y=2").exceptionOrNull()
        assertThat(err).isNotNull()
    }

    @Test
    fun `every catalog url is https`() {
        McpCatalog.entries.forEach { assertThat(it.urlTemplate).startsWith("https://") }
    }
}
