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

/**
 * Golden-scenario eval harness for the reliability layer. Each scenario drives a
 * known model behaviour through the runtime with a stub backend and asserts both
 * the outcome AND that the right safeguard fired (via ReliabilityTelemetry) — so
 * "is it reliable?" is a measured signal, not a vibe. Runs in CI, no device.
 */
class ReliabilityEvalTest {

    private class StubBackend(responses: List<String>) : InferenceBackend {
        private val queue = ArrayDeque(responses)
        override suspend fun load(modelPath: String, contextLength: Int) {}
        override fun isLoaded() = true
        override fun generate(prompt: String, params: GenerationParams, stopMarkers: List<String>): Flow<String> =
            flowOf(if (queue.isNotEmpty()) queue.removeFirst() else "")
        override suspend fun unload() {}
    }

    private class FixedRegistry(private val result: JsonObject) : ToolRegistry {
        override suspend fun dispatch(name: String, args: JsonObject): JsonObject = result
    }

    private val template = ChatTemplates.forFamily("qwen")
    private val sink: (String) -> Unit = {}

    @Test fun `malformed tool-call JSON increments llmRetries`() = runTest {
        val tel = ReliabilityTelemetry()
        val backend = StubBackend(listOf("{\"tool\":", "Done."))
        val rt = ReliabilityRuntime(backend, FixedRegistry(buildJsonObject {}), tel)
        rt.run(template, "sys", emptyList(), "hi", usesTools = true, GenerationParams.DEFAULT, 4096, sink)
        assertThat(tel.llmRetries.get()).isEqualTo(1)
    }

    @Test fun `repeated identical call increments dedupBreaks`() = runTest {
        val tel = ReliabilityTelemetry()
        val backend = StubBackend(listOf(
            """{"tool":"time.now","args":{}}""",
            """{"tool":"time.now","args":{}}""",
            "Final.",
        ))
        val rt = ReliabilityRuntime(backend, FixedRegistry(buildJsonObject { put("now", JsonPrimitive("12")) }), tel)
        rt.run(template, "sys", emptyList(), "time?", usesTools = true, GenerationParams.DEFAULT, 4096, sink)
        assertThat(tel.dedupBreaks.get()).isEqualTo(1)
    }

    @Test fun `fabricated number increments groundingRegens`() = runTest {
        val tel = ReliabilityTelemetry()
        val txns = buildJsonObject {
            put("transaction_count", JsonPrimitive(2)); put("total_spent", JsonPrimitive(5000))
        }
        val backend = StubBackend(listOf("You spent ₹9999.", "You spent ₹5000."))
        val rt = ReliabilityRuntime(backend, FixedRegistry(txns), tel)
        rt.runPlaybook(
            AgentPlaybooks.forAgent("seed-money-coach")!!,
            template, "sys", emptyList(), "spending", GenerationParams.DEFAULT, 4096, sink,
        )
        assertThat(tel.groundingRegens.get()).isEqualTo(1)
        assertThat(tel.playbookRuns.get()).isEqualTo(1)
    }

    @Test fun `oversized history increments contextTrims`() = runTest {
        val tel = ReliabilityTelemetry()
        val backend = StubBackend(listOf("ok"))
        val rt = ReliabilityRuntime(backend, FixedRegistry(buildJsonObject {}), tel)
        val big = (1..40).map { "user" to "x".repeat(300) + " #$it" }
        rt.run(template, "sys", big, "hi", usesTools = false, GenerationParams.DEFAULT, contextTokens = 512, sink)
        assertThat(tel.contextTrims.get()).isAtLeast(1)
    }

    @Test fun `clean tool call fires no safeguards`() = runTest {
        val tel = ReliabilityTelemetry()
        val backend = StubBackend(listOf("""{"tool":"time.now","args":{}}""", "It is noon."))
        val rt = ReliabilityRuntime(backend, FixedRegistry(buildJsonObject { put("now", JsonPrimitive("12")) }), tel)
        val out = rt.run(template, "sys", emptyList(), "time?", usesTools = true, GenerationParams.DEFAULT, 4096, sink)
        assertThat(out).isEqualTo("It is noon.")
        assertThat(tel.llmRetries.get()).isEqualTo(0)
        assertThat(tel.dedupBreaks.get()).isEqualTo(0)
        assertThat(tel.groundingRegens.get()).isEqualTo(0)
    }
}
