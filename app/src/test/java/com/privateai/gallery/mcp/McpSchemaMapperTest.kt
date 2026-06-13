package com.privateai.gallery.mcp

import com.google.common.truth.Truth.assertThat
import com.privateai.gallery.tools.ArgType
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlin.test.Test

class McpSchemaMapperTest {

    @Test
    fun `string property maps to STRING ArgType`() {
        val schema = buildJsonObject {
            put("type", "object")
            put("properties", buildJsonObject {
                put("name", buildJsonObject { put("type", "string") })
            })
        }
        val toolSchema = McpSchemaMapper.toToolSchema(schema)
        val arg = toolSchema.args.single { it.name == "name" }
        assertThat(arg.type).isEqualTo(ArgType.STRING)
        assertThat(arg.required).isFalse()
    }

    @Test
    fun `integer property maps to INT ArgType`() {
        val schema = buildJsonObject {
            put("type", "object")
            put("properties", buildJsonObject {
                put("count", buildJsonObject { put("type", "integer") })
            })
        }
        val toolSchema = McpSchemaMapper.toToolSchema(schema)
        val arg = toolSchema.args.single { it.name == "count" }
        assertThat(arg.type).isEqualTo(ArgType.INT)
    }

    @Test
    fun `number property maps to NUMBER ArgType`() {
        val schema = buildJsonObject {
            put("type", "object")
            put("properties", buildJsonObject {
                put("amount", buildJsonObject { put("type", "number") })
            })
        }
        val toolSchema = McpSchemaMapper.toToolSchema(schema)
        val arg = toolSchema.args.single { it.name == "amount" }
        assertThat(arg.type).isEqualTo(ArgType.NUMBER)
    }

    @Test
    fun `boolean property maps to BOOL ArgType`() {
        val schema = buildJsonObject {
            put("type", "object")
            put("properties", buildJsonObject {
                put("enabled", buildJsonObject { put("type", "boolean") })
            })
        }
        val toolSchema = McpSchemaMapper.toToolSchema(schema)
        val arg = toolSchema.args.single { it.name == "enabled" }
        assertThat(arg.type).isEqualTo(ArgType.BOOL)
    }

    @Test
    fun `array property maps to STRING_ARRAY ArgType`() {
        val schema = buildJsonObject {
            put("type", "object")
            put("properties", buildJsonObject {
                put("tags", buildJsonObject { put("type", "array") })
            })
        }
        val toolSchema = McpSchemaMapper.toToolSchema(schema)
        val arg = toolSchema.args.single { it.name == "tags" }
        assertThat(arg.type).isEqualTo(ArgType.STRING_ARRAY)
    }

    @Test
    fun `enum property maps to ENUM ArgType with values`() {
        val schema = buildJsonObject {
            put("type", "object")
            put("properties", buildJsonObject {
                put("color", buildJsonObject {
                    put("type", "string")
                    put("enum", JsonArray(listOf(
                        JsonPrimitive("red"),
                        JsonPrimitive("green"),
                        JsonPrimitive("blue"),
                    )))
                })
            })
        }
        val toolSchema = McpSchemaMapper.toToolSchema(schema)
        val arg = toolSchema.args.single { it.name == "color" }
        assertThat(arg.type).isEqualTo(ArgType.ENUM)
        assertThat(arg.enumValues).containsExactly("red", "green", "blue").inOrder()
    }

    @Test
    fun `unknown type maps to STRING`() {
        val schema = buildJsonObject {
            put("type", "object")
            put("properties", buildJsonObject {
                put("mystery", buildJsonObject { put("type", "object") })
            })
        }
        val toolSchema = McpSchemaMapper.toToolSchema(schema)
        val arg = toolSchema.args.single { it.name == "mystery" }
        assertThat(arg.type).isEqualTo(ArgType.STRING)
    }

    @Test
    fun `missing type maps to STRING`() {
        val schema = buildJsonObject {
            put("type", "object")
            put("properties", buildJsonObject {
                put("whatever", buildJsonObject { put("description", "no type here") })
            })
        }
        val toolSchema = McpSchemaMapper.toToolSchema(schema)
        val arg = toolSchema.args.single { it.name == "whatever" }
        assertThat(arg.type).isEqualTo(ArgType.STRING)
    }

    @Test
    fun `required array marks args as required`() {
        val schema = buildJsonObject {
            put("type", "object")
            put("properties", buildJsonObject {
                put("query", buildJsonObject { put("type", "string") })
                put("limit", buildJsonObject { put("type", "integer") })
            })
            put("required", JsonArray(listOf(JsonPrimitive("query"))))
        }
        val toolSchema = McpSchemaMapper.toToolSchema(schema)
        val queryArg = toolSchema.args.single { it.name == "query" }
        val limitArg = toolSchema.args.single { it.name == "limit" }
        assertThat(queryArg.required).isTrue()
        assertThat(limitArg.required).isFalse()
    }

    @Test
    fun `description is preserved from property`() {
        val schema = buildJsonObject {
            put("type", "object")
            put("properties", buildJsonObject {
                put("query", buildJsonObject {
                    put("type", "string")
                    put("description", "The search query")
                })
            })
        }
        val toolSchema = McpSchemaMapper.toToolSchema(schema)
        val arg = toolSchema.args.single { it.name == "query" }
        assertThat(arg.description).isEqualTo("The search query")
    }

    @Test
    fun `schema with no properties returns empty ToolSchema`() {
        val schema = buildJsonObject {
            put("type", "object")
        }
        val toolSchema = McpSchemaMapper.toToolSchema(schema)
        assertThat(toolSchema.args).isEmpty()
    }

    @Test
    fun `full mixed schema maps correctly`() {
        val schema = buildJsonObject {
            put("type", "object")
            put("properties", buildJsonObject {
                put("query", buildJsonObject {
                    put("type", "string")
                    put("description", "Search term")
                })
                put("max_results", buildJsonObject {
                    put("type", "integer")
                    put("description", "Max number of results")
                })
                put("include_score", buildJsonObject {
                    put("type", "boolean")
                })
                put("format", buildJsonObject {
                    put("type", "string")
                    put("enum", JsonArray(listOf(JsonPrimitive("json"), JsonPrimitive("text"))))
                })
                put("tags", buildJsonObject {
                    put("type", "array")
                })
            })
            put("required", JsonArray(listOf(JsonPrimitive("query"), JsonPrimitive("format"))))
        }
        val toolSchema = McpSchemaMapper.toToolSchema(schema)
        assertThat(toolSchema.args).hasSize(5)

        val byName = toolSchema.args.associateBy { it.name }
        assertThat(byName["query"]!!.type).isEqualTo(ArgType.STRING)
        assertThat(byName["query"]!!.required).isTrue()
        assertThat(byName["query"]!!.description).isEqualTo("Search term")

        assertThat(byName["max_results"]!!.type).isEqualTo(ArgType.INT)
        assertThat(byName["max_results"]!!.required).isFalse()

        assertThat(byName["include_score"]!!.type).isEqualTo(ArgType.BOOL)

        assertThat(byName["format"]!!.type).isEqualTo(ArgType.ENUM)
        assertThat(byName["format"]!!.required).isTrue()
        assertThat(byName["format"]!!.enumValues).containsExactly("json", "text").inOrder()

        assertThat(byName["tags"]!!.type).isEqualTo(ArgType.STRING_ARRAY)
    }
}
