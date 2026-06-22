package com.privateai.gallery.tools

import com.google.common.truth.Truth.assertThat
import kotlin.test.Test

/** Pure-logic tests for the cross-app tool helpers (no Android context needed). */
class AppTargetToolsTest {

    @Test
    fun `resolveAppPackage maps known friendly names case-insensitively`() {
        assertThat(resolveAppPackage("whatsapp")).isEqualTo("com.whatsapp")
        assertThat(resolveAppPackage("  Telegram ")).isEqualTo("org.telegram.messenger")
        assertThat(resolveAppPackage("X")).isEqualTo("com.twitter.android")
    }

    @Test
    fun `resolveAppPackage accepts a literal package id`() {
        assertThat(resolveAppPackage("com.example.app")).isEqualTo("com.example.app")
    }

    @Test
    fun `resolveAppPackage rejects unknown names and junk`() {
        assertThat(resolveAppPackage("notarealapp")).isNull()
        assertThat(resolveAppPackage("two words")).isNull()
        assertThat(resolveAppPackage("")).isNull()
    }

    @Test
    fun `whatsAppUrl builds a number+text deep link, stripping non-digits`() {
        assertThat(whatsAppUrl("+1 (415) 555-2671", "see you at 5"))
            .isEqualTo("https://wa.me/14155552671?text=see%20you%20at%205")
    }

    @Test
    fun `whatsAppUrl with no number opens the contact picker`() {
        assertThat(whatsAppUrl("", "hi")).isEqualTo("https://wa.me/?text=hi")
    }

    @Test
    fun `whatsAppUrl with no text omits the query`() {
        assertThat(whatsAppUrl("14155552671", "")).isEqualTo("https://wa.me/14155552671")
    }
}
