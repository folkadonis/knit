package com.privateai.gallery.tools

import android.content.Context
import android.content.Intent
import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

fun placesSearchTool(context: Context): Tool = Tool(
    name = "places_search",
    description = "Searches for places (restaurants, businesses, addresses) using OpenStreetMap Nominatim (free, no key). " +
        "Args: query (required, e.g. 'coffee shops near Chennai'), limit (1–10, default 5).",
    example = """{"tool":"places_search","args":{"query":"best pizza near T. Nagar Chennai","limit":5}}""",
    execute = { args ->
        val query = args["query"]?.jsonPrimitive?.contentOrNull
            ?: throw IllegalArgumentException("missing 'query'")
        val limit = args["limit"]?.jsonPrimitive?.content?.toIntOrNull()?.coerceIn(1, 10) ?: 5
        withContext(Dispatchers.IO) { searchPlaces(query, limit) }
    },
)

fun mapsDirectionsTool(context: Context): Tool = Tool(
    name = "maps_directions",
    description = "Opens Google Maps with turn-by-turn directions from an origin to a destination. " +
        "Args: destination (required), origin (optional, defaults to current location), mode ('driving', 'walking', 'transit', 'bicycling', default 'driving').",
    example = """{"tool":"maps_directions","args":{"destination":"Chennai Airport","mode":"driving"}}""",
    execute = { args ->
        val destination = args["destination"]?.jsonPrimitive?.contentOrNull
            ?: throw IllegalArgumentException("missing 'destination'")
        val origin = args["origin"]?.jsonPrimitive?.contentOrNull
        val mode = when (args["mode"]?.jsonPrimitive?.contentOrNull) {
            "walking" -> "w"
            "transit" -> "r"
            "bicycling" -> "b"
            else -> "d"
        }
        val dstEncoded = Uri.encode(destination)
        val uriStr = if (origin != null) {
            "https://www.google.com/maps/dir/?api=1&origin=${Uri.encode(origin)}&destination=$dstEncoded&travelmode=${
                when (mode) { "w" -> "walking"; "r" -> "transit"; "b" -> "bicycling"; else -> "driving" }
            }"
        } else {
            "https://www.google.com/maps/dir/?api=1&destination=$dstEncoded&travelmode=${
                when (mode) { "w" -> "walking"; "r" -> "transit"; "b" -> "bicycling"; else -> "driving" }
            }"
        }
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(uriStr))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(intent)
        buildJsonObject {
            put("launched", JsonPrimitive(true))
            put("destination", JsonPrimitive(destination))
        }
    },
)

private val json = Json { ignoreUnknownKeys = true }

private fun searchPlaces(query: String, limit: Int): JsonObject {
    val encoded = URLEncoder.encode(query, "UTF-8")
    val url = URL("https://nominatim.openstreetmap.org/search?q=$encoded&format=json&limit=$limit&addressdetails=1")
    val conn = (url.openConnection() as HttpURLConnection).apply {
        connectTimeout = 10_000; readTimeout = 15_000
        setRequestProperty("User-Agent", "Knit/0.1 (on-device LLM; contact via GitHub)")
        setRequestProperty("Accept", "application/json")
    }
    return try {
        val code = conn.responseCode
        if (code !in 200..299) return buildJsonObject { put("error", JsonPrimitive("HTTP $code")) }
        val body = conn.inputStream.bufferedReader().use { it.readText() }
        val results = json.decodeFromString<List<JsonObject>>(body)
        val places = results.map { item ->
            buildJsonObject {
                put("name", JsonPrimitive(item["display_name"]?.jsonPrimitive?.contentOrNull ?: ""))
                put("type", JsonPrimitive(item["type"]?.jsonPrimitive?.contentOrNull ?: ""))
                val lat = item["lat"]?.jsonPrimitive?.contentOrNull ?: ""
                val lon = item["lon"]?.jsonPrimitive?.contentOrNull ?: ""
                if (lat.isNotEmpty() && lon.isNotEmpty()) {
                    put("maps_url", JsonPrimitive("https://maps.google.com/?q=$lat,$lon"))
                }
            }
        }
        buildJsonObject {
            put("query", JsonPrimitive(query))
            put("count", JsonPrimitive(places.size))
            put("places", buildJsonArray { places.forEach { add(it) } })
        }
    } catch (e: Exception) {
        buildJsonObject { put("error", JsonPrimitive(e.message ?: "search failed")) }
    } finally {
        conn.disconnect()
    }
}
