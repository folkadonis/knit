package com.privateai.gallery.inference

import com.google.common.truth.Truth.assertThat
import kotlin.test.Test

/** Pure tests for Ollama /api/generate JSONL stream parsing. */
class RemoteInferenceBackendTest {

    private fun parse(line: String) = RemoteInferenceBackend.parseOllamaLine(line)

    @Test
    fun `a normal token line yields its text, not done`() {
        val c = parse("""{"model":"qwen2.5","response":"Hello","done":false}""")
        assertThat(c.text).isEqualTo("Hello")
        assertThat(c.done).isFalse()
    }

    @Test
    fun `the final line signals done`() {
        val c = parse("""{"response":"","done":true,"total_duration":123}""")
        assertThat(c.text).isEmpty()
        assertThat(c.done).isTrue()
    }

    @Test
    fun `preserves whitespace-only response deltas`() {
        assertThat(parse("""{"response":" ","done":false}""").text).isEqualTo(" ")
    }

    @Test
    fun `blank and non-JSON lines are inert (empty, not done)`() {
        listOf("", "   ", "not json", "{oops", "[]").forEach {
            val c = parse(it)
            assertThat(c.text).isEmpty()
            assertThat(c.done).isFalse()
        }
    }

    @Test
    fun `missing fields default safely`() {
        val c = parse("""{"model":"x"}""")
        assertThat(c.text).isEmpty()
        assertThat(c.done).isFalse()
    }
}
