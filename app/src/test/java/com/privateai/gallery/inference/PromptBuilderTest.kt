package com.privateai.gallery.inference

import com.google.common.truth.Truth.assertThat
import kotlin.test.Test

class PromptBuilderTest {
    @Test fun `resolves template variables in system prompt`() {
        val out = PromptBuilder.build(
            systemPrompt = "You are helpful. Today is {{current_date}}.",
            vars = mapOf("current_date" to "2026-05-22"),
            history = emptyList(),
            userMessage = "Hi",
        )
        assertThat(out).contains("Today is 2026-05-22.")
        assertThat(out).doesNotContain("{{current_date}}")
    }

    @Test fun `includes history turns and final user message in order`() {
        val out = PromptBuilder.build(
            systemPrompt = "S",
            vars = emptyMap(),
            history = listOf("user" to "first", "assistant" to "reply"),
            userMessage = "second",
        )
        val idxFirst = out.indexOf("first")
        val idxReply = out.indexOf("reply")
        val idxSecond = out.indexOf("second")
        assertThat(idxFirst).isLessThan(idxReply)
        assertThat(idxReply).isLessThan(idxSecond)
    }
}
