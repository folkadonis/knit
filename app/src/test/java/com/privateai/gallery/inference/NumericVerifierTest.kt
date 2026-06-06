package com.privateai.gallery.inference

import com.google.common.truth.Truth.assertThat
import kotlin.test.Test

class NumericVerifierTest {

    @Test fun `grounded reply has no fabricated numbers`() {
        val sources = listOf("""{"total_spent":5000,"net":1200}""", "Food & Dining ₹820")
        val reply = "You spent ₹5,000; ₹820 went to food. Net ₹1,200."
        assertThat(NumericVerifier.fabricated(reply, sources)).isEmpty()
        assertThat(NumericVerifier.isGrounded(reply, sources)).isTrue()
    }

    @Test fun `flags a fabricated number not in the sources`() {
        val sources = listOf("""{"total_spent":5000}""")
        val reply = "You spent ₹5,000, saving ₹9,999 versus last month."
        assertThat(NumericVerifier.fabricated(reply, sources)).contains(9999.0)
    }

    @Test fun `tolerates rounding`() {
        val sources = listOf("total 5000.00, share 33.33%")
        val reply = "Total ₹5,000 (about 33.3%)."
        assertThat(NumericVerifier.fabricated(reply, sources)).isEmpty()
    }

    @Test fun `with no source numbers every reply number is fabricated`() {
        val reply = "You have 3 subscriptions costing ₹1499."
        val flagged = NumericVerifier.fabricated(reply, listOf("no figures here"))
        assertThat(flagged).containsExactly(3.0, 1499.0)
    }

    @Test fun `extractNumbers handles currency commas and percents`() {
        assertThat(NumericVerifier.extractNumbers("₹1,23,456.78 and 80% and 5"))
            .containsExactly(123456.78, 80.0, 5.0).inOrder()
    }
}
