package com.privateai.gallery.model

import com.google.common.truth.Truth.assertThat
import kotlin.test.Test

class ModelCatalogTest {
    private val sampleJson = """
        {
          "models": [
            {
              "model_id": "qwen2.5-1.5b-instruct-q4_k_m",
              "display_name": "Qwen2.5 1.5B Instruct",
              "family": "qwen",
              "parameters_b": 1.5,
              "quantization": "Q4_K_M",
              "download_url": "https://example.com/qwen.gguf",
              "file_size_bytes": 1073741824,
              "context_length": 32768,
              "checksum_sha256": "abc123",
              "min_ram_gb": 4.0,
              "license": "Apache-2.0"
            }
          ]
        }
    """.trimIndent()

    @Test
    fun `parses catalog json into model specs`() {
        val catalog = ModelCatalog.parse(sampleJson)
        assertThat(catalog).hasSize(1)
        val spec = catalog.first()
        assertThat(spec.modelId).isEqualTo("qwen2.5-1.5b-instruct-q4_k_m")
        assertThat(spec.parametersB).isEqualTo(1.5)
        assertThat(spec.minRamGb).isEqualTo(4.0)
        assertThat(spec.license).isEqualTo("Apache-2.0")
    }
}
