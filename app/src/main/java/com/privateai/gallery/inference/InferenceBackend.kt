package com.privateai.gallery.inference

import kotlinx.coroutines.flow.Flow

interface InferenceBackend {
    /** Loads a model file into memory. Throws on OOM or corrupt file. */
    suspend fun load(modelPath: String, contextLength: Int)

    /** True if a model is currently loaded. */
    fun isLoaded(): Boolean

    /**
     * Streams generated tokens for the given fully-assembled prompt.
     * The flow ends when the model emits any of [stopMarkers] (the marker is
     * stripped from the last emission), when [params].maxTokens is reached, or
     * when the collecting coroutine is cancelled. [params] also carries the
     * sampling knobs (temperature, top-k, top-p, repeat penalty).
     */
    fun generate(
        prompt: String,
        params: GenerationParams = GenerationParams.DEFAULT,
        stopMarkers: List<String> = emptyList(),
    ): Flow<String>

    /** Releases native memory. Safe to call when not loaded. */
    suspend fun unload()

    /**
     * Discards any per-conversation state the backend holds (KV cache /
     * Conversation object) so the next [generate] starts with ZERO carried-over
     * context. Called when the active chat session changes — switching agents or
     * starting a new chat. Stateless backends (llama.cpp re-decodes the whole
     * prompt every call and clears its KV cache) can ignore this; the LiteRT-LM
     * backend uses it to drop its Conversation so a new chat never inherits the
     * previous one's history.
     */
    suspend fun resetSession() {}

    /**
     * Human-readable accelerator the loaded model is actually running on —
     * "GPU", "CPU", "CPU (llama.cpp)", or "" when nothing is loaded. LiteRT-LM
     * silently falls back from GPU to CPU for quants without a GPU kernel
     * (e.g. q8 .task), which tanks latency; surfacing this lets the user see it.
     */
    fun activeAccelerator(): String = ""
}
