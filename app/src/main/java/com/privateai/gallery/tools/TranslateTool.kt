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

fun translateTool(): Tool = Tool(
    name = "translate",
    description = "Translates text between languages using MyMemory (free, no key, ~5000 chars/day). " +
        "Args: text (required), to (target language code, e.g. 'ta', 'fr', 'es', 'de', 'ja', 'zh', 'ar'), " +
        "from (optional source language code, default 'en').",
    example = """{"tool":"translate","args":{"text":"Hello, how are you?","to":"ta"}}""",
    execute = { args ->
        val text = args["text"]?.jsonPrimitive?.contentOrNull
            ?: throw IllegalArgumentException("missing 'text'")
        val to = args["to"]?.jsonPrimitive?.contentOrNull
            ?: throw IllegalArgumentException("missing 'to' language code")
        val from = args["from"]?.jsonPrimitive?.contentOrNull ?: "en"
        withContext(Dispatchers.IO) { fetchTranslation(text, from, to) }
    },
)

private val json = Json { ignoreUnknownKeys = true }

private fun fetchTranslation(text: String, from: String, to: String): JsonObject {
    val encoded = URLEncoder.encode(text.take(500), "UTF-8")
    val url = URL("https://api.mymemory.translated.net/get?q=$encoded&langpair=$from|$to")
    val conn = (url.openConnection() as HttpURLConnection).apply {
        connectTimeout = 10_000; readTimeout = 15_000
        setRequestProperty("User-Agent", "Knit/0.1")
    }
    return try {
        val code = conn.responseCode
        if (code !in 200..299) return buildJsonObject { put("error", JsonPrimitive("HTTP $code")) }
        val body = conn.inputStream.bufferedReader().use { it.readText() }
        val parsed = json.decodeFromString(JsonObject.serializer(), body)
        val responseData = parsed["responseData"]?.jsonObject
        val translated = responseData?.get("translatedText")?.jsonPrimitive?.contentOrNull
        if (translated.isNullOrBlank()) {
            return buildJsonObject { put("error", JsonPrimitive("translation returned empty result")) }
        }
        buildJsonObject {
            put("original", JsonPrimitive(text.take(500)))
            put("translated", JsonPrimitive(translated))
            put("from", JsonPrimitive(from))
            put("to", JsonPrimitive(to))
        }
    } catch (e: Exception) {
        buildJsonObject { put("error", JsonPrimitive(e.message ?: "translation failed")) }
    } finally {
        conn.disconnect()
    }
}
