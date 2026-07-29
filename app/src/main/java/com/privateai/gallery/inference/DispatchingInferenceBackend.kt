package com.privateai.gallery.inference

import kotlinx.coroutines.flow.Flow
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Routes load/generate/unload to the right backend based on the loaded
 * model's format.
 *
 * The ViewModel calls [setFormat] before [load] with the catalog's `format`.
 * "gguf" → llama.cpp (CPU + KleidiAI). "task" / "litertlm" → LiteRT-LM
 * (GPU on Mali/Adreno). The rest of the app stays format-agnostic.
 */
@Singleton
class DispatchingInferenceBackend @Inject constructor(
    private val llamaCpp: LlamaCppBackend,
    private val liteRtLm: LiteRtLmBackend,
    private val remote: RemoteInferenceBackend,
) : InferenceBackend {

    @Volatile private var active: InferenceBackend = llamaCpp
    @Volatile private var pendingFormat: String = "gguf"

    fun setFormat(format: String) {
        pendingFormat = format.lowercase()
    }

    /** Set before [load] for vision-capable models — enables the LiteRT-LM
     *  vision backend so images can be attached. */
    fun setVision(enabled: Boolean) {
        liteRtLm.visionEnabled = enabled
    }

    /** True if the active model can take an image (a loaded LiteRT-LM VLM). */
    fun supportsImages(): Boolean = active === liteRtLm && liteRtLm.visionEnabled

    /** Queue an image for the next message (consumed once). */
    fun setPendingImage(bytes: ByteArray?) {
        liteRtLm.pendingImage = bytes
    }

    override suspend fun load(modelPath: String, contextLength: Int) {
        val target: InferenceBackend = when (pendingFormat) {
            "task", "litertlm" -> liteRtLm
            "remote" -> remote
            else -> llamaCpp
        }
        // Release the previous engine's native memory before allocating the new one.
        if (target !== active && active.isLoaded()) active.unload()
        active = target
        active.load(modelPath, contextLength)
    }

    override fun isLoaded(): Boolean = active.isLoaded()

    override fun generate(
        prompt: String,
        params: GenerationParams,
        stopMarkers: List<String>,
    ): Flow<String> = active.generate(prompt, params, stopMarkers)

    override suspend fun resetSession() {
        active.resetSession()
    }

    override fun activeAccelerator(): String = active.activeAccelerator()

    override suspend fun unload() {
        active.unload()
    }
}
