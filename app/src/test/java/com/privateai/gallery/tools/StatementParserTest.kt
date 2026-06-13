package com.privateai.gallery.tools

import com.google.common.truth.Truth.assertThat
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlin.test.Test

class StatementParserTest {

    /** Six months of a typical Indian statement: running balance column,
     *  monthly Netflix, one salary credit, ATM withdrawal, header noise. */
    private val statement = """
        HDFC BANK STATEMENT — A/C XXXX1234
        Date       Narration                      Amount      Balance
        01/01/26   UPI-SWIGGY BANGALORE-x@icici   450.00      50,000.00
        05/01/26   NEFT-ACME CORP SALARY JAN      75,000.00   1,25,000.00
        10/01/26   UPI-NETFLIX-x@hdfc             649.00      1,24,351.00
        10/02/26   UPI-NETFLIX-x@hdfc             649.00      1,23,702.00
        12/02/26   ATM CASH WDL MG ROAD           5,000.00    1,18,702.00
        10/03/26   UPI-NETFLIX-x@hdfc             649.00      1,18,053.00
        10/04/26   UPI-NETFLIX-x@hdfc             649.00      1,17,404.00
        10/05/26   UPI-NETFLIX-x@hdfc             649.00      1,16,755.00
        10/06/26   UPI-NETFLIX-x@hdfc             649.00      1,16,106.00
        *** End of statement ***
    """.trimIndent()

    private fun num(o: JsonObject, key: String): Long =
        o[key]!!.jsonPrimitive.content.toLong()

    @Test
    fun `parses rows, skips headers, sums debits and credits`() {
        val s = StatementParser.parse(statement)
        assertThat(num(s, "transaction_count")).isEqualTo(9)
        assertThat(num(s, "total_spent")).isEqualTo(450 + 5000 + 649L * 6)
        assertThat(num(s, "total_received")).isEqualTo(75000)
        assertThat(num(s, "net")).isEqualTo(75000 - (450 + 5000 + 649L * 6))
    }

    @Test
    fun `running-balance delta classifies the salary row as a credit`() {
        val s = StatementParser.parse(statement)
        // If salary were misread as a debit, total_received would be 0.
        assertThat(num(s, "total_received")).isEqualTo(75000)
    }

    @Test
    fun `detects netflix as a monthly subscription`() {
        val s = StatementParser.parse(statement)
        val subs = (s["subscriptions"] as JsonArray).map { it as JsonObject }
        val netflix = subs.firstOrNull { it["name"]!!.jsonPrimitive.content.contains("NETFLIX", ignoreCase = true) }
        assertThat(netflix).isNotNull()
        assertThat(netflix!!["cadence"]!!.jsonPrimitive.content).isEqualTo("monthly")
        assertThat(num(netflix, "amount")).isEqualTo(649)
        assertThat(num(s, "monthly_subscription_cost")).isEqualTo(649)
    }

    @Test
    fun `window spans first to last transaction date`() {
        val s = StatementParser.parse(statement)
        assertThat(num(s, "window_days")).isEqualTo(161) // 01 Jan → 10 Jun 2026
    }

    @Test
    fun `categorizes spends`() {
        val s = StatementParser.parse(statement)
        val cats = s["by_category"] as JsonObject
        assertThat(num(cats, "Entertainment")).isEqualTo(649L * 6)
        assertThat(cats.keys).contains("Cash / ATM")
    }

    @Test
    fun `non-statement text yields zero transactions with a helpful note`() {
        val s = StatementParser.parse("Dear customer, thank you for banking with us.")
        assertThat(num(s, "transaction_count")).isEqualTo(0)
        assertThat(s["note"]!!.jsonPrimitive.content).contains("No transactions")
    }
}
