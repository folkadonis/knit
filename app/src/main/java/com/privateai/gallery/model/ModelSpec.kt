package com.privateai.gallery.model

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
data class ModelSpec(
    @SerialName("model_id") val modelId: String,
    @SerialName("display_name") val displayName: String,
    val family: String,
    @SerialName("parameters_b") val parametersB: Double,
    val quantization: String,
    @SerialName("download_url") val downloadUrl: String,
    @SerialName("file_size_bytes") val fileSizeBytes: Long,
    @SerialName("context_length") val contextLength: Int,
    @SerialName("checksum_sha256") val checksumSha256: String,
    @SerialName("min_ram_gb") val minRamGb: Double,
    val license: String,
)

@Serializable
internal data class CatalogRoot(val models: List<ModelSpec>)
