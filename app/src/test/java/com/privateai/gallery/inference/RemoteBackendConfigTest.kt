package com.privateai.gallery.inference

import com.google.common.truth.Truth.assertThat
import kotlin.test.Test

class RemoteBackendConfigTest {

    @Test
    fun `private-LAN http addresses are accepted`() {
        listOf(
            "http://192.168.1.42:11434",
            "http://10.0.0.5:11434",
            "http://172.16.3.9:11434",
            "http://localhost:11434",
            "http://127.0.0.1:11434",
        ).forEach { assertThat(RemoteBackendConfig.validateUrl(it)).isNull() }
    }

    @Test
    fun `https is always accepted`() {
        assertThat(RemoteBackendConfig.validateUrl("https://ollama.example.com")).isNull()
    }

    @Test
    fun `public http is rejected`() {
        assertThat(RemoteBackendConfig.validateUrl("http://example.com:11434")).isNotNull()
        // A public IP outside private ranges is not LAN.
        assertThat(RemoteBackendConfig.validateUrl("http://8.8.8.8:11434")).isNotNull()
        // 172.32 is outside the 172.16–31 private block.
        assertThat(RemoteBackendConfig.validateUrl("http://172.32.0.1:11434")).isNotNull()
    }

    @Test
    fun `blank and malformed are rejected`() {
        assertThat(RemoteBackendConfig.validateUrl("")).isNotNull()
        assertThat(RemoteBackendConfig.validateUrl("ftp://192.168.1.1")).isNotNull()
    }
}
