package com.privateai.gallery.data

import android.content.Context
import com.privateai.gallery.agent.AgentSpec
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class CustomAgentStore @Inject constructor(
    @ApplicationContext private val context: Context,
) {
    private val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    private val _agents = MutableStateFlow(load())
    val agents: StateFlow<List<AgentSpec>> = _agents.asStateFlow()

    fun add(agent: AgentSpec) = persist(_agents.value + agent)

    fun update(agent: AgentSpec) =
        persist(_agents.value.map { if (it.agentId == agent.agentId) agent else it })

    fun remove(agentId: String) = persist(_agents.value.filter { it.agentId != agentId })

    private fun persist(list: List<AgentSpec>) {
        _agents.value = list
        prefs.edit().putString(KEY, json.encodeToString(list)).apply()
    }

    private fun load(): List<AgentSpec> {
        val raw = prefs.getString(KEY, null) ?: return emptyList()
        return runCatching { json.decodeFromString<List<AgentSpec>>(raw) }.getOrDefault(emptyList())
    }

    companion object {
        private const val PREFS = "custom_agents"
        private const val KEY = "list"
    }
}
