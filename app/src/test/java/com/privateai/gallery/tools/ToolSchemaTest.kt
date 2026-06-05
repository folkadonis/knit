package com.privateai.gallery.tools

import com.google.common.truth.Truth.assertThat
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.int
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.double
import kotlinx.serialization.json.jsonPrimitive
import kotlin.test.Test

class ToolSchemaTest {

    private fun ok(r: CoerceResult): JsonObject =
        (r as CoerceResult.Ok).args

    @Test
    fun `coerces a whole-number float string to int`() {
        // Models sometimes emit "365.0" where an int is expected (e.g. SMS days).
        val schema = ToolSchema(listOf(ArgSpec("days", ArgType.INT)))
        val args = ok(schema.validateAndCoerce(buildJsonObject { put("days", JsonPrimitive("365.0")) }))
        assertThat(args["days"]!!.jsonPrimitive.int).isEqualTo(365)
    }

    @Test
    fun `rejects a non-whole float where int is required`() {
        val schema = ToolSchema(listOf(ArgSpec("days", ArgType.INT)))
        val r = schema.validateAndCoerce(buildJsonObject { put("days", JsonPrimitive("365.7")) })
        assertThat(r).isInstanceOf(CoerceResult.Invalid::class.java)
    }

    @Test
    fun `coerces string-typed numbers and bools to typed json`() {
        val schema = ToolSchema(listOf(
            ArgSpec("days", ArgType.INT, required = true),
            ArgSpec("ratio", ArgType.NUMBER),
            ArgSpec("flag", ArgType.BOOL),
            ArgSpec("name", ArgType.STRING),
        ))
        val raw = buildJsonObject {
            put("days", JsonPrimitive("365"))   // string -> int
            put("ratio", JsonPrimitive("12.5"))  // string -> number
            put("flag", JsonPrimitive("true"))   // string -> bool
            put("name", JsonPrimitive("Folk"))
        }
        val args = ok(schema.validateAndCoerce(raw))
        assertThat(args["days"]!!.jsonPrimitive.int).isEqualTo(365)
        assertThat(args["ratio"]!!.jsonPrimitive.double).isEqualTo(12.5)
        assertThat(args["flag"]!!.jsonPrimitive.boolean).isTrue()
        assertThat(args["name"]!!.jsonPrimitive.content).isEqualTo("Folk")
    }

    @Test
    fun `passes through unknown keys unchanged`() {
        val schema = ToolSchema(listOf(ArgSpec("a", ArgType.STRING)))
        val raw = buildJsonObject {
            put("a", JsonPrimitive("x"))
            put("extra", JsonPrimitive("keep me"))
        }
        val args = ok(schema.validateAndCoerce(raw))
        assertThat(args["extra"]!!.jsonPrimitive.content).isEqualTo("keep me")
    }

    @Test
    fun `array flex turns single and comma strings into arrays`() {
        val schema = ToolSchema(listOf(ArgSpec("ids", ArgType.STRING_ARRAY)))
        val single = ok(schema.validateAndCoerce(buildJsonObject { put("ids", JsonPrimitive("a")) }))
        assertThat((single["ids"] as kotlinx.serialization.json.JsonArray).map { it.jsonPrimitive.content })
            .containsExactly("a")
        val csv = ok(schema.validateAndCoerce(buildJsonObject { put("ids", JsonPrimitive("a, b ,c")) }))
        assertThat((csv["ids"] as kotlinx.serialization.json.JsonArray).map { it.jsonPrimitive.content })
            .containsExactly("a", "b", "c").inOrder()
    }

    @Test
    fun `alias key maps to canonical name`() {
        val schema = ToolSchema(listOf(
            ArgSpec("ids", ArgType.STRING_ARRAY, aliases = listOf("id"))
        ))
        val args = ok(schema.validateAndCoerce(buildJsonObject { put("id", JsonPrimitive("x")) }))
        assertThat(args.containsKey("id")).isFalse()
        assertThat((args["ids"] as kotlinx.serialization.json.JsonArray).map { it.jsonPrimitive.content })
            .containsExactly("x")
    }

    @Test
    fun `default fills an omitted optional`() {
        val schema = ToolSchema(listOf(
            ArgSpec("days", ArgType.INT, default = JsonPrimitive(365))
        ))
        val args = ok(schema.validateAndCoerce(buildJsonObject { }))
        assertThat(args["days"]!!.jsonPrimitive.int).isEqualTo(365)
    }

    @Test
    fun `enum accepts a valid value case-insensitively and rejects others`() {
        val schema = ToolSchema(listOf(
            ArgSpec("priority", ArgType.ENUM, enumValues = listOf("high", "low", "none"))
        ))
        val good = schema.validateAndCoerce(buildJsonObject { put("priority", JsonPrimitive("HIGH")) })
        assertThat((good as CoerceResult.Ok).args["priority"]!!.jsonPrimitive.content).isEqualTo("high")
        val bad = schema.validateAndCoerce(buildJsonObject { put("priority", JsonPrimitive("urgent")) })
        assertThat(bad).isInstanceOf(CoerceResult.Invalid::class.java)
    }

    @Test
    fun `missing required arg yields Invalid with a clear problem`() {
        val schema = ToolSchema(listOf(ArgSpec("body", ArgType.STRING, required = true)))
        val r = schema.validateAndCoerce(buildJsonObject { })
        assertThat(r).isInstanceOf(CoerceResult.Invalid::class.java)
        assertThat((r as CoerceResult.Invalid).problems).contains("missing required 'body'")
    }

    @Test
    fun `invalidArgsError builds a machine-actionable object`() {
        val schema = ToolSchema(listOf(
            ArgSpec("to", ArgType.STRING, required = true, description = "email"),
            ArgSpec("body", ArgType.STRING, required = true),
        ))
        val err = invalidArgsError("gmail.create_draft", listOf("missing required 'body'"), schema)
        assertThat(err["error"]!!.jsonPrimitive.content).isEqualTo("invalid_args")
        assertThat(err["tool"]!!.jsonPrimitive.content).isEqualTo("gmail.create_draft")
        val problems = (err["problems"] as kotlinx.serialization.json.JsonArray).map { it.jsonPrimitive.content }
        assertThat(problems).contains("missing required 'body'")
        // expected lists every declared arg
        val expected = err["expected"] as JsonObject
        assertThat(expected.keys).containsExactly("to", "body")
    }

    @Test
    fun `toPromptDoc verbose lists params and compact is a one-liner`() {
        val schema = ToolSchema(listOf(
            ArgSpec("priority", ArgType.ENUM, required = true, enumValues = listOf("high", "low", "none")),
            ArgSpec("ids", ArgType.STRING_ARRAY, description = "message ids"),
        ))
        val verbose = schema.toPromptDoc("gmail.set_priority", "Label messages by priority", compact = false)
        assertThat(verbose).contains("gmail.set_priority")
        assertThat(verbose).contains("priority")
        assertThat(verbose).contains("high/low/none")

        val compact = schema.toPromptDoc("gmail.set_priority", "Label messages by priority", compact = true)
        // compact: single line, no newlines inside, much shorter than verbose
        assertThat(compact.trim().lines()).hasSize(1)
        assertThat(compact).contains("gmail.set_priority(")
        assertThat(compact.length).isLessThan(verbose.length)
    }
}
