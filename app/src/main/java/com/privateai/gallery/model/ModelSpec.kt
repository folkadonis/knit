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
    @SerialName("hf_repo") val hfRepo: String = "",
    @SerialName("model_lib") val modelLib: String = "",
    // "gguf" → llama.cpp (CPU + KleidiAI). "task" → LiteRT-LM (GPU on Mali/Adreno).
    val format: String = "gguf",
    // Vision-language model — enables the image-attach button + LiteRT-LM
    // vision backend. Only meaningful for format="task".
    val vision: Boolean = false,
)

@Serializable
internal data class CatalogRoot(val models: List<ModelSpec>)
