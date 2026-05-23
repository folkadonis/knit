package com.privateai.gallery.ui.chat

import com.google.common.truth.Truth.assertThat
import com.privateai.gallery.inference.InferenceBackend
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlin.test.BeforeTest
import kotlin.test.Test

@OptIn(ExperimentalCoroutinesApi::class)
class ChatViewModelTest {
    private val fakeBackend = object : InferenceBackend {
        override suspend fun load(modelPath: String, contextLength: Int) {}
        override fun isLoaded() = true
        override fun generate(prompt: String, maxTokens: Int): Flow<String> =
            flowOf("Hel", "lo", "!")
        override suspend fun unload() {}
    }

    @BeforeTest fun setup() { Dispatchers.setMain(kotlinx.coroutines.test.StandardTestDispatcher()) }

    @Test fun `accumulates streamed tokens into the assistant message`() = runTest {
        val vm = ChatViewModel(fakeBackend)
        vm.setAgent(agentId = "test", systemPrompt = "You are a test.")
        vm.send("hi")
        advanceUntilIdle()
        val last = vm.uiState.value.messages.last()
        assertThat(last.role).isEqualTo("assistant")
        assertThat(last.content).isEqualTo("Hello!")
    }

    @Test fun `histories are isolated per agent`() = runTest {
        val vm = ChatViewModel(fakeBackend)
        vm.setAgent("a", "prompt-a")
        vm.send("hello a")
        advanceUntilIdle()
        assertThat(vm.uiState.value.messages).hasSize(2) // user + assistant

        vm.setAgent("b", "prompt-b")
        assertThat(vm.uiState.value.messages).isEmpty()

        vm.setAgent("a", "prompt-a")
        assertThat(vm.uiState.value.messages).hasSize(2) // agent a's history restored
    }
}
