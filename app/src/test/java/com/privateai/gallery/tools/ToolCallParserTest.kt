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
}
