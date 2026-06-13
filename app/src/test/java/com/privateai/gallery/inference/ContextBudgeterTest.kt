package com.privateai.gallery.inference

import com.google.common.truth.Truth.assertThat
import kotlin.test.Test

class ContextBudgeterTest {
    private fun turns(n: Int, each: String = "hello there friend") =
        (1..n).map { "user" to "$each #$it" }

    @Test fun `returns input unchanged when under budget`() {
        val sys = "You are helpful."
        val t = turns(3)
        val r = ContextBudgeter.fit(sys, t, contextTokens = 4096)
        assertThat(r.systemPrompt).isEqualTo(sys)
        assertThat(r.turns).isEqualTo(t)
    }

    @Test fun `drops oldest turns but keeps the most recent and the final turn`() {
        val sys = "sys"
        val t = turns(40, each = "x".repeat(200))           // far over a tiny window
        val r = ContextBudgeter.fit(sys, t, contextTokens = 512, reserve = 64, protectRecent = 4)
        assertThat(r.turns.size).isLessThan(t.size)          // trimmed
        assertThat(r.turns.last()).isEqualTo(t.last())       // current turn preserved
        // kept turns are a contiguous suffix of the original
        assertThat(t.takeLast(r.turns.size)).isEqualTo(r.turns)
    }

    @Test fun `truncates an oversized system prompt to fit`() {
        val sys = "S".repeat(20000)
        val r = ContextBudgeter.fit(sys, turns(1), contextTokens = 1024, reserve = 64)
        assertThat(r.systemPrompt.length).isLessThan(sys.length)
        assertThat(r.systemPrompt).contains("truncated")
    }

    @Test fun `head-tail truncates a single oversized current turn`() {
        val sys = "sys"
        val huge = "A".repeat(8000) + "MIDDLE" + "Z".repeat(8000)
        val r = ContextBudgeter.fit(sys, listOf("user" to huge), contextTokens = 1024, reserve = 64)
        val kept = r.turns.single().second
        assertThat(kept.length).isLessThan(huge.length)
        assertThat(kept).startsWith("A")
        assertThat(kept).endsWith("Z")
        assertThat(kept).contains("truncated")
    }

    @Test fun `estimateTokens grows with length`() {
        assertThat(ContextBudgeter.estimateTokens("a".repeat(1000)))
            .isGreaterThan(ContextBudgeter.estimateTokens("a".repeat(100)))
    }
}
