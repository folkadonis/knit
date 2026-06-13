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

fun arxivSearchTool(): Tool = Tool(
    name = "arxiv_search",
    description = "Searches arXiv for research papers (free, no key). " +
        "Args: query (search terms), limit (1–10, default 5), category (optional arXiv category e.g. 'cs.AI', 'physics').",
    example = """{"tool":"arxiv_search","args":{"query":"large language models reasoning","limit":5}}""",
    execute = { args ->
        val query = args["query"]?.jsonPrimitive?.contentOrNull
            ?: throw IllegalArgumentException("missing 'query'")
        val limit = args["limit"]?.jsonPrimitive?.content?.toIntOrNull()?.coerceIn(1, 10) ?: 5
        val category = args["category"]?.jsonPrimitive?.contentOrNull
        withContext(Dispatchers.IO) { searchArxiv(query, limit, category) }
    },
)

fun pubmedSearchTool(): Tool = Tool(
    name = "pubmed_search",
    description = "Searches PubMed for biomedical research papers (NCBI E-utilities, free, no key). " +
        "Args: query (search terms), limit (1–10, default 5).",
    example = """{"tool":"pubmed_search","args":{"query":"intermittent fasting diabetes","limit":5}}""",
    execute = { args ->
        val query = args["query"]?.jsonPrimitive?.contentOrNull
            ?: throw IllegalArgumentException("missing 'query'")
        val limit = args["limit"]?.jsonPrimitive?.content?.toIntOrNull()?.coerceIn(1, 10) ?: 5
        withContext(Dispatchers.IO) { searchPubmed(query, limit) }
    },
)

private val json = Json { ignoreUnknownKeys = true }

private fun searchArxiv(query: String, limit: Int, category: String?): JsonObject {
    val searchQuery = if (category != null) {
        "cat:$category AND all:${URLEncoder.encode(query, "UTF-8")}"
    } else {
        "all:${URLEncoder.encode(query, "UTF-8")}"
    }
    val url = URL("https://export.arxiv.org/api/query?search_query=$searchQuery&start=0&max_results=$limit&sortBy=relevance")
    val conn = (url.openConnection() as HttpURLConnection).apply {
        connectTimeout = 10_000; readTimeout = 20_000
        setRequestProperty("User-Agent", "Knit/0.1")
    }
    return try {
        val code = conn.responseCode
        if (code !in 200..299) return buildJsonObject { put("error", JsonPrimitive("HTTP $code")) }
        val body = conn.inputStream.bufferedReader().use { it.readText() }
        // Parse Atom XML manually — no XML library dependency needed
        val entries = body.split("<entry>").drop(1)
        val papers = entries.map { entry ->
            val title = xmlText(entry, "title")?.trim()?.replace(Regex("\\s+"), " ") ?: ""
            val summary = xmlText(entry, "summary")?.trim()?.take(300)?.let { if (it.length == 300) "$it…" else it } ?: ""
            val authors = Regex("<name>([^<]+)</name>").findAll(entry)
                .map { it.groupValues[1].trim() }.take(3).joinToString(", ")
            val id = xmlText(entry, "id")?.trim() ?: ""
            val published = xmlText(entry, "published")?.take(10) ?: ""
            buildJsonObject {
                put("title", JsonPrimitive(title))
                put("authors", JsonPrimitive(authors))
                put("published", JsonPrimitive(published))
                put("summary", JsonPrimitive(summary))
                put("url", JsonPrimitive(id))
            }
        }
        buildJsonObject {
            put("query", JsonPrimitive(query))
            put("count", JsonPrimitive(papers.size))
            put("papers", buildJsonArray { papers.forEach { add(it) } })
        }
    } catch (e: Exception) {
        buildJsonObject { put("error", JsonPrimitive(e.message ?: "search failed")) }
    } finally {
        conn.disconnect()
    }
}

private fun searchPubmed(query: String, limit: Int): JsonObject {
    return try {
        // Step 1: search for IDs
        val encoded = URLEncoder.encode(query, "UTF-8")
        val searchUrl = URL("https://eutils.ncbi.nlm.nih.gov/entrez/eutils/esearch.fcgi?db=pubmed&term=$encoded&retmax=$limit&retmode=json")
        val searchConn = (searchUrl.openConnection() as HttpURLConnection).apply {
            connectTimeout = 10_000; readTimeout = 15_000
            setRequestProperty("User-Agent", "Knit/0.1")
        }
        val searchBody = searchConn.inputStream.bufferedReader().use { it.readText() }
        searchConn.disconnect()
        val searchResult = json.decodeFromString(JsonObject.serializer(), searchBody)
        val ids = searchResult["esearchresult"]?.jsonObject?.get("idlist")?.jsonArray
            ?.mapNotNull { it.jsonPrimitive.contentOrNull } ?: emptyList()
        if (ids.isEmpty()) return buildJsonObject {
            put("query", JsonPrimitive(query))
            put("count", JsonPrimitive(0))
            put("papers", buildJsonArray {})
        }

        // Step 2: fetch summaries
        val idStr = ids.joinToString(",")
        val summaryUrl = URL("https://eutils.ncbi.nlm.nih.gov/entrez/eutils/esummary.fcgi?db=pubmed&id=$idStr&retmode=json")
        val summaryConn = (summaryUrl.openConnection() as HttpURLConnection).apply {
            connectTimeout = 10_000; readTimeout = 15_000
            setRequestProperty("User-Agent", "Knit/0.1")
        }
        val summaryBody = summaryConn.inputStream.bufferedReader().use { it.readText() }
        summaryConn.disconnect()
        val summaryResult = json.decodeFromString(JsonObject.serializer(), summaryBody)
        val resultSet = summaryResult["result"]?.jsonObject ?: return buildJsonObject { put("error", JsonPrimitive("no results")) }

        val papers = ids.mapNotNull { id ->
            val doc = resultSet[id]?.jsonObject ?: return@mapNotNull null
            val title = doc["title"]?.jsonPrimitive?.contentOrNull ?: ""
            val source = doc["source"]?.jsonPrimitive?.contentOrNull ?: ""
            val pubDate = doc["pubdate"]?.jsonPrimitive?.contentOrNull ?: ""
            val authors = doc["authors"]?.jsonArray
                ?.take(3)?.mapNotNull { it.jsonObject["name"]?.jsonPrimitive?.contentOrNull }
                ?.joinToString(", ") ?: ""
            buildJsonObject {
                put("pmid", JsonPrimitive(id))
                put("title", JsonPrimitive(title))
                put("journal", JsonPrimitive(source))
                put("published", JsonPrimitive(pubDate))
                if (authors.isNotEmpty()) put("authors", JsonPrimitive(authors))
                put("url", JsonPrimitive("https://pubmed.ncbi.nlm.nih.gov/$id/"))
            }
        }
        buildJsonObject {
            put("query", JsonPrimitive(query))
            put("count", JsonPrimitive(papers.size))
            put("papers", buildJsonArray { papers.forEach { add(it) } })
        }
    } catch (e: Exception) {
        buildJsonObject { put("error", JsonPrimitive(e.message ?: "search failed")) }
    }
}

private fun xmlText(xml: String, tag: String): String? {
    val match = Regex("<$tag[^>]*>([\\s\\S]*?)</$tag>").find(xml) ?: return null
    return match.groupValues[1]
}
