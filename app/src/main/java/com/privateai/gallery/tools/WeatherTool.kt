package com.privateai.gallery.tools

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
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

fun weatherTool(): Tool = Tool(
    name = "weather",
    description = "Returns a weather forecast for a city using Open-Meteo (free, no key). " +
        "Args: city (required), days (1–7, default 3), units ('celsius' or 'fahrenheit', default celsius).",
    example = """{"tool":"weather","args":{"city":"Chennai","days":3}}""",
    execute = { args ->
        val city = args["city"]?.jsonPrimitive?.contentOrNull
            ?: throw IllegalArgumentException("missing 'city'")
        val days = args["days"]?.jsonPrimitive?.content?.toIntOrNull()?.coerceIn(1, 7) ?: 3
        val units = args["units"]?.jsonPrimitive?.contentOrNull?.lowercase() ?: "celsius"
        withContext(Dispatchers.IO) { fetchWeather(city, days, units) }
    },
)

private val json = Json { ignoreUnknownKeys = true }

private fun fetchWeather(city: String, days: Int, units: String): JsonObject {
    val geo = geocode(city) ?: return buildJsonObject {
        put("error", JsonPrimitive("City \"$city\" not found"))
    }
    val (lat, lon, resolvedCity) = geo
    val tempUnit = if (units == "fahrenheit") "fahrenheit" else "celsius"
    val url = URL(
        "https://api.open-meteo.com/v1/forecast" +
            "?latitude=$lat&longitude=$lon" +
            "&daily=temperature_2m_max,temperature_2m_min,weathercode" +
            "&timezone=auto&forecast_days=$days&temperature_unit=$tempUnit",
    )
    val conn = (url.openConnection() as HttpURLConnection).apply {
        connectTimeout = 10_000; readTimeout = 15_000
        setRequestProperty("User-Agent", "Knit/0.1")
    }
    return try {
        val code = conn.responseCode
        if (code !in 200..299) return buildJsonObject { put("error", JsonPrimitive("HTTP $code")) }
        val body = conn.inputStream.bufferedReader().use { it.readText() }
        val parsed = json.decodeFromString(JsonObject.serializer(), body)
        val daily = parsed["daily"]?.jsonObject
            ?: return buildJsonObject { put("error", JsonPrimitive("no daily data")) }
        val dates = daily["time"]?.jsonArray?.map { it.jsonPrimitive.contentOrNull ?: "" } ?: emptyList()
        val maxTemps = daily["temperature_2m_max"]?.jsonArray ?: JsonArray(emptyList())
        val minTemps = daily["temperature_2m_min"]?.jsonArray ?: JsonArray(emptyList())
        val codes = daily["weathercode"]?.jsonArray ?: JsonArray(emptyList())
        val unitKey = if (tempUnit == "celsius") "c" else "f"
        val daysList = dates.indices.map { i ->
            buildJsonObject {
                put("date", JsonPrimitive(dates[i]))
                put("max_$unitKey", JsonPrimitive(maxTemps.getOrNull(i)?.jsonPrimitive?.content?.toDoubleOrNull() ?: 0.0))
                put("min_$unitKey", JsonPrimitive(minTemps.getOrNull(i)?.jsonPrimitive?.content?.toDoubleOrNull() ?: 0.0))
                val wCode = codes.getOrNull(i)?.jsonPrimitive?.content?.toIntOrNull() ?: 0
                put("condition", JsonPrimitive(weatherCodeToString(wCode)))
            }
        }
        buildJsonObject {
            put("city", JsonPrimitive(resolvedCity))
            put("units", JsonPrimitive(tempUnit))
            put("days", buildJsonArray { daysList.forEach { add(it) } })
        }
    } catch (e: Exception) {
        buildJsonObject { put("error", JsonPrimitive(e.message ?: "forecast failed")) }
    } finally {
        conn.disconnect()
    }
}

private fun geocode(city: String): Triple<Double, Double, String>? {
    val encoded = URLEncoder.encode(city, "UTF-8")
    val url = URL("https://geocoding-api.open-meteo.com/v1/search?name=$encoded&count=1&format=json")
    val conn = (url.openConnection() as HttpURLConnection).apply {
        connectTimeout = 8_000; readTimeout = 8_000
        setRequestProperty("User-Agent", "Knit/0.1")
    }
    return try {
        if (conn.responseCode !in 200..299) return null
        val body = conn.inputStream.bufferedReader().use { it.readText() }
        val parsed = json.decodeFromString(JsonObject.serializer(), body)
        val first = parsed["results"]?.jsonArray?.firstOrNull()?.jsonObject ?: return null
        val lat = first["latitude"]?.jsonPrimitive?.content?.toDoubleOrNull() ?: return null
        val lon = first["longitude"]?.jsonPrimitive?.content?.toDoubleOrNull() ?: return null
        val name = first["name"]?.jsonPrimitive?.contentOrNull ?: city
        val country = first["country"]?.jsonPrimitive?.contentOrNull
        Triple(lat, lon, if (country != null) "$name, $country" else name)
    } catch (e: Exception) {
        null
    } finally {
        conn.disconnect()
    }
}

private fun weatherCodeToString(code: Int): String = when (code) {
    0 -> "Clear sky"
    1 -> "Mainly clear"
    2 -> "Partly cloudy"
    3 -> "Overcast"
    45, 48 -> "Foggy"
    51, 53, 55 -> "Drizzle"
    61, 63, 65 -> "Rain"
    71, 73, 75 -> "Snow"
    77 -> "Snow grains"
    80, 81, 82 -> "Rain showers"
    85, 86 -> "Snow showers"
    95 -> "Thunderstorm"
    96, 99 -> "Thunderstorm with hail"
    else -> "Unknown (code $code)"
}
