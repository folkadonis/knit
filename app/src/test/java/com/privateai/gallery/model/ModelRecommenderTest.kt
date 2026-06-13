package com.privateai.gallery.model

import com.google.common.truth.Truth.assertThat
import kotlin.test.Test

class ModelRecommenderTest {
    private val catalog = listOf(
        spec("tiny", paramsB = 1.0, minRam = 4.0),
        spec("mid", paramsB = 3.0, minRam = 6.0),
        spec("big", paramsB = 7.0, minRam = 8.0),
    )

    private fun spec(id: String, paramsB: Double, minRam: Double) = ModelSpec(
        modelId = id, displayName = id, family = "x", parametersB = paramsB,
        quantization = "Q4_K_M", downloadUrl = "u", fileSizeBytes = 1, contextLength = 4096,
        checksumSha256 = "c", minRamGb = minRam, license = "Apache-2.0",
    )

    @Test fun `picks largest model that fits 8gb device`() {
        assertThat(ModelRecommender.recommend(catalog, totalRamBytes = 8L * 1_000_000_000).modelId)
            .isEqualTo("big")
    }

    @Test fun `picks mid model on 6gb device`() {
        assertThat(ModelRecommender.recommend(catalog, totalRamBytes = 6L * 1_000_000_000).modelId)
            .isEqualTo("mid")
    }

    @Test fun `picks tiny model on 4gb device`() {
        assertThat(ModelRecommender.recommend(catalog, totalRamBytes = 4L * 1_000_000_000).modelId)
            .isEqualTo("tiny")
    }

    @Test fun `falls back to smallest when device is below all minimums`() {
        assertThat(ModelRecommender.recommend(catalog, totalRamBytes = 2L * 1_000_000_000).modelId)
            .isEqualTo("tiny")
    }
}
