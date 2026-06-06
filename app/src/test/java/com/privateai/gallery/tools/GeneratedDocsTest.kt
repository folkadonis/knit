package com.privateai.gallery.tools

import com.google.common.truth.Truth.assertThat
import kotlinx.serialization.json.buildJsonObject
import kotlin.test.Test

class GeneratedDocsTest {

    private val sampleTools = listOf(
        Tool(
            name = "web_search", description = "Search the web", example = "",
            execute = { buildJsonObject {} },
            schema = ToolSchema(listOf(
                ArgSpec("query", ArgType.STRING, required = true),
                ArgSpec("time_range", ArgType.ENUM, enumValues = listOf("day", "month", "year")),
            )),
        ),
        Tool(
            name = "time.now", description = "Current time", example = "",
            execute = { buildJsonObject {} },
            // no schema -> excluded from generated docs
        ),
    )

    @Test
    fun `generated docs include schema'd tools only and compact is shorter`() {
        val verbose = generateToolDocs(sampleTools, compact = false)
        val compact = generateToolDocs(sampleTools, compact = true)
        assertThat(verbose).contains("web_search")
        assertThat(verbose).doesNotContain("time.now")   // no schema -> not generated
        assertThat(compact).contains("web_search(")
        assertThat(compact.length).isLessThan(verbose.length)
    }
}
