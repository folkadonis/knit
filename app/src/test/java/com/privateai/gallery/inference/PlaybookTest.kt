package com.privateai.gallery.inference

import com.google.common.truth.Truth.assertThat
import com.privateai.gallery.tools.ToolRegistry
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonArray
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

    private class RecordingRegistry : ToolRegistry {
        val calls = mutableListOf<Pair<String, JsonObject>>()
        override suspend fun dispatch(name: String, args: JsonObject): JsonObject {
            calls += name to args
            return buildJsonObject { put("ok", JsonPrimitive(true)) }
        }
    }

    private class ScriptedRegistry(private val results: Map<String, JsonObject>) : ToolRegistry {
        val calls = mutableListOf<Pair<String, JsonObject>>()
        override suspend fun dispatch(name: String, args: JsonObject): JsonObject {
            calls += name to args
            return results[name] ?: buildJsonObject { put("ok", JsonPrimitive(true)) }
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

    @Test fun `llmJson decision drives batch set_priority and per-draft create_draft`() = runTest {
        val backend = StubBackend(listOf(
            """{"high":["a","b"],"low":["c"],"drafts":[{"id":"a","body":"Hi A"},{"id":"b","body":"Hi B"}]}""",
            "Triaged your inbox.",
        ))
        val reg = RecordingRegistry()
        val rt = ReliabilityRuntime(backend, reg)
        val pb = playbook {
            llmJson("plan") { "classify the inbox" }
            tool("gmail.set_priority", "hi") { ctx ->
                buildJsonObject {
                    put("priority", JsonPrimitive("high"))
                    put("ids", JsonArray(ctx.strList("plan", "high").map { JsonPrimitive(it) }))
                }
            }
            forEach({ it.arr("plan", "drafts") }) { draft ->
                tool("gmail.create_draft", "_d") {
                    buildJsonObject {
                        put("reply_to_id", draft["id"]!!)
                        put("body", draft["body"]!!)
                    }
                }
            }
            llm { "Triaged your inbox." }
        }

        val out = rt.runPlaybook(pb, template, "sys", emptyList(), "triage", GenerationParams.DEFAULT, 4096, sink)

        val setPriority = reg.calls.filter { it.first == "gmail.set_priority" }
        assertThat(setPriority).hasSize(1)
        assertThat(setPriority.single().second["ids"].toString()).isEqualTo("""["a","b"]""")
        assertThat(reg.calls.count { it.first == "gmail.create_draft" }).isEqualTo(2)
        assertThat(out).isEqualTo("Triaged your inbox.")
    }

    @Test fun `email triage playbook labels and drafts from one classification`() = runTest {
        val inbox = buildJsonObject {
            put("count", JsonPrimitive(2))
            put("messages", JsonArray(listOf(
                buildJsonObject {
                    put("id", JsonPrimitive("a")); put("email", JsonPrimitive("boss@co.com"))
                    put("subject", JsonPrimitive("Need the deck")); put("snippet", JsonPrimitive("can you send today"))
                },
                buildJsonObject {
                    put("id", JsonPrimitive("b")); put("email", JsonPrimitive("news@promo.com"))
                    put("subject", JsonPrimitive("50% off")); put("snippet", JsonPrimitive("sale ends soon"))
                },
            )))
        }
        val backend = StubBackend(listOf(
            """{"high":["a"],"low":["b"],"drafts":[{"id":"a","body":"Sending the deck now."}]}""",
        ))
        val reg = ScriptedRegistry(mapOf("gmail.list_unread" to inbox))
        val rt = ReliabilityRuntime(backend, reg)
        val pb = AgentPlaybooks.forAgent("seed-email-triage")!!

        val out = rt.runPlaybook(
            pb, template, "sys", emptyList(), "triage my inbox",
            GenerationParams.DEFAULT, 4096, sink,
        )

        assertThat(reg.calls.count { it.first == "gmail.list_unread" }).isEqualTo(1)
        val high = reg.calls.filter { it.first == "gmail.set_priority" && it.second["priority"].toString().contains("high") }
        assertThat(high).hasSize(1)
        assertThat(high.single().second["ids"].toString()).isEqualTo("""["a"]""")
        assertThat(reg.calls.count { it.first == "gmail.create_draft" }).isEqualTo(1)
        assertThat(backend.generateCalls).isEqualTo(1)   // only the classification decision
        assertThat(out).contains("High priority: 1")
        assertThat(out).contains("Drafts ready: 1")
    }

    @Test fun `daily briefing gathers sources in order and branches weather on a known city`() = runTest {
        val reg = ScriptedRegistry(mapOf(
            "memory_recall" to buildJsonObject { put("value", JsonPrimitive("Chennai")) },
            "weather" to buildJsonObject { put("summary", JsonPrimitive("Sunny, 30C")) },
        ))
        val backend = StubBackend(listOf("Good morning! Here's your day."))
        val rt = ReliabilityRuntime(backend, reg)
        val pb = AgentPlaybooks.forAgent("seed-daily-briefing")!!

        val out = rt.runPlaybook(pb, template, "sys", emptyList(), "good morning", GenerationParams.DEFAULT, 4096, sink)

        assertThat(reg.calls.map { it.first }).containsExactly(
            "calendar_read", "gmail.list_unread", "memory_recall", "weather", "news_headlines",
        ).inOrder()
        assertThat(out).isEqualTo("Good morning! Here's your day.")
    }

    @Test fun `daily briefing skips weather when the city is unknown`() = runTest {
        val reg = ScriptedRegistry(mapOf(
            "memory_recall" to buildJsonObject { put("found", JsonPrimitive(false)) },
        ))
        val backend = StubBackend(listOf("Briefing without weather."))
        val rt = ReliabilityRuntime(backend, reg)
        val pb = AgentPlaybooks.forAgent("seed-daily-briefing")!!

        rt.runPlaybook(pb, template, "sys", emptyList(), "catch me up", GenerationParams.DEFAULT, 4096, sink)

        assertThat(reg.calls.map { it.first }).doesNotContain("weather")
    }

    @Test fun `daily briefing remembers the city without running the briefing`() = runTest {
        val reg = ScriptedRegistry(emptyMap())
        val backend = StubBackend(listOf("unused"))
        val rt = ReliabilityRuntime(backend, reg)
        val pb = AgentPlaybooks.forAgent("seed-daily-briefing")!!

        val out = rt.runPlaybook(pb, template, "sys", emptyList(), "remember my city is Chennai", GenerationParams.DEFAULT, 4096, sink)

        assertThat(reg.calls.map { it.first }).containsExactly("memory_store")
        assertThat(reg.calls.single().second["value"].toString()).contains("Chennai")
        assertThat(backend.generateCalls).isEqualTo(0)   // no model call — deterministic finish
        assertThat(out).contains("Chennai")
    }
}
