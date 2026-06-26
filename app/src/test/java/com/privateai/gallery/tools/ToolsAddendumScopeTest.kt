package com.privateai.gallery.tools

import com.google.common.truth.Truth.assertThat
import kotlin.test.Test

class ToolsAddendumScopeTest {

    @Test
    fun `empty scope returns the full cheat-sheet`() {
        val full = toolsAddendum(emptyList())
        // A sampling of tools from across categories must all be present.
        listOf("web_fetch", "calculator", "whatsapp.send", "gmail.list_unread", "calendar_add")
            .forEach { assertThat(full).contains(it) }
        assertThat(full).isEqualTo(ON_DEVICE_TOOLS_ADDENDUM)
    }

    @Test
    fun `scoped addendum includes only the requested categories`() {
        val scoped = toolsAddendum(listOf("comms", "apps"))
        assertThat(scoped).contains("whatsapp.send")   // apps
        assertThat(scoped).contains("send_sms")        // comms
        assertThat(scoped).doesNotContain("gmail.list_unread")
        assertThat(scoped).doesNotContain("arxiv_search")
        assertThat(scoped).doesNotContain("calculator")
    }

    @Test
    fun `scoping shrinks the prefilled block substantially`() {
        val full = toolsAddendum(emptyList())
        val scoped = toolsAddendum(listOf("comms", "apps"))
        assertThat(scoped.length).isLessThan(full.length / 2)
    }

    @Test
    fun `the format instruction is always present even when scope matches nothing`() {
        val none = toolsAddendum(listOf("totally-unknown-key"))
        assertThat(none).contains("""{"tool":"<name>","args":{...}}""")
        assertThat(none).doesNotContain("web_fetch")
    }

    @Test
    fun `scope keys are case and whitespace insensitive`() {
        val scoped = toolsAddendum(listOf("  Apps  "))
        assertThat(scoped).contains("app.open")
    }
}
