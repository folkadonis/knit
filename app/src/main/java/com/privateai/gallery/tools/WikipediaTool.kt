package com.privateai.gallery.tools

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

fun wikipediaTool(): Tool = Tool(
    name = "wikipedia",
    description = "Fetches the Wikipedia summary for a topic. Returns the intro paragraph and page URL.",
    example = """{"tool":"wikipedia","args":{"topic":"Large language model"}}""",
    execute = { args ->
        val topic = args["topic"]?.jsonPrimitive?.contentOrNull
            ?: throw IllegalArgumentException("missing 'topic'")
        withContext(Dispatchers.IO) { fetchSummary(topic) }
    },
)

private val json = Json { ignoreUnknownKeys = true }

private fun fetchSummary(topic: String): JsonObject {
    val encoded = URLEncoder.encode(topic.replace(" ", "_"), "UTF-8")
    val url = URL("https://en.wikipedia.org/api/rest_v1/page/summary/$encoded")
    val conn = (url.openConnection() as HttpURLConnection).apply {
        connectTimeout = 10_000
        readTimeout = 15_000
        setRequestProperty("User-Agent", "Knit/0.1 (on-device LLM)")
        setRequestProperty("Accept", "application/json")
    }
    return try {
        val code = conn.responseCode
        if (code == 404) {
            return buildJsonObject { put("error", JsonPrimitive("No Wikipedia article found for \"$topic\"")) }
        }
        if (code !in 200..299) {
            return buildJsonObject { put("error", JsonPrimitive("HTTP $code")) }
        }
        val body = conn.inputStream.bufferedReader().use { it.readText() }
        val parsed = json.decodeFromString(JsonObject.serializer(), body)
        buildJsonObject {
            put("title", JsonPrimitive(parsed["title"]?.jsonPrimitive?.contentOrNull ?: topic))
            put("extract", JsonPrimitive(parsed["extract"]?.jsonPrimitive?.contentOrNull ?: ""))
            val pageUrl = parsed["content_urls"]?.jsonObject
                ?.get("desktop")?.jsonObject
                ?.get("page")?.jsonPrimitive?.contentOrNull ?: ""
            put("url", JsonPrimitive(pageUrl))
        }
    } catch (e: Exception) {
        buildJsonObject { put("error", JsonPrimitive(e.message ?: "request failed")) }
    } finally {
        conn.disconnect()
    }
}
