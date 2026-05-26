package com.privateai.gallery.tools

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

fun newsTool(): Tool = Tool(
    name = "news_headlines",
    description = "Fetches top news headlines from a Reddit community (free, no key). " +
        "Args: topic (optional, e.g. 'worldnews', 'technology', 'science', 'india', default 'worldnews'), " +
        "limit (1–10, default 5).",
    example = """{"tool":"news_headlines","args":{"topic":"technology","limit":5}}""",
    execute = { args ->
        val topic = args["topic"]?.jsonPrimitive?.contentOrNull
            ?.replace(Regex("[^a-zA-Z0-9_]"), "")
            ?.take(50)
            ?.ifBlank { "worldnews" } ?: "worldnews"
        val limit = args["limit"]?.jsonPrimitive?.content?.toIntOrNull()?.coerceIn(1, 10) ?: 5
        withContext(Dispatchers.IO) { fetchRedditHeadlines(topic, limit) }
    },
)

fun hackerNewsTool(): Tool = Tool(
    name = "hacker_news",
    description = "Fetches top stories from Hacker News (tech community news, free, no key). " +
        "Args: limit (1–10, default 5).",
    example = """{"tool":"hacker_news","args":{"limit":5}}""",
    execute = { args ->
        val limit = args["limit"]?.jsonPrimitive?.content?.toIntOrNull()?.coerceIn(1, 10) ?: 5
        withContext(Dispatchers.IO) { fetchHackerNews(limit) }
    },
)

private val json = Json { ignoreUnknownKeys = true }

private fun fetchRedditHeadlines(subreddit: String, limit: Int): JsonObject {
    val url = URL("https://www.reddit.com/r/$subreddit/top.json?limit=$limit&t=day")
    val conn = (url.openConnection() as HttpURLConnection).apply {
        connectTimeout = 10_000; readTimeout = 15_000
        instanceFollowRedirects = true
        setRequestProperty("User-Agent", "Knit/0.1 (on-device LLM; contact via GitHub)")
        setRequestProperty("Accept", "application/json")
    }
    return try {
        val code = conn.responseCode
        if (code !in 200..299) return buildJsonObject { put("error", JsonPrimitive("HTTP $code")) }
        val body = conn.inputStream.bufferedReader().use { it.readText() }
        val parsed = json.decodeFromString(JsonObject.serializer(), body)
        val children = parsed["data"]?.jsonObject?.get("children")?.jsonArray ?: return buildJsonObject {
            put("error", JsonPrimitive("unexpected response format"))
        }
        val posts = children.mapNotNull { child ->
            val data = child.jsonObject["data"]?.jsonObject ?: return@mapNotNull null
            buildJsonObject {
                put("title", JsonPrimitive(data["title"]?.jsonPrimitive?.contentOrNull ?: ""))
                put("url", JsonPrimitive(data["url"]?.jsonPrimitive?.contentOrNull ?: ""))
                put("score", JsonPrimitive(data["score"]?.jsonPrimitive?.intOrNull ?: 0))
                val comments = data["num_comments"]?.jsonPrimitive?.intOrNull ?: 0
                put("comments", JsonPrimitive(comments))
            }
        }
        buildJsonObject {
            put("source", JsonPrimitive("r/$subreddit"))
            put("count", JsonPrimitive(posts.size))
            put("posts", buildJsonArray { posts.forEach { add(it) } })
        }
    } catch (e: Exception) {
        buildJsonObject { put("error", JsonPrimitive(e.message ?: "fetch failed")) }
    } finally {
        conn.disconnect()
    }
}

private fun fetchHackerNews(limit: Int): JsonObject {
    return try {
        val topUrl = URL("https://hacker-news.firebaseio.com/v1/topstories.json")
        val topConn = (topUrl.openConnection() as HttpURLConnection).apply {
            connectTimeout = 8_000; readTimeout = 8_000
        }
        val ids = topConn.inputStream.bufferedReader().use { it.readText() }
        topConn.disconnect()
        val idList = json.decodeFromString<List<Int>>(ids).take(limit)
        val stories = idList.mapNotNull { id ->
            val itemUrl = URL("https://hacker-news.firebaseio.com/v1/item/$id.json")
            val itemConn = (itemUrl.openConnection() as HttpURLConnection).apply {
                connectTimeout = 5_000; readTimeout = 5_000
            }
            try {
                val body = itemConn.inputStream.bufferedReader().use { it.readText() }
                val item = json.decodeFromString(JsonObject.serializer(), body)
                val title = item["title"]?.jsonPrimitive?.contentOrNull ?: return@mapNotNull null
                val url = item["url"]?.jsonPrimitive?.contentOrNull ?: "https://news.ycombinator.com/item?id=$id"
                val score = item["score"]?.jsonPrimitive?.intOrNull ?: 0
                buildJsonObject {
                    put("title", JsonPrimitive(title))
                    put("url", JsonPrimitive(url))
                    put("score", JsonPrimitive(score))
                }
            } catch (e: Exception) {
                null
            } finally {
                itemConn.disconnect()
            }
        }
        buildJsonObject {
            put("source", JsonPrimitive("Hacker News"))
            put("count", JsonPrimitive(stories.size))
            put("stories", buildJsonArray { stories.forEach { add(it) } })
        }
    } catch (e: Exception) {
        buildJsonObject { put("error", JsonPrimitive(e.message ?: "fetch failed")) }
    }
}
