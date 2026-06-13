package com.privateai.gallery.tools

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import java.net.HttpURLConnection
import java.net.URL

private const val MAX_CONTENT_CHARS = 4_000

fun webFetchTool(): Tool = Tool(
    name = "web_fetch",
    description = "GETs a URL and returns its text content (HTML stripped). Max $MAX_CONTENT_CHARS chars.",
    example = """{"tool":"web_fetch","args":{"url":"https://example.com/article"}}""",
    execute = { args ->
        val url = args["url"]?.jsonPrimitive()
            ?: throw IllegalArgumentException("missing 'url'")
        withContext(Dispatchers.IO) { fetchAndStrip(url) }
    },
)

private fun fetchAndStrip(rawUrl: String): kotlinx.serialization.json.JsonObject {
    val conn = (URL(rawUrl).openConnection() as HttpURLConnection).apply {
        connectTimeout = 10_000
        readTimeout = 15_000
        instanceFollowRedirects = true
        setRequestProperty("User-Agent", "Knit/0.1 (on-device LLM)")
        setRequestProperty("Accept", "text/html,text/plain,*/*")
    }
    return try {
        val code = conn.responseCode
        if (code !in 200..299) {
            return buildJsonObject { put("error", JsonPrimitive("HTTP $code")) }
        }
        val raw = conn.inputStream.bufferedReader().use { it.readText() }
        val stripped = raw
            .replace(Regex("<style[^>]*>[\\s\\S]*?</style>", RegexOption.IGNORE_CASE), " ")
            .replace(Regex("<script[^>]*>[\\s\\S]*?</script>", RegexOption.IGNORE_CASE), " ")
            .replace(Regex("<[^>]+>"), " ")
            .replace(Regex("\\s{2,}"), " ")
            .trim()
        val truncated = stripped.length > MAX_CONTENT_CHARS
        buildJsonObject {
            put("url", JsonPrimitive(rawUrl))
            put("content", JsonPrimitive(stripped.take(MAX_CONTENT_CHARS)))
            if (truncated) put("truncated", JsonPrimitive(true))
        }
    } catch (e: Exception) {
        buildJsonObject { put("error", JsonPrimitive(e.message ?: "fetch failed")) }
    } finally {
        conn.disconnect()
    }
}

private fun kotlinx.serialization.json.JsonElement.jsonPrimitive() =
    (this as? kotlinx.serialization.json.JsonPrimitive)?.content
