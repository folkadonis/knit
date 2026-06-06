package com.privateai.gallery.inference

import com.google.common.truth.Truth.assertThat
import com.privateai.gallery.tools.ToolRegistry
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlin.test.Test

class ReliabilityRuntimeTest {

    /** Emits one scripted response per generate() call, in order. */
    private class StubBackend(responses: List<String>) : InferenceBackend {
        private val queue = ArrayDeque(responses)
        var generateCalls = 0
        override suspend fun load(modelPath: String, contextLength: Int) {}
        override fun isLoaded() = true
        override fun generate(prompt: String, params: GenerationParams, stopMarkers: List<String>): Flow<String> {
            generateCalls++
            return flowOf(if (queue.isNotEmpty()) queue.removeFirst() else "")
        }
        override suspend fun unload() {}
    }

    private class CountingRegistry(private val result: JsonObject) : ToolRegistry {
        var calls = 0
        override suspend fun dispatch(name: String, args: JsonObject): JsonObject {
            calls++
            return result
        }
    }

    private val template = ChatTemplates.forFamily("qwen")
    private val sink: (String) -> Unit = {}

    @Test fun `non-tool turn returns the generated text`() = runTest {
        val backend = StubBackend(listOf("Hello there"))
        val rt = ReliabilityRuntime(backend, CountingRegistry(buildJsonObject {}))
        val out = rt.run(
            template, "sys", emptyList(), "hi", usesTools = false,
            GenerationParams.DEFAULT, 4096, sink,
        )
        assertThat(out).isEqualTo("Hello there")
        assertThat(backend.generateCalls).isEqualTo(1)
    }

    @Test fun `tool call is dispatched then final reply returned`() = runTest {
        val backend = StubBackend(listOf("""{"tool":"time.now","args":{}}""", "It is noon."))
        val reg = CountingRegistry(buildJsonObject { put("now", JsonPrimitive("12:00")) })
        val rt = ReliabilityRuntime(backend, reg)
        val out = rt.run(
            template, "sys", emptyList(), "what time is it", usesTools = true,
            GenerationParams.DEFAULT, 4096, sink,
        )
        assertThat(reg.calls).isEqualTo(1)
        assertThat(out).isEqualTo("It is noon.")
    }

    @Test fun `repeated identical call is not re-dispatched and a final reply is forced`() = runTest {
        val backend = StubBackend(listOf(
            """{"tool":"time.now","args":{}}""",   // first call -> dispatched
            """{"tool":"time.now","args":{}}""",   // identical repeat -> dedup
            "Final answer.",                        // forced plain reply
        ))
        val reg = CountingRegistry(buildJsonObject { put("now", JsonPrimitive("12:00")) })
        val rt = ReliabilityRuntime(backend, reg)
        val out = rt.run(
            template, "sys", emptyList(), "time?", usesTools = true,
            GenerationParams.DEFAULT, 4096, sink,
        )
        assertThat(reg.calls).isEqualTo(1)        // dispatched only once despite the repeat
        assertThat(out).isEqualTo("Final answer.")
    }
}
