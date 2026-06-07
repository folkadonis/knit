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

class PlaybookTest {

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
        val names = mutableListOf<String>()
        override suspend fun dispatch(name: String, args: JsonObject): JsonObject {
            calls++; names += name; return result
        }
    }

    private val template = ChatTemplates.forFamily("qwen")
    private val sink: (String) -> Unit = {}

    @Test fun `pipeline runs tool then render then llm deterministically`() = runTest {
        val backend = StubBackend(listOf("You spent a lot on coffee."))
        val reg = CountingRegistry(buildJsonObject { put("total_spent", JsonPrimitive(5000)) })
        val rt = ReliabilityRuntime(backend, reg)

        val pb = playbook {
            tool("sms.read_transactions", bind = "txns") { buildJsonObject { put("days", JsonPrimitive(365)) } }
            render(bind = "facts") { ctx -> "Spent ₹${ctx.obj("txns")?.get("total_spent")}" }
            llm { ctx -> "Using these facts, advise:\n${ctx.text("facts")}" }
        }

        val out = rt.runPlaybook(pb, template, "sys", emptyList(), "", GenerationParams.DEFAULT, 4096, sink)

        assertThat(reg.calls).isEqualTo(1)                 // tool ran exactly once, by the framework
        assertThat(reg.names).containsExactly("sms.read_transactions")
        assertThat(backend.generateCalls).isEqualTo(1)     // model called only for the LlmStep
        assertThat(out).isEqualTo("You spent a lot on coffee.")
    }

    @Test fun `branch finish short-circuits without calling the model`() = runTest {
        val backend = StubBackend(listOf("should not be used"))
        val reg = CountingRegistry(buildJsonObject { put("error", JsonPrimitive("Not signed in")) })
        val rt = ReliabilityRuntime(backend, reg)

        val pb = playbook {
            tool("gmail.list_unread", bind = "inbox")
            branch({ ctx -> ctx.hasError("inbox") }, then = {
                finish { "Connect Gmail in Settings, then ask again." }
            })
            llm { "Summarise the inbox." }
        }

        val out = rt.runPlaybook(pb, template, "sys", emptyList(), "", GenerationParams.DEFAULT, 4096, sink)

        assertThat(out).isEqualTo("Connect Gmail in Settings, then ask again.")
        assertThat(backend.generateCalls).isEqualTo(0)     // finished before any model call
    }

    @Test fun `money coach playbook grounds the analysis and regenerates on a fabricated number`() = runTest {
        val txns = buildJsonObject {
            put("window_days", JsonPrimitive(365))
            put("transaction_count", JsonPrimitive(3))
            put("total_spent", JsonPrimitive(5000))
            put("total_received", JsonPrimitive(0))
            put("net", JsonPrimitive(5000))
        }
        val backend = StubBackend(listOf(
            "You spent ₹9999 lavishly.",   // 9999 is not in the data → fabricated
            "You spent ₹5000.",            // regenerated, grounded
        ))
        val reg = CountingRegistry(txns)
        val rt = ReliabilityRuntime(backend, reg)
        val pb = AgentPlaybooks.forAgent("seed-money-coach")!!

        val out = rt.runPlaybook(
            pb, template, "sys", emptyList(), "analyse my spending",
            GenerationParams.DEFAULT, 4096, sink,
        )

        assertThat(reg.calls).isEqualTo(1)              // sms.read_transactions ran once
        assertThat(backend.generateCalls).isEqualTo(2)  // initial reply + one grounded regen
        assertThat(out).isEqualTo("You spent ₹5000.")
    }
}
