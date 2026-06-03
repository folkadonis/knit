package com.privateai.gallery.tools

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.provider.Telephony
import androidx.core.content.ContextCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.roundToLong

/**
 * Reads the device SMS inbox and turns bank / UPI / card transaction alerts into
 * a clean financial summary — all on-device. The heavy lifting (amount parsing,
 * debit/credit direction, category bucketing, totals) is done here in Kotlin
 * because small on-device models can't reliably parse dozens of messages and sum
 * rupee amounts. The model receives pre-computed aggregates it can reason about.
 */
fun smsReadTransactionsTool(context: Context): Tool = Tool(
    name = "sms.read_transactions",
    description = "Reads the user's bank/UPI/credit-card transaction SMS on-device and returns a " +
        "pre-computed money summary. Args (all optional): days (lookback window, default 90, max 365), " +
        "max (messages to scan, default 120, max 400). " +
        "Returns: {window_days, transaction_count, currency, total_spent, total_received, net, " +
        "by_category:{...}, top_merchants:[...], recent:[...]}. Amounts are already summed — " +
        "do NOT re-add them; just interpret and advise.",
    example = """{"tool":"sms.read_transactions","args":{"days":90}}""",
    execute = { args ->
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.READ_SMS)
            != PackageManager.PERMISSION_GRANTED
        ) {
            return@Tool buildJsonObject {
                put("error", JsonPrimitive(
                    "SMS access not granted yet. Tap Allow on the SMS permission prompt, " +
                    "or enable it in Android Settings → Apps → Knit → Permissions → SMS, then ask again."
                ))
            }
        }
        val days = args["days"]?.jsonPrimitive?.contentOrNull?.toIntOrNull()?.coerceIn(1, 365) ?: 90
        val max = args["max"]?.jsonPrimitive?.contentOrNull?.toIntOrNull()?.coerceIn(20, 400) ?: 120
        withContext(Dispatchers.IO) { summarize(context, days, max) }
    },
)

// ---- parsing internals ----

private data class Txn(
    val timeMs: Long,
    val sender: String,
    val amount: Double,       // always positive
    val isDebit: Boolean,     // true = money out, false = money in
    val category: String,
    val merchant: String,
)

/** Words that, with an amount, mark an SMS as a real transaction. */
private val DEBIT_WORDS = listOf("debited", "spent", "withdrawn", "paid", "purchase", "debit", "sent", "deducted")
private val CREDIT_WORDS = listOf("credited", "received", "deposited", "refund", "credit", "added")
private val TXN_HINTS = listOf("a/c", "acct", "account", "upi", "txn", "transaction", "card", "bank",
    "imps", "neft", "rtgs", "balance", "avl bal", "available", "ref no", "rrn", "vpa")

/** Crude category keywords → bucket. First match wins. */
private val CATEGORY_RULES: List<Pair<String, List<String>>> = listOf(
    "Food & Dining" to listOf("swiggy", "zomato", "restaurant", "cafe", "dominos", "mcdonald", "kfc", "eat", "food", "hotel", "bakery", "dunzo"),
    "Groceries" to listOf("bigbasket", "blinkit", "zepto", "grofers", "dmart", "grocery", "supermarket", "more retail", "reliance fresh"),
    "Shopping" to listOf("amazon", "flipkart", "myntra", "ajio", "meesho", "nykaa", "store", "mall", "shop", "lifestyle", "shoppers"),
    "Transport" to listOf("uber", "ola", "rapido", "irctc", "metro", "redbus", "fuel", "petrol", "diesel", "hpcl", "iocl", "bpcl", "fastag", "toll"),
    "Bills & Utilities" to listOf("electricity", "bescom", "recharge", "airtel", "jio", "vodafone", "vi ", "broadband", "gas", "water", "bill", "dth", "tata power"),
    "Entertainment" to listOf("netflix", "spotify", "hotstar", "prime", "bookmyshow", "pvr", "inox", "youtube", "subscription"),
    "Health" to listOf("pharmacy", "apollo", "medplus", "hospital", "clinic", "1mg", "pharmeasy", "diagnostic", "medical"),
    "Investments" to listOf("zerodha", "groww", "upstox", "mutual fund", "sip", "nps", "ppf", "stock", "demat", "kuvera", "indmoney"),
    "EMI & Loans" to listOf("emi", "loan", "credit card payment", "cred ", "bajaj fin", "interest", "instalment", "installment"),
    "Cash / ATM" to listOf("atm", "cash wdl", "withdrawn at", "cwdr"),
    "Transfers" to listOf("transfer", "imps", "neft", "rtgs", "sent to", "to vpa", "p2p"),
)

private fun categorize(body: String): String {
    val b = body.lowercase()
    for ((cat, keys) in CATEGORY_RULES) if (keys.any { b.contains(it) }) return cat
    return "Other"
}

/** Pull the largest rupee-looking amount from the body (the txn amount is usually
 *  the most prominent; available-balance is filtered out by preferring the first
 *  amount that follows a Rs/INR token and is not preceded by "bal"). */
private val AMOUNT_RE = Regex("""(?:rs\.?|inr|₹)\s*([0-9][0-9,]*(?:\.[0-9]{1,2})?)""", RegexOption.IGNORE_CASE)

private fun parseAmount(body: String): Double? {
    val lower = body.lowercase()
    var best: Double? = null
    for (m in AMOUNT_RE.findAll(body)) {
        val idx = m.range.first
        // Skip amounts that are clearly the leftover balance, not the txn value.
        val window = lower.substring(maxOf(0, idx - 14), idx)
        if (window.contains("bal") || window.contains("avl") || window.contains("available")) continue
        val v = m.groupValues[1].replace(",", "").toDoubleOrNull() ?: continue
        // Prefer the first qualifying amount (the txn value typically comes first).
        if (best == null) best = v
    }
    return best
}

/** A rough counterparty/merchant token, for the top-merchants list. */
private fun extractMerchant(body: String, sender: String): String {
    val lower = body.lowercase()
    // UPI "to <name>" / "at <merchant>" patterns.
    Regex("""(?:to|at|towards|in favour of)\s+([A-Za-z0-9 &._-]{3,30})""", RegexOption.IGNORE_CASE)
        .find(body)?.let { return it.groupValues[1].trim().trim('.', '-', '_').take(24) }
    // Known brand keyword if present.
    for ((_, keys) in CATEGORY_RULES) for (k in keys) if (lower.contains(k) && k.length > 3)
        return k.replaceFirstChar { it.uppercase() }
    return sender.take(16)
}

private fun isTransaction(body: String): Boolean {
    val b = body.lowercase()
    val hasDir = DEBIT_WORDS.any { b.contains(it) } || CREDIT_WORDS.any { b.contains(it) }
    val hasHint = TXN_HINTS.any { b.contains(it) }
    return hasDir && hasHint
}

private fun summarize(context: Context, days: Int, max: Int): JsonObject {
    val sinceMs = System.currentTimeMillis() - days.toLong() * 24 * 60 * 60 * 1000
    val txns = mutableListOf<Txn>()
    runCatching {
        val uri = Telephony.Sms.Inbox.CONTENT_URI
        val projection = arrayOf(Telephony.Sms.ADDRESS, Telephony.Sms.BODY, Telephony.Sms.DATE)
        val selection = "${Telephony.Sms.DATE} >= ?"
        val selArgs = arrayOf(sinceMs.toString())
        val sort = "${Telephony.Sms.DATE} DESC"
        context.contentResolver.query(uri, projection, selection, selArgs, sort)?.use { c ->
            val iAddr = c.getColumnIndex(Telephony.Sms.ADDRESS)
            val iBody = c.getColumnIndex(Telephony.Sms.BODY)
            val iDate = c.getColumnIndex(Telephony.Sms.DATE)
            var scanned = 0
            while (c.moveToNext() && scanned < max) {
                scanned++
                val body = c.getString(iBody) ?: continue
                if (!isTransaction(body)) continue
                val amount = parseAmount(body) ?: continue
                val sender = c.getString(iAddr) ?: "?"
                val date = c.getLong(iDate)
                val b = body.lowercase()
                // Direction: prefer explicit debit words; fall back to credit.
                val isDebit = when {
                    DEBIT_WORDS.any { b.contains(it) } -> true
                    CREDIT_WORDS.any { b.contains(it) } -> false
                    else -> true
                }
                txns += Txn(date, sender, amount, isDebit, categorize(body), extractMerchant(body, sender))
            }
        }
    }

    if (txns.isEmpty()) {
        return buildJsonObject {
            put("window_days", JsonPrimitive(days))
            put("transaction_count", JsonPrimitive(0))
            put("note", JsonPrimitive(
                "No transaction SMS found in the last $days days. The user may use a bank that " +
                "doesn't SMS alerts, may have deleted them, or the lookback is too short — try a larger 'days'."
            ))
        }
    }

    val spent = txns.filter { it.isDebit }.sumOf { it.amount }
    val received = txns.filter { !it.isDebit }.sumOf { it.amount }

    // Spend by category (debits only).
    val byCat = txns.filter { it.isDebit }
        .groupBy { it.category }
        .mapValues { (_, v) -> v.sumOf { it.amount } }
        .entries.sortedByDescending { it.value }
        .take(6)

    // Top merchants by total spend (debits only).
    val topMerchants = txns.filter { it.isDebit }
        .groupBy { it.merchant.lowercase() }
        .map { (_, v) -> Triple(v.first().merchant, v.sumOf { it.amount }, v.size) }
        .sortedByDescending { it.second }
        .take(5)

    val dateFmt = SimpleDateFormat("MMM dd", Locale.US)
    val recent = txns.sortedByDescending { it.timeMs }.take(8)

    fun r(v: Double): Long = v.roundToLong()

    return buildJsonObject {
        put("window_days", JsonPrimitive(days))
        put("transaction_count", JsonPrimitive(txns.size))
        put("currency", JsonPrimitive("INR"))
        put("total_spent", JsonPrimitive(r(spent)))
        put("total_received", JsonPrimitive(r(received)))
        put("net", JsonPrimitive(r(received - spent)))
        put("by_category", buildJsonObject {
            byCat.forEach { put(it.key, JsonPrimitive(r(it.value))) }
        })
        put("top_merchants", buildJsonArray {
            topMerchants.forEach { (name, amt, count) ->
                add(buildJsonObject {
                    put("name", JsonPrimitive(name))
                    put("spent", JsonPrimitive(r(amt)))
                    put("count", JsonPrimitive(count))
                })
            }
        })
        put("recent", buildJsonArray {
            recent.forEach { t ->
                add(buildJsonObject {
                    put("date", JsonPrimitive(dateFmt.format(Date(t.timeMs))))
                    put("amount", JsonPrimitive((if (t.isDebit) -r(t.amount) else r(t.amount))))
                    put("cat", JsonPrimitive(t.category))
                    put("desc", JsonPrimitive(t.merchant))
                })
            }
        })
        put("note", JsonPrimitive("Parsed on-device from ${txns.size} transaction SMS. Amounts pre-summed; do not re-add."))
    }
}
