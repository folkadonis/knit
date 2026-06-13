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

fun currencyConvertTool(): Tool = Tool(
    name = "currency_convert",
    description = "Converts an amount between currencies using live rates (Frankfurter API, free). " +
        "Args: amount (number), from (ISO 4217 code, e.g. USD), to (ISO 4217 code, e.g. EUR). " +
        "Common codes: USD, EUR, GBP, INR, JPY, CAD, AUD, CHF, CNY, SGD.",
    example = """{"tool":"currency_convert","args":{"amount":100,"from":"USD","to":"INR"}}""",
    execute = { args ->
        val amount = args["amount"]?.jsonPrimitive?.content?.toDoubleOrNull()
            ?: throw IllegalArgumentException("missing or non-numeric 'amount'")
        val from = args["from"]?.jsonPrimitive?.contentOrNull?.uppercase()
            ?: throw IllegalArgumentException("missing 'from'")
        val to = args["to"]?.jsonPrimitive?.contentOrNull?.uppercase()
            ?: throw IllegalArgumentException("missing 'to'")
        withContext(Dispatchers.IO) { convertCurrency(amount, from, to) }
    },
)

private val json = Json { ignoreUnknownKeys = true }

private fun convertCurrency(amount: Double, from: String, to: String): JsonObject {
    val url = URL("https://api.frankfurter.app/latest?base=$from&symbols=$to")
    val conn = (url.openConnection() as HttpURLConnection).apply {
        connectTimeout = 10_000
        readTimeout = 15_000
        setRequestProperty("User-Agent", "Knit/0.1")
        setRequestProperty("Accept", "application/json")
    }
    return try {
        val code = conn.responseCode
        if (code !in 200..299) {
            return buildJsonObject { put("error", JsonPrimitive("HTTP $code — check currency codes")) }
        }
        val body = conn.inputStream.bufferedReader().use { it.readText() }
        val parsed = json.decodeFromString(JsonObject.serializer(), body)
        val rates = parsed["rates"]?.jsonObject
            ?: return buildJsonObject { put("error", JsonPrimitive("no rates returned")) }
        val rate = rates[to]?.jsonPrimitive?.content?.toDoubleOrNull()
            ?: return buildJsonObject { put("error", JsonPrimitive("currency '$to' not found")) }
        val result = amount * rate
        buildJsonObject {
            put("amount", JsonPrimitive(amount))
            put("from", JsonPrimitive(from))
            put("to", JsonPrimitive(to))
            put("rate", JsonPrimitive(rate))
            put("result", JsonPrimitive(result))
            put("formatted", JsonPrimitive("%.2f %s".format(result, to)))
        }
    } catch (e: Exception) {
        buildJsonObject { put("error", JsonPrimitive(e.message ?: "conversion failed")) }
    } finally {
        conn.disconnect()
    }
}
