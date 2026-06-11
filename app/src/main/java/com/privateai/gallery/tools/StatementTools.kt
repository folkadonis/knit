package com.privateai.gallery.tools

import com.privateai.gallery.rag.UserDocumentStore
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToLong

/**
 * Analyses the user's UPLOADED bank statement (the active document in
 * Settings → Documents) — entirely on-device. Replaces the old READ_SMS path:
 * no restricted permission, richer data (a 6-month statement beats SMS alerts),
 * and clean installs past Play Protect.
 *
 * The heavy lifting (line parsing, debit/credit direction, category bucketing,
 * subscription detection, totals) happens here in Kotlin because small on-device
 * models can't reliably parse hundreds of rows or sum rupee amounts. The model
 * receives pre-computed aggregates only.
 */
fun statementAnalyzeTool(docs: UserDocumentStore): Tool = Tool(
    name = "statement.analyze",
    description = "Analyses the user's uploaded bank statement (the active document) on-device and " +
        "returns a pre-computed money summary: {window_days, transaction_count, currency, total_spent, " +
        "total_received, net, by_category, top_merchants, subscriptions, monthly_subscription_cost, recent}. " +
        "Amounts are already summed and recurring charges already detected — do NOT re-add them. " +
        "Returns {error} when no statement is uploaded.",
    example = """{"tool":"statement.analyze","args":{}}""",
    execute = { _ ->
        val text = docs.activeText()
        if (text == null) {
            buildJsonObject {
                put("error", JsonPrimitive(
                    "No statement uploaded yet. Upload your bank statement (PDF or text — ideally the " +
                        "last 6 months) in Settings → Documents, then ask again."
                ))
            }
        } else {
            StatementParser.parse(text)
        }
    },
)

/**
 * Pure parser: bank-statement text → spending summary JSON. No Android deps, so
 * it's unit-testable on the JVM. Heuristics are tuned for Indian bank statements
 * (day-first dates, ₹/INR amounts with 2 decimals, a running-balance column).
 */
object StatementParser {

    private data class Txn(
        val epochDay: Long,
        val amount: Double,      // always positive
        val isDebit: Boolean,    // true = money out
        val category: String,
        val merchant: String,
    )

    private data class Subscription(
        val name: String,
        val amount: Double,
        val cadence: String,
        val count: Int,
        val monthlyEst: Double,
    )

    // dd/mm/yyyy, dd-mm-yy, dd.mm.yyyy
    private val NUMERIC_DATE = Regex("""\b(\d{1,2})[/.\-](\d{1,2})[/.\-](\d{2,4})\b""")
    // 02 Jan 2026 / 02-Jan-26 / 2 January 2026
    private val MONTHS = listOf("jan", "feb", "mar", "apr", "may", "jun", "jul", "aug", "sep", "oct", "nov", "dec")
    private val NAMED_DATE = Regex(
        """\b(\d{1,2})[ \-]?(jan|feb|mar|apr|may|jun|jul|aug|sep|oct|nov|dec)[a-z]*[ \-,]+(\d{2,4})\b""",
        RegexOption.IGNORE_CASE,
    )
    // Amounts: 1,23,456.78 (statements print 2 decimals) or ₹/Rs-prefixed numbers.
    private val AMOUNT = Regex("""(?:(?:rs\.?|inr|₹)\s*)?(\d[\d,]*\.\d{2})\b|(?:rs\.?|inr|₹)\s*(\d[\d,]*)\b""", RegexOption.IGNORE_CASE)
    private val CR_MARK = Regex("""\b(cr|credit|deposit)\b""", RegexOption.IGNORE_CASE)
    private val DR_MARK = Regex("""\b(dr|debit|withdrawal)\b""", RegexOption.IGNORE_CASE)

    /** Crude category keywords → bucket. First match wins. */
    private val CATEGORY_RULES: List<Pair<String, List<String>>> = listOf(
        "Food & Dining" to listOf("swiggy", "zomato", "restaurant", "cafe", "dominos", "mcdonald", "kfc", "food", "hotel", "bakery", "dunzo"),
        "Groceries" to listOf("bigbasket", "blinkit", "zepto", "grofers", "dmart", "grocery", "supermarket", "reliance fresh"),
        "Shopping" to listOf("amazon", "flipkart", "myntra", "ajio", "meesho", "nykaa", "store", "mall", "lifestyle"),
        "Transport" to listOf("uber", "ola", "rapido", "irctc", "metro", "redbus", "fuel", "petrol", "diesel", "hpcl", "iocl", "bpcl", "fastag", "toll"),
        "Bills & Utilities" to listOf("electricity", "bescom", "recharge", "airtel", "jio", "vodafone", "broadband", "gas", "water", "dth", "tata power", "bill"),
        "Entertainment" to listOf("netflix", "spotify", "hotstar", "prime", "bookmyshow", "pvr", "inox", "youtube", "subscription"),
        "Health" to listOf("pharmacy", "apollo", "medplus", "hospital", "clinic", "1mg", "pharmeasy", "diagnostic", "medical"),
        "Investments" to listOf("zerodha", "groww", "upstox", "mutual fund", "sip", "nps", "ppf", "demat", "kuvera", "indmoney"),
        "EMI & Loans" to listOf("emi", "loan", "cred ", "bajaj fin", "instalment", "installment", "interest"),
        "Cash / ATM" to listOf("atm", "cash wdl", "cwdr", "cash withdrawal"),
        "Transfers" to listOf("imps", "neft", "rtgs", "transfer", "p2p"),
        "Salary & Income" to listOf("salary", "sal credit", "payroll", "stipend"),
    )

    private val SUBSCRIPTION_BRANDS = listOf(
        "netflix", "spotify", "hotstar", "prime", "youtube", "disney", "sony liv", "zee5",
        "apple", "google one", "icloud", "audible", "kindle", "canva", "adobe",
        "notion", "dropbox", "linkedin", "chatgpt", "openai", "github", "microsoft 365",
        "office 365", "cult", "cure.fit", "swiggy one", "zomato gold",
    )

    fun parse(text: String): JsonObject {
        val txns = mutableListOf<Txn>()
        var prevBalance: Double? = null

        for (rawLine in text.lineSequence()) {
            val line = rawLine.trim()
            if (line.length < 8) continue
            val epochDay = parseDate(line) ?: continue
            val amounts = AMOUNT.findAll(line)
                .mapNotNull { m -> (m.groupValues[1].ifEmpty { m.groupValues[2] }).replace(",", "").toDoubleOrNull() }
                .filter { it > 0.0 }
                .toList()
            if (amounts.isEmpty()) continue

            // With a running-balance column (>=2 amounts, balance last), the delta
            // against the previous balance gives direction + true txn amount.
            var amount: Double
            var isDebit: Boolean
            val balance = if (amounts.size >= 2) amounts.last() else null
            val lineAmounts = if (amounts.size >= 2) amounts.dropLast(1) else amounts
            if (balance != null && prevBalance != null) {
                val delta = balance - prevBalance!!
                isDebit = delta < 0
                val matched = lineAmounts.firstOrNull { abs(it - abs(delta)) < 0.51 }
                amount = matched ?: abs(delta).takeIf { it > 0.0 } ?: lineAmounts.first()
            } else {
                amount = lineAmounts.first()
                isDebit = when {
                    DR_MARK.containsMatchIn(line) -> true
                    CR_MARK.containsMatchIn(line) -> false
                    else -> true   // most statement rows are spends
                }
            }
            if (balance != null) prevBalance = balance
            if (amount <= 0.0) continue

            txns += Txn(epochDay, amount, isDebit, categorize(line), extractMerchant(line))
        }

        if (txns.isEmpty()) {
            return buildJsonObject {
                put("transaction_count", JsonPrimitive(0))
                put("note", JsonPrimitive(
                    "No transactions recognised in the uploaded document. Make sure it's a bank " +
                        "statement (rows with a date and amounts). A text-based PDF works best."
                ))
            }
        }

        val windowDays = ((txns.maxOf { it.epochDay } - txns.minOf { it.epochDay }) + 1).coerceAtLeast(1)
        val spent = txns.filter { it.isDebit }.sumOf { it.amount }
        val received = txns.filter { !it.isDebit }.sumOf { it.amount }
        val byCat = txns.filter { it.isDebit }
            .groupBy { it.category }
            .mapValues { (_, v) -> v.sumOf { it.amount } }
            .entries.sortedByDescending { it.value }.take(6)
        val topMerchants = txns.filter { it.isDebit }
            .groupBy { it.merchant.lowercase() }
            .map { (_, v) -> Triple(v.first().merchant, v.sumOf { it.amount }, v.size) }
            .sortedByDescending { it.second }.take(5)
        val subscriptions = detectSubscriptions(txns, windowDays)
        val monthlySubCost = subscriptions.sumOf { it.monthlyEst }
        val fmt = DateTimeFormatter.ofPattern("MMM dd", Locale.US)
        val recent = txns.sortedByDescending { it.epochDay }.take(6)

        fun r(v: Double): Long = v.roundToLong()

        return buildJsonObject {
            put("window_days", JsonPrimitive(windowDays))
            put("transaction_count", JsonPrimitive(txns.size))
            put("currency", JsonPrimitive("INR"))
            put("total_spent", JsonPrimitive(r(spent)))
            put("total_received", JsonPrimitive(r(received)))
            put("net", JsonPrimitive(r(received - spent)))
            put("by_category", buildJsonObject { byCat.forEach { put(it.key, JsonPrimitive(r(it.value))) } })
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
                    })
                }
            })
            put("recent", buildJsonArray {
                recent.forEach { t ->
                    add(buildJsonObject {
                        put("date", JsonPrimitive(LocalDate.ofEpochDay(t.epochDay).format(fmt)))
                        put("amount", JsonPrimitive(if (t.isDebit) -r(t.amount) else r(t.amount)))
                        put("cat", JsonPrimitive(t.category))
                        put("desc", JsonPrimitive(t.merchant))
                    })
                }
            })
            put("note", JsonPrimitive(
                "Parsed on-device from the uploaded statement (${txns.size} rows over $windowDays days). " +
                    "Amounts pre-summed; do not re-add."
            ))
        }
    }

    // --- internals ---

    private fun parseDate(line: String): Long? {
        NUMERIC_DATE.find(line)?.let { m ->
            val (d, mo, y) = m.destructured
            return toEpochDay(d.toInt(), mo.toInt(), y.toInt())
        }
        NAMED_DATE.find(line)?.let { m ->
            val day = m.groupValues[1].toInt()
            val month = MONTHS.indexOf(m.groupValues[2].lowercase()) + 1
            val year = m.groupValues[3].toInt()
            return toEpochDay(day, month, year)
        }
        return null
    }

    private fun toEpochDay(day: Int, month: Int, yearRaw: Int): Long? {
        val year = if (yearRaw < 100) 2000 + yearRaw else yearRaw
        if (month !in 1..12 || day !in 1..31) return null
        return runCatching { LocalDate.of(year, month, day).toEpochDay() }.getOrNull()
    }

    private fun categorize(line: String): String {
        val l = line.lowercase()
        for ((cat, keys) in CATEGORY_RULES) if (keys.any { l.contains(it) }) return cat
        return "Other"
    }

    private fun extractMerchant(line: String): String {
        // UPI/IMPS narration: UPI-MERCHANT NAME-handle@bank / IMPS-name / NEFT-name
        Regex("""(?:UPI|IMPS|NEFT|RTGS|POS)[-/ ]+([A-Za-z][A-Za-z0-9 .&_]{2,28})""", RegexOption.IGNORE_CASE)
            .find(line)?.let { return it.groupValues[1].trim().trimEnd('-', '/', '.') }
        // Known brand keyword.
        val l = line.lowercase()
        for ((_, keys) in CATEGORY_RULES) for (k in keys) {
            if (k.length > 3 && l.contains(k)) return k.replaceFirstChar { it.uppercase() }
        }
        // Fallback: first alphabetic run after the date.
        Regex("""[A-Za-z][A-Za-z .&_]{3,24}""").find(line.replace(NUMERIC_DATE, " "))
            ?.let { return it.value.trim() }
        return "Unknown"
    }

    private fun median(values: List<Long>): Long {
        if (values.isEmpty()) return 0
        val s = values.sorted()
        val m = s.size / 2
        return if (s.size % 2 == 1) s[m] else (s[m - 1] + s[m]) / 2
    }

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

    private fun detectSubscriptions(txns: List<Txn>, windowDays: Long): List<Subscription> {
        val out = mutableListOf<Subscription>()
        val groups = txns.filter { it.isDebit }.groupBy { it.merchant.lowercase().trim() }
        for ((key, items) in groups) {
            val sorted = items.sortedBy { it.epochDay }
            val amounts = sorted.map { it.amount }.sorted()
            val typical = amounts[amounts.size / 2]
            if (typical <= 0) continue
            val isKnownBrand = SUBSCRIPTION_BRANDS.any { key.contains(it) }

            if (sorted.size < 2) {
                // A single charge from a known brand across a ~half-year+ statement
                // is most likely an annual subscription.
                if (isKnownBrand && windowDays >= 150) {
                    out += Subscription(sorted.first().merchant, typical, "yearly", 1, typical * perMonth("yearly"))
                }
                continue
            }
            val stable = amounts.all { abs(it - typical) <= typical * 0.25 }
            if (!stable && !isKnownBrand) continue
            val gaps = sorted.zipWithNext { a, b -> b.epochDay - a.epochDay }.filter { it > 0 }
            val cadence = cadenceForGap(median(gaps)) ?: if (isKnownBrand) "monthly" else continue
            out += Subscription(sorted.first().merchant, typical, cadence, sorted.size, typical * perMonth(cadence))
        }
        return out.sortedByDescending { it.monthlyEst }.take(8)
    }
}
