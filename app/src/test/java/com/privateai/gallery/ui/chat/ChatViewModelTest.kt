package com.privateai.gallery.ui.chat

import com.google.common.truth.Truth.assertThat
import com.privateai.gallery.data.ConversationSearchResult
import com.privateai.gallery.data.ConversationStore
import com.privateai.gallery.data.ConversationSummary
import com.privateai.gallery.data.StoredTurn
import com.privateai.gallery.inference.GenerationSettings
import com.privateai.gallery.inference.InferenceBackend
import com.privateai.gallery.inference.LoadedModelState
import com.privateai.gallery.rag.KnowledgeAugmenter
import com.privateai.gallery.tools.CloudToolsAccess
import com.privateai.gallery.tools.ToolRegistry
import com.privateai.gallery.voice.SttModelStore
import com.privateai.gallery.voice.TtsModelStore
import com.privateai.gallery.voice.VadModelStore
import com.privateai.gallery.voice.VoiceAssistant
import com.privateai.gallery.voice.VoicePrefs
import com.privateai.gallery.voice.VoiceSynthesizer
import com.privateai.gallery.voice.VoiceTranscriber
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import kotlin.test.BeforeTest
import kotlin.test.Test

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE, sdk = [33])
class ChatViewModelTest {
    private val fakeBackend = object : InferenceBackend {
        override suspend fun load(modelPath: String, contextLength: Int) {}
        override fun isLoaded() = true
        override fun generate(
            prompt: String,
            params: com.privateai.gallery.inference.GenerationParams,
            stopMarkers: List<String>,
        ): Flow<String> = flowOf("Hel", "lo", "!")
        override suspend fun unload() {}
    }
    private val modelState = LoadedModelState()

    /** Pass-through augmenter for tests that don't exercise RAG. */
    private val noopKnowledge = object : KnowledgeAugmenter {
        override suspend fun augment(agentId: String, systemPrompt: String, query: String) = systemPrompt
        override fun hasKnowledge(agentId: String) = false
    }

    /** Stub registry for tests that don't exercise tool calls. */
    private val noopTools = object : ToolRegistry {
        override suspend fun dispatch(name: String, args: JsonObject): JsonObject = buildJsonObject {}
    }

    /** Stub cloud-tools state — always disabled, so per-session web toggles are inert in tests. */
    private val noopCloud = object : CloudToolsAccess {
        override val enabled: StateFlow<Boolean> = MutableStateFlow(false).asStateFlow()
    }

    /** In-memory ConversationStore for tests. Mirrors RoomConversationStore semantics. */
    private class FakeStore : ConversationStore {
        // Keyed by (agentId, contextKey, sessionId).
        val turns = mutableMapOf<Triple<String, String, String>, MutableList<StoredTurn>>()
        override suspend fun load(agentId: String, contextKey: String, sessionId: String): List<StoredTurn> =
            turns[Triple(agentId, contextKey, sessionId)]?.toList() ?: emptyList()
        override suspend fun append(
            agentId: String,
            contextKey: String,
            sessionId: String,
            role: String,
            content: String,
            title: String?,
            latencyMs: Long?,
            tokens: Int?,
        ) {
            turns.getOrPut(Triple(agentId, contextKey, sessionId)) { mutableListOf() }
                .add(StoredTurn(role, content, latencyMs, tokens))
        }
        override suspend fun allConversations() = emptyList<ConversationSummary>()
        override fun observeConversations() = flowOf(emptyList<ConversationSummary>())
        override suspend fun mostRecentSession(agentId: String, contextKey: String) = null
        override suspend fun setTitle(agentId: String, contextKey: String, sessionId: String, title: String) {
            // No-op: tests don't exercise titles directly.
        }
        override suspend fun deleteSession(agentId: String, contextKey: String, sessionId: String) {
            turns.remove(Triple(agentId, contextKey, sessionId))
        }
        override suspend fun deleteLastTurn(agentId: String, contextKey: String, sessionId: String) {
            turns[Triple(agentId, contextKey, sessionId)]?.let { if (it.isNotEmpty()) it.removeAt(it.size - 1) }
        }
        override suspend fun clearAll() { turns.clear() }
        override suspend fun deleteOrphanedSessions(knownIds: Set<String>) { /* no-op */ }
        override suspend fun searchConversations(query: String, limit: Int) = emptyList<ConversationSearchResult>()
    }

    /** Builds a ChatViewModel with real-enough voice stubs using Robolectric context. */
    private fun makeVm(
        store: ConversationStore = FakeStore(),
        backend: InferenceBackend = fakeBackend,
        tools: ToolRegistry = noopTools,
    ): ChatViewModel {
        val ctx = RuntimeEnvironment.getApplication()
        val voicePrefs = VoicePrefs(ctx)
        val ttsModels = TtsModelStore(ctx)
        val synthesizer = VoiceSynthesizer()
        val vadModels = VadModelStore(ctx)
        val sttModels = SttModelStore(ctx)
        val transcriber = VoiceTranscriber()
        val voiceAssistant = VoiceAssistant(vadModels, sttModels, ttsModels, transcriber, synthesizer)
        val generationSettings = GenerationSettings(ctx)
        val runtime = com.privateai.gallery.inference.ReliabilityRuntime(backend, tools)
        return ChatViewModel(
            backend, store, noopKnowledge, modelState, noopCloud,
            voicePrefs, ttsModels, synthesizer, voiceAssistant, generationSettings, runtime, tools,
        )
    }

    @BeforeTest fun setup() { Dispatchers.setMain(kotlinx.coroutines.test.StandardTestDispatcher()) }

    @Test fun `accumulates streamed tokens into the assistant message`() = runTest {
        val vm = makeVm()
        vm.setAgent(agentId = "test", systemPrompt = "You are a test.")
        vm.send("hi")
        advanceUntilIdle()
        val last = vm.uiState.value.messages.last()
        assertThat(last.role).isEqualTo("assistant")
        assertThat(last.content).isEqualTo("Hello!")
    }

    @Test fun `histories are isolated per agent`() = runTest {
        val vm = makeVm()
        vm.setAgent("a", "prompt-a")
        vm.send("hello a")
        advanceUntilIdle()
        assertThat(vm.uiState.value.messages).hasSize(2)

        vm.setAgent("b", "prompt-b")
        advanceUntilIdle()
        assertThat(vm.uiState.value.messages).isEmpty()

        vm.setAgent("a", "prompt-a")
        advanceUntilIdle()
        assertThat(vm.uiState.value.messages).hasSize(2)
    }

    @Test fun `persists user and assistant turns and restores them on a fresh viewmodel`() = runTest {
        val store = FakeStore()
        val vm1 = makeVm(store)
        vm1.setAgent("a", "prompt-a")
        vm1.send("hi")
        advanceUntilIdle()

        // Simulate process restart: brand new ChatViewModel against the same store.
        val vm2 = makeVm(store)
        vm2.setAgent("a", "prompt-a")
        advanceUntilIdle()

        val messages = vm2.uiState.value.messages
        assertThat(messages).hasSize(2)
        assertThat(messages[0].role).isEqualTo("user")
        assertThat(messages[0].content).isEqualTo("hi")
        assertThat(messages[1].role).isEqualTo("assistant")
        assertThat(messages[1].content).isEqualTo("Hello!")
    }

    @Test fun `clearAll wipes the store`() = runTest {
        val store = FakeStore()
        val vm = makeVm(store)
        vm.setAgent("a", "prompt-a")
        vm.send("hi")
        advanceUntilIdle()
        assertThat(store.turns[Triple("a", "", "")]).isNotEmpty()

        vm.clearAll()
        advanceUntilIdle()
        assertThat(store.turns).isEmpty()
    }

    @Test fun `mcp tool docs are appended to a tool-using agent's prompt`() = runTest {
        val prompts = mutableListOf<String>()
        val recordingBackend = object : InferenceBackend {
            override suspend fun load(modelPath: String, contextLength: Int) {}
            override fun isLoaded() = true
            override fun generate(
                prompt: String,
                params: com.privateai.gallery.inference.GenerationParams,
                stopMarkers: List<String>,
            ): Flow<String> {
                prompts += prompt
                return flowOf("done")
            }
            override suspend fun unload() {}
        }
        val mcpRegistry = object : ToolRegistry {
            override suspend fun dispatch(name: String, args: JsonObject): JsonObject = buildJsonObject {}
            override fun mcpToolDocs(compact: Boolean): String = "- slack.post_message(channel:str,text:str) — Post to Slack"
        }
        val vm = makeVm(backend = recordingBackend, tools = mcpRegistry)
        vm.setAgent(agentId = "t", systemPrompt = "You are a test.", usesTools = true)
        vm.send("hi")
        advanceUntilIdle()
        assertThat(prompts.first()).contains("CONNECTED TOOLS")
        assertThat(prompts.first()).contains("slack.post_message")

        // Curated agents (skipGlobalToolAddendum) must NOT see MCP tools.
        prompts.clear()
        vm.setAgent(agentId = "t2", systemPrompt = "Curated.", usesTools = true, skipGlobalToolAddendum = true)
        vm.send("hi")
        advanceUntilIdle()
        assertThat(prompts.first()).doesNotContain("CONNECTED TOOLS")
    }

    @Test fun `same agent with different contexts keeps separate threads`() = runTest {
        val vm = makeVm()
        vm.setAgent(agentId = "doc-agent", systemPrompt = "p", context = "doc-A")
        vm.send("about A")
        advanceUntilIdle()
        assertThat(vm.uiState.value.messages).hasSize(2)

        vm.setAgent(agentId = "doc-agent", systemPrompt = "p", context = "doc-B")
        advanceUntilIdle()
        assertThat(vm.uiState.value.messages).isEmpty()

        vm.setAgent(agentId = "doc-agent", systemPrompt = "p", context = "doc-A")
        advanceUntilIdle()
        assertThat(vm.uiState.value.messages).hasSize(2)
    }
}
