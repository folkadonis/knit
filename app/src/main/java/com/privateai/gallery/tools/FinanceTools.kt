package com.privateai.gallery.tools

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

fun stockPriceTool(): Tool = Tool(
    name = "stock_price",
    description = "Gets the current stock price and basic info for a ticker symbol (Yahoo Finance, free). " +
        "Args: symbol (ticker, e.g. AAPL, TSLA, RELIANCE.NS for Indian stocks).",
    example = """{"tool":"stock_price","args":{"symbol":"AAPL"}}""",
    execute = { args ->
        val symbol = args["symbol"]?.jsonPrimitive?.contentOrNull?.uppercase()
            ?: throw IllegalArgumentException("missing 'symbol'")
        withContext(Dispatchers.IO) { fetchStockPrice(symbol) }
    },
)

fun cryptoPriceTool(): Tool = Tool(
    name = "crypto_price",
    description = "Gets the current price of a cryptocurrency in USD (CoinGecko, free, no key). " +
        "Args: coin (coin id, e.g. 'bitcoin', 'ethereum', 'solana', 'dogecoin'), " +
        "vs (optional currency, default 'usd').",
    example = """{"tool":"crypto_price","args":{"coin":"bitcoin"}}""",
    execute = { args ->
        val coin = args["coin"]?.jsonPrimitive?.contentOrNull?.lowercase()
            ?: throw IllegalArgumentException("missing 'coin'")
        val vs = args["vs"]?.jsonPrimitive?.contentOrNull?.lowercase() ?: "usd"
        withContext(Dispatchers.IO) { fetchCryptoPrice(coin, vs) }
    },
)

private val json = Json { ignoreUnknownKeys = true }

private fun fetchStockPrice(symbol: String): JsonObject {
    val encoded = URLEncoder.encode(symbol, "UTF-8")
    val url = URL("https://query1.finance.yahoo.com/v8/finance/chart/$encoded?interval=1d&range=1d")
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
        val result = parsed["chart"]?.jsonObject?.get("result")?.jsonArray?.firstOrNull()?.jsonObject
            ?: return buildJsonObject { put("error", JsonPrimitive("symbol not found: $symbol")) }
        val meta = result["meta"]?.jsonObject
            ?: return buildJsonObject { put("error", JsonPrimitive("no meta data")) }
        buildJsonObject {
            put("symbol", JsonPrimitive(meta["symbol"]?.jsonPrimitive?.contentOrNull ?: symbol))
            put("name", JsonPrimitive(meta["longName"]?.jsonPrimitive?.contentOrNull ?: symbol))
            put("price", JsonPrimitive(meta["regularMarketPrice"]?.jsonPrimitive?.doubleOrNull ?: 0.0))
            put("currency", JsonPrimitive(meta["currency"]?.jsonPrimitive?.contentOrNull ?: "USD"))
            put("exchange", JsonPrimitive(meta["exchangeName"]?.jsonPrimitive?.contentOrNull ?: ""))
            val prevClose = meta["chartPreviousClose"]?.jsonPrimitive?.doubleOrNull
            val price = meta["regularMarketPrice"]?.jsonPrimitive?.doubleOrNull
            if (prevClose != null && price != null && prevClose > 0) {
                val change = price - prevClose
                val changePct = (change / prevClose) * 100
                put("change", JsonPrimitive("%.2f".format(change)))
                put("change_pct", JsonPrimitive("%.2f%%".format(changePct)))
            }
        }
    } catch (e: Exception) {
        buildJsonObject { put("error", JsonPrimitive(e.message ?: "fetch failed")) }
    } finally {
        conn.disconnect()
    }
}

private fun fetchCryptoPrice(coin: String, vs: String): JsonObject {
    val url = URL("https://api.coingecko.com/api/v3/simple/price?ids=$coin&vs_currencies=$vs&include_24hr_change=true")
    val conn = (url.openConnection() as HttpURLConnection).apply {
        connectTimeout = 10_000; readTimeout = 15_000
        setRequestProperty("User-Agent", "Knit/0.1")
        setRequestProperty("Accept", "application/json")
    }
    return try {
        val code = conn.responseCode
        if (code !in 200..299) return buildJsonObject { put("error", JsonPrimitive("HTTP $code")) }
        val body = conn.inputStream.bufferedReader().use { it.readText() }
        val parsed = json.decodeFromString(JsonObject.serializer(), body)
        val coinData = parsed[coin]?.jsonObject
            ?: return buildJsonObject { put("error", JsonPrimitive("coin '$coin' not found — check the coin id (e.g. 'bitcoin' not 'BTC')")) }
        val price = coinData[vs]?.jsonPrimitive?.doubleOrNull
            ?: return buildJsonObject { put("error", JsonPrimitive("currency '$vs' not found")) }
        buildJsonObject {
            put("coin", JsonPrimitive(coin))
            put("vs", JsonPrimitive(vs))
            put("price", JsonPrimitive(price))
            val change24h = coinData["${vs}_24h_change"]?.jsonPrimitive?.doubleOrNull
            if (change24h != null) put("change_24h_pct", JsonPrimitive("%.2f%%".format(change24h)))
        }
    } catch (e: Exception) {
        buildJsonObject { put("error", JsonPrimitive(e.message ?: "fetch failed")) }
    } finally {
        conn.disconnect()
    }
}
