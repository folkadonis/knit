package com.privateai.gallery.tools

import com.google.common.truth.Truth.assertThat
import kotlinx.serialization.json.jsonPrimitive
import kotlin.test.Test

class ToolCallParserTest {
    @Test fun `parses a clean tool call`() {
        val raw = """{"tool":"calculator","args":{"expression":"2+3"}}"""
        val call = ToolCallParser.parse(raw)
        assertThat(call).isNotNull()
        assertThat(call!!.tool).isEqualTo("calculator")
        assertThat(call.args["expression"]!!.jsonPrimitive.content).isEqualTo("2+3")
    }

    @Test fun `strips a markdown code fence`() {
        val raw = """```json
            {"tool":"time.now","args":{}}
            ```"""
        val call = ToolCallParser.parse(raw)
        assertThat(call).isNotNull()
        assertThat(call!!.tool).isEqualTo("time.now")
    }

    @Test fun `tolerates surrounding whitespace and newlines`() {
        val raw = "\n\n  {\"tool\":\"calculator\",\"args\":{\"expression\":\"1\"}}\n"
        assertThat(ToolCallParser.parse(raw)).isNotNull()
    }

    @Test fun `returns null for non-JSON natural language`() {
        assertThat(ToolCallParser.parse("The answer is 5.")).isNull()
    }

    @Test fun `returns null when the JSON lacks required fields`() {
        assertThat(ToolCallParser.parse("""{"foo":"bar"}""")).isNull()
        assertThat(ToolCallParser.parse("""{"tool":"x"}""")).isNull()
    }

    @Test fun `extracts the first object when embedded in extra text`() {
        // Defensive: if the model adds a stray period after the JSON, parse what we can.
        val raw = """{"tool":"calculator","args":{"expression":"1+1"}}."""
        assertThat(ToolCallParser.parse(raw)).isNotNull()
    }

    // --- Task 6: think-strip, tag form, bare JSON ---

    @Test
    fun `parses bare json on a line`() {
        val c = ToolCallParser.parse("""{"tool":"time.now","args":{}}""")
        assertThat(c).isNotNull()
        assertThat(c!!.tool).isEqualTo("time.now")
    }

    @Test
    fun `parses tool_call tag form`() {
        val c = ToolCallParser.parse("""sure!<tool_call>{"tool":"weather","args":{"city":"Chennai"}}</tool_call>""")
        assertThat(c).isNotNull()
        assertThat(c!!.tool).isEqualTo("weather")
        assertThat(c.args["city"]!!.jsonPrimitive.content).isEqualTo("Chennai")
    }

    @Test
    fun `strips think block before the call`() {
        val raw = "<think>The user wants the time. I should call time.now.</think>\n" +
            """{"tool":"time.now","args":{}}"""
        val c = ToolCallParser.parse(raw)
        assertThat(c).isNotNull()
        assertThat(c!!.tool).isEqualTo("time.now")
    }

    // --- Task 7: truncated repair, key variants, name aliases ---

    @Test
    fun `repairs an unclosed truncated tool_call`() {
        // Model ran out of tokens: tag not closed, JSON missing braces.
        val raw = """<tool_call>{"tool":"weather","args":{"city":"Chennai""""
        val c = ToolCallParser.parse(raw)
        assertThat(c).isNotNull()
        assertThat(c!!.tool).isEqualTo("weather")
        assertThat(c.args["city"]!!.jsonPrimitive.content).isEqualTo("Chennai")
    }

    @Test
    fun `accepts name and parameters key variants`() {
        val c = ToolCallParser.parse("""{"name":"time.now","parameters":{}}""")
        assertThat(c).isNotNull()
        assertThat(c!!.tool).isEqualTo("time.now")
    }

    @Test
    fun `maps a tool-name alias to canonical`() {
        val c = ToolCallParser.parse("""{"tool":"listunread","args":{"max":5}}""")
        assertThat(c).isNotNull()
        assertThat(c!!.tool).isEqualTo("gmail.list_unread")
    }

    @Test
    fun `maps underscore short forms to canonical`() {
        assertThat(ToolCallParser.parse("""{"tool":"send_draft","args":{"draft_id":"r1"}}""")!!.tool)
            .isEqualTo("gmail.send_draft")
        assertThat(ToolCallParser.parse("""{"tool":"read_transactions","args":{"days":365}}""")!!.tool)
            .isEqualTo("sms.read_transactions")
        assertThat(ToolCallParser.parse("""{"tool":"calendar_read","args":{}}""")!!.tool)
            .isEqualTo("calendar_read")
    }

    @Test
    fun `accepts function and arguments key variants`() {
        val c = ToolCallParser.parse("""{"function":"time.now","arguments":{}}""")
        assertThat(c).isNotNull()
        assertThat(c!!.tool).isEqualTo("time.now")
    }

    @Test
    fun `looksLikeBrokenToolCall true for unparseable tag, false for prose`() {
        assertThat(ToolCallParser.looksLikeBrokenToolCall("<tool_call>not json</tool_call>")).isTrue()
        assertThat(ToolCallParser.looksLikeBrokenToolCall("Here is your answer — no tools needed.")).isFalse()
    }
}
