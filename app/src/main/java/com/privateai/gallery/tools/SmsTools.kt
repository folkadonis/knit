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
        "pre-computed money summary. Promotional/marketing SMS are filtered out. " +
        "Args (all optional): days (lookback window, default 365 = full year, max 365), " +
        "max (messages to scan, default 3000, max 8000). " +
        "Returns: {window_days, transaction_count, currency, total_spent, total_received, net, " +
        "by_category:{...}, top_merchants:[...], subscriptions:[{name,amount,cadence,monthly_est,count}], " +
        "monthly_subscription_cost, recent:[...]}. Amounts are already summed and recurring charges " +
        "already detected — do NOT re-add them; just interpret and advise.",
    example = """{"tool":"sms.read_transactions","args":{"days":365}}""",
    schema = ToolSchema(listOf(
        ArgSpec("days", ArgType.INT, default = JsonPrimitive(365), description = "lookback window, max 365"),
        ArgSpec("max", ArgType.INT, description = "messages to scan"),
    )),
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
        val days = args["days"]?.jsonPrimitive?.contentOrNull?.toIntOrNull()?.coerceIn(1, 365) ?: 365
        val max = args["max"]?.jsonPrimitive?.contentOrNull?.toIntOrNull()?.coerceIn(50, 8000) ?: 3000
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

private data class Subscription(
    val name: String,
    val amount: Double,       // typical per-charge amount
    val cadence: String,      // "weekly" / "monthly" / etc.
    val count: Int,           // how many charges seen in the window
    val monthlyEst: Double,   // normalised cost per month
    val lastMs: Long,
)

// Word-boundary regex so "credited" doesn't match "credit card OFFER" and "paid"
// doesn't match "prepaid". A real alert reports a COMPLETED debit/credit.
private val DEBIT_RE = Regex("""\b(debited|spent|withdrawn|deducted|paid|purchased)\b""", RegexOption.IGNORE_CASE)
private val CREDIT_RE = Regex("""\b(credited|received|deposited|refunded)\b""", RegexOption.IGNORE_CASE)

// An account/card/UPI token — present in genuine bank alerts, absent from most promos.
private val ACCOUNT_RE = Regex(
    """(a/c|ac/|acct|\baccount\b|\bcard\b|x{2,}\d|\*{2,}\d|\bvpa\b|\bupi\b|\bimps\b|\bneft\b|\brtgs\b|avl\s*bal|avbl\s*bal|available\s*bal|a/c\s*no)""",
    RegexOption.IGNORE_CASE,
)

// Marketing / promo language. If ANY of these appear, it's not a real transaction —
// reject outright. This kills "spend Rs.500 get Rs.100 cashback", loan offers, sales.
private val PROMO_RE = Regex(
    """\b(off|offer|offers|discount|cashback|coupon|voucher|sale|deal|deals|win|winner|congratulation|congrats|hurry|expires|expiring|lowest|buy\s*now|shop\s*now|order\s*now|use\s*code|promo|reward\s*point|redeem|pre-?approved|eligible|apply\s*now|get\s*up\s*to|flat\s*\d|save\s*up\s*to|emi\s*offer|loan\s*offer|click|t&c|terms\s*apply|http|www\.|\bbit\.ly|unsubscribe)\b""",
    RegexOption.IGNORE_CASE,
)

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
    // Reject anything that smells like marketing first.
    if (PROMO_RE.containsMatchIn(body)) return false
    val hasDir = DEBIT_RE.containsMatchIn(body) || CREDIT_RE.containsMatchIn(body)
    val hasAccount = ACCOUNT_RE.containsMatchIn(body)
    // Genuine alert = a completed debit/credit AND an account/card/UPI reference.
    return hasDir && hasAccount
}

/** Streaming/SaaS brands that are subscriptions even when only a couple charges show. */
private val SUBSCRIPTION_BRANDS = listOf(
    "netflix", "spotify", "hotstar", "prime", "youtube", "disney", "sony liv", "zee5",
    "apple", "google one", "icloud", "audible", "kindle", "canva", "adobe",
    "notion", "dropbox", "linkedin", "chatgpt", "openai", "github", "microsoft 365",
    "office 365", "cult", "cure.fit", "swiggy one", "zomato gold",
)

private fun median(values: List<Long>): Long {
    if (values.isEmpty()) return 0
    val s = values.sorted()
    val m = s.size / 2
    return if (s.size % 2 == 1) s[m] else (s[m - 1] + s[m]) / 2
}

/** Maps a median gap (in days) to a cadence label, or null if it isn't periodic. */
private fun cadenceForGap(days: Long): String? = when (days) {
    in 5..9 -> "weekly"
    in 12..16 -> "fortnightly"
    in 25..35 -> "monthly"
    in 55..70 -> "bi-monthly"
    in 80..100 -> "quarterly"
    in 160..200 -> "half-yearly"
    in 330..400 -> "yearly"
    else -> null
}

/** Charges per month for a cadence — used to normalise cost to a monthly figure. */
private fun perMonth(cadence: String): Double = when (cadence) {
    "weekly" -> 4.33
    "fortnightly" -> 2.17
    "monthly" -> 1.0
    "bi-monthly" -> 0.5
    "quarterly" -> 1.0 / 3
    "half-yearly" -> 1.0 / 6
    "yearly" -> 1.0 / 12
    else -> 1.0
}

/**
 * Finds recurring debits: same merchant charged 2+ times at a steady interval and
 * a roughly stable amount, OR a known subscription brand seen 2+ times. Returns
 * them sorted by monthly cost (most expensive first).
 */
private fun detectSubscriptions(txns: List<Txn>, windowDays: Int): List<Subscription> {
    val out = mutableListOf<Subscription>()
    val debits = txns.filter { it.isDebit }
    val groups = debits.groupBy { it.merchant.lowercase().trim() }
    for ((key, items) in groups) {
        val sorted = items.sortedBy { it.timeMs }
        val amounts = sorted.map { it.amount }.sorted()
        val typical = amounts[amounts.size / 2]                       // median amount
        if (typical <= 0) continue
        val isKnownBrand = SUBSCRIPTION_BRANDS.any { key.contains(it) }

        // A single charge from a known brand over a year-ish window is almost
        // certainly an ANNUAL subscription (e.g. Prime ₹1499/yr shows once).
        if (sorted.size < 2) {
            if (isKnownBrand && windowDays >= 300) {
                out += Subscription(
                    name = sorted.first().merchant, amount = typical, cadence = "yearly",
                    count = 1, monthlyEst = typical * perMonth("yearly"), lastMs = sorted.last().timeMs,
                )
            }
            continue
        }

        // Amounts must be roughly stable (subscriptions are fixed-ish): every charge
        // within 25% of the median. Skip groups that are clearly variable spend.
        val stable = amounts.all { kotlin.math.abs(it - typical) <= typical * 0.25 }
        if (!stable && !isKnownBrand) continue

        val gapsDays = sorted.zipWithNext { a, b ->
            (b.timeMs - a.timeMs) / (24L * 60 * 60 * 1000)
        }.filter { it > 0 }
        val medianGap = median(gapsDays)
        val cadence = cadenceForGap(medianGap)
            ?: if (isKnownBrand) "monthly" else continue            // brands default to monthly

        out += Subscription(
            name = sorted.first().merchant,
            amount = typical,
            cadence = cadence,
            count = sorted.size,
            monthlyEst = typical * perMonth(cadence),
            lastMs = sorted.last().timeMs,
        )
    }
    return out.sortedByDescending { it.monthlyEst }.take(8)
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
                // Direction: credit words win when present (e.g. "salary credited"),
                // otherwise treat as a debit (the common case).
                val isDebit = !(CREDIT_RE.containsMatchIn(body) && !DEBIT_RE.containsMatchIn(body))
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

    val subscriptions = detectSubscriptions(txns, days)
    val monthlySubCost = subscriptions.sumOf { it.monthlyEst }

    val dateFmt = SimpleDateFormat("MMM dd", Locale.US)
    val recent = txns.sortedByDescending { it.timeMs }.take(6)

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
        put("monthly_subscription_cost", JsonPrimitive(r(monthlySubCost)))
        put("subscriptions", buildJsonArray {
            subscriptions.forEach { s ->
                add(buildJsonObject {
                    put("name", JsonPrimitive(s.name))
                    put("amount", JsonPrimitive(r(s.amount)))
                    put("cadence", JsonPrimitive(s.cadence))
                    put("monthly_est", JsonPrimitive(r(s.monthlyEst)))
                    put("count", JsonPrimitive(s.count))
                    put("last", JsonPrimitive(dateFmt.format(Date(s.lastMs))))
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
