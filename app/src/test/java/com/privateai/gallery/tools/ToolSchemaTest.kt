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
}
