package com.privateai.gallery.mcp

import java.net.URLEncoder

/**
 * Curated directory of hosted MCP gateways/servers, so the user can connect a
 * provider by picking it and pasting one key — instead of hand-typing URLs.
 *
 * Knit can't bundle or run these servers (Android can't host node/python MCP
 * servers, and services like WhatsApp/Kite/Instagram don't ship plug-and-play
 * endpoints). What it CAN do is point a hosted gateway at them: the gateway
 * runs the servers and exposes their tools over one HTTPS MCP endpoint, which
 * our existing [HttpMcpTransport] connects to.
 *
 * Catalog URLs are trusted constants; the user supplies only an API key (and a
 * slug for per-server registries), which are validated/encoded in
 * [buildConnection]. Everything is then stored via the normal
 * [McpConfig.addServer] path (encrypted, https-checked).
 */
object McpCatalog {

    /** How a provider authenticates a connection. */
    enum class Auth { BEARER, QUERY_KEY, NONE }

    data class Entry(
        val id: String,
        val name: String,
        /** Short tag e.g. "Gateway" / "Registry" — grouped in the UI. */
        val category: String,
        val description: String,
        /** May contain {slug} and {apiKey} placeholders. */
        val urlTemplate: String,
        val auth: Auth,
        /** True when the provider addresses a specific server by slug. */
        val needsSlug: Boolean,
        val keyLabel: String,
        val helpText: String,
        val helpUrl: String,
    )

    /** A ready-to-store connection (matches McpConfig.addServer params). */
    data class Connection(val name: String, val url: String, val token: String)

    val entries: List<Entry> = listOf(
        Entry(
            id = "composio",
            name = "Composio",
            category = "Gateway",
            description = "One key, many apps — Gmail, Slack, Instagram, Notion, GitHub, " +
                "Linear, and 250+ more. Connect each app once in the Composio dashboard; " +
                "their tools then appear here automatically.",
            urlTemplate = "https://connect.composio.dev/mcp",
            auth = Auth.BEARER,
            needsSlug = false,
            keyLabel = "Composio API key",
            helpText = "1. Sign up at composio.dev and create an API key.\n" +
                "2. In the Composio dashboard, connect the apps you want (Instagram, " +
                "Slack, Gmail…) — that's where each app's login/OAuth happens.\n" +
                "3. Paste your API key here.\n" +
                "Note: if the dashboard gives you a personalised server URL, use “Add " +
                "manually” below with that URL instead.",
            helpUrl = "https://app.composio.dev",
        ),
        Entry(
            id = "composio-gdrive",
            name = "Google Drive",
            category = "Gateway",
            description = "Search, read, and create Google Drive files from agents — served through the " +
                "Composio gateway (Drive has no public token-based MCP endpoint of its own).",
            urlTemplate = "https://connect.composio.dev/mcp",
            auth = Auth.BEARER,
            needsSlug = false,
            keyLabel = "Composio API key",
            helpText = "1. Sign up at composio.dev and create an API key.\n" +
                "2. In the Composio dashboard, connect the Google Drive app — the Google sign-in/OAuth " +
                "happens there, not in Knit.\n" +
                "3. Paste your API key here; Drive tools appear to agents on the next message.\n" +
                "Same key works for the general Composio entry above — add either, not both.",
            helpUrl = "https://app.composio.dev",
        ),
        Entry(
            id = "smithery",
            name = "Smithery server",
            category = "Registry",
            description = "Connect one hosted MCP server from the Smithery registry by its " +
                "slug (e.g. exa, github, a WhatsApp/Kite bridge someone published).",
            urlTemplate = "https://server.smithery.ai/{slug}/mcp?api_key={apiKey}",
            auth = Auth.QUERY_KEY,
            needsSlug = true,
            keyLabel = "Smithery API key",
            helpText = "1. Browse smithery.ai, open a server, copy its slug (the part after " +
                "smithery.ai/server/).\n" +
                "2. Get your API key from Smithery account settings.\n" +
                "3. Enter both here.",
            helpUrl = "https://smithery.ai",
        ),
    )

    fun entryById(id: String): Entry? = entries.firstOrNull { it.id == id }

    private val SLUG_RE = Regex("""^[a-z0-9][a-z0-9._/\-]{0,80}$""")

    /**
     * Builds the connection to store from a catalog [entry] plus the user's
     * [apiKey] and optional [slug]. Returns a failure with a user-facing
     * message on bad input (missing key, malformed slug). The api key for a
     * QUERY_KEY provider is URL-encoded into the query string; for a BEARER
     * provider it becomes the stored token.
     */
    fun buildConnection(entry: Entry, apiKey: String, slug: String = ""): Result<Connection> {
        val key = apiKey.trim()
        if (entry.auth != Auth.NONE && key.isEmpty()) {
            return Result.failure(IllegalArgumentException("${entry.keyLabel} is required"))
        }
        val cleanSlug = slug.trim().trim('/').lowercase()
        if (entry.needsSlug) {
            if (cleanSlug.isEmpty()) return Result.failure(IllegalArgumentException("Server slug is required"))
            if (!SLUG_RE.matches(cleanSlug)) {
                return Result.failure(
                    IllegalArgumentException("Slug may contain only lowercase letters, digits, '.', '-', '/'"),
                )
            }
        }
        val url = entry.urlTemplate
            .replace("{slug}", cleanSlug)
            .replace("{apiKey}", URLEncoder.encode(key, "UTF-8"))
        val token = if (entry.auth == Auth.BEARER) key else ""
        val name = if (entry.needsSlug) "${entry.name}: $cleanSlug" else entry.name
        return Result.success(Connection(name, url, token))
    }
}
