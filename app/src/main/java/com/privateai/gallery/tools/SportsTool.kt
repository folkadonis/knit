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

fun sportsTool(): Tool = Tool(
    name = "sports_scores",
    description = "Gets live/recent sports scores and standings via ESPN (free, no key). " +
        "Args: sport (required: 'nfl', 'nba', 'mlb', 'nhl', 'nba', 'ipl', 'soccer'), " +
        "league (optional, for soccer: 'eng.1'=Premier League, 'esp.1'=La Liga, 'ger.1'=Bundesliga, 'usa.1'=MLS, 'ind.1'=Indian Super League).",
    example = """{"tool":"sports_scores","args":{"sport":"nba"}}""",
    execute = { args ->
        val sport = args["sport"]?.jsonPrimitive?.contentOrNull?.lowercase()
            ?: throw IllegalArgumentException("missing 'sport'")
        val league = args["league"]?.jsonPrimitive?.contentOrNull?.lowercase()
        withContext(Dispatchers.IO) { fetchScores(sport, league) }
    },
)

private val json = Json { ignoreUnknownKeys = true }

private data class SportConfig(val sport: String, val league: String)

private fun resolveConfig(sport: String, league: String?): SportConfig? = when (sport) {
    "nfl" -> SportConfig("football", "nfl")
    "nba" -> SportConfig("basketball", "nba")
    "mlb" -> SportConfig("baseball", "mlb")
    "nhl" -> SportConfig("hockey", "nhl")
    "ncaa", "college" -> SportConfig("football", "college-football")
    "soccer", "football" -> SportConfig("soccer", league ?: "eng.1")
    "ipl", "cricket" -> null  // ESPN doesn't carry IPL well; handled below
    else -> null
}

private fun fetchScores(sport: String, league: String?): JsonObject {
    val config = resolveConfig(sport, league) ?: return buildJsonObject {
        put("error", JsonPrimitive("Unsupported sport '$sport'. Try: nfl, nba, mlb, nhl, soccer (with league: eng.1, esp.1, ger.1, usa.1)"))
    }
    val url = URL("https://site.api.espn.com/apis/site/v2/sports/${config.sport}/${config.league}/scoreboard")
    val conn = (url.openConnection() as HttpURLConnection).apply {
        connectTimeout = 10_000; readTimeout = 15_000
        setRequestProperty("User-Agent", "Mozilla/5.0")
        setRequestProperty("Accept", "application/json")
    }
    return try {
        val code = conn.responseCode
        if (code !in 200..299) return buildJsonObject { put("error", JsonPrimitive("HTTP $code")) }
        val body = conn.inputStream.bufferedReader().use { it.readText() }
        val parsed = json.decodeFromString(JsonObject.serializer(), body)
        val events = parsed["events"]?.jsonArray ?: return buildJsonObject {
            put("sport", JsonPrimitive(sport))
            put("message", JsonPrimitive("No games scheduled currently"))
        }
        val games = events.take(10).mapNotNull { event ->
            val evt = event.jsonObject
            val name = evt["name"]?.jsonPrimitive?.contentOrNull ?: return@mapNotNull null
            val status = evt["status"]?.jsonObject?.get("type")?.jsonObject?.get("description")?.jsonPrimitive?.contentOrNull ?: ""
            val competitors = evt["competitions"]?.jsonArray?.firstOrNull()?.jsonObject
                ?.get("competitors")?.jsonArray ?: return@mapNotNull null
            val scores = competitors.mapNotNull { c ->
                val team = c.jsonObject["team"]?.jsonObject?.get("shortDisplayName")?.jsonPrimitive?.contentOrNull ?: ""
                val score = c.jsonObject["score"]?.jsonPrimitive?.contentOrNull ?: "-"
                val winner = c.jsonObject["winner"]?.jsonPrimitive?.content?.toBooleanStrictOrNull() ?: false
                if (team.isBlank()) null else "$team $score${if (winner) " ✓" else ""}"
            }.joinToString(" vs ")
            buildJsonObject {
                put("game", JsonPrimitive(name))
                put("score", JsonPrimitive(scores))
                put("status", JsonPrimitive(status))
            }
        }
        buildJsonObject {
            put("sport", JsonPrimitive(sport))
            put("league", JsonPrimitive(config.league))
            put("game_count", JsonPrimitive(games.size))
            put("games", buildJsonArray { games.forEach { add(it) } })
        }
    } catch (e: Exception) {
        buildJsonObject { put("error", JsonPrimitive(e.message ?: "fetch failed")) }
    } finally {
        conn.disconnect()
    }
}
