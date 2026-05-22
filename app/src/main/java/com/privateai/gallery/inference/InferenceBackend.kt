package com.privateai.gallery.inference

import kotlinx.coroutines.flow.Flow

interface InferenceBackend {
    /** Loads a model file into memory. Throws on OOM or corrupt file. */
    suspend fun load(modelPath: String, contextLength: Int)

    /** True if a model is currently loaded. */
    fun isLoaded(): Boolean

    /** Streams generated tokens for the given fully-assembled prompt.
     *  Cancelling the collecting coroutine stops generation. */
    fun generate(prompt: String, maxTokens: Int = 512): Flow<String>

    /** Releases native memory. Safe to call when not loaded. */
    suspend fun unload()
}
