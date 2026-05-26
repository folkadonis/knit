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
     * stripped from the last emission) or when [maxTokens] is reached, or when
     * the collecting coroutine is cancelled.
     */
    fun generate(
        prompt: String,
        maxTokens: Int = Int.MAX_VALUE,
        stopMarkers: List<String> = emptyList(),
    ): Flow<String>

    /** Releases native memory. Safe to call when not loaded. */
    suspend fun unload()
}
