package com.privateai.gallery.inference

import android.llama.cpp.LLamaAndroid
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.onCompletion
import kotlinx.coroutines.flow.take
import kotlinx.coroutines.flow.transformWhile
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Native llama.cpp inference backend.
 *
 * Delegates to the vendored [LLamaAndroid] JNI wrapper (module `:llama`,
 * native lib `llama-android`). That wrapper runs all native calls on a single
 * dedicated thread and manages the model/context/batch/sampler handles.
 *
 * The wrapper does not apply a chat template and does not stop at special
 * tokens, so it streams family markers like "<|im_end|>" or "<|eot_id|>" as
 * plain text. The caller passes the family's [stopMarkers] to [generate], and
 * we halt + strip on the first one. Returning false from transformWhile also
 * cancels the native loop early; [maxTokens] is a hard upper bound.
 */
@Singleton
class LlamaCppBackend @Inject constructor() : InferenceBackend {
    private val engine = LLamaAndroid.instance()

    @Volatile
    private var loaded = false

    override suspend fun load(modelPath: String, contextLength: Int) {
        engine.load(modelPath, contextLength)
        loaded = true
    }

    override fun isLoaded(): Boolean = loaded

    override fun activeAccelerator(): String = if (loaded) "CPU (llama.cpp)" else ""

    override suspend fun resetSession() {
        // The engine keeps its KV cache across turns for prefix reuse (only the
        // changed prompt suffix is re-decoded). On a session switch, wipe it so
        // a new chat starts from a clean context — mirrors LiteRT's behaviour.
        if (loaded) engine.clearKv()
    }

    override fun generate(prompt: String, params: GenerationParams, stopMarkers: List<String>): Flow<String> {
        val acc = StringBuilder()
        var emitted = 0
        var hitStop = false
        return engine.send(
            message = prompt,
            temperature = params.temperature,
            topK = params.topK,
            topP = params.topP,
            repeatPenalty = params.repeatPenalty,
            maxTokens = params.maxTokens,
        )
            .take(params.maxTokens)
            .transformWhile { token ->
                acc.append(token)
                val text = acc.toString()
                val cut = stopMarkers.mapNotNull { m -> text.indexOf(m).takeIf { it >= 0 } }.minOrNull()
                if (cut != null) {
                    if (cut > emitted) emit(text.substring(emitted, cut))
                    emitted = cut
                    hitStop = true
                    false // stop generating: model reached its turn end
                } else {
                    // Hold back a trailing fragment that could be the start of a
                    // stop marker, so partial markers never flash in the UI.
                    val safe = text.length - longestPartialStopSuffix(text, stopMarkers)
                    if (safe > emitted) {
                        emit(text.substring(emitted, safe))
                        emitted = safe
                    }
                    true
                }
            }
            .onCompletion {
                // Generation ended at the token cap (no stop marker seen): flush
                // whatever clean text we were holding back.
                if (!hitStop && acc.length > emitted) emit(acc.substring(emitted))
            }
    }

    override suspend fun unload() {
        if (loaded) {
            engine.unload()
            loaded = false
        }
    }

    /** Longest suffix of [text] that is a prefix of any stop marker (0 if none). */
    private fun longestPartialStopSuffix(text: String, markers: List<String>): Int {
        var max = 0
        for (marker in markers) {
            val limit = minOf(marker.length - 1, text.length)
            for (k in limit downTo 1) {
                if (text.regionMatches(text.length - k, marker, 0, k)) {
                    if (k > max) max = k
                    break
                }
            }
        }
        return max
    }
}
