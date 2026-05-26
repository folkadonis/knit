package com.privateai.gallery.agent

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
data class AgentSpec(
    @SerialName("agent_id") val agentId: String,
    val name: String,
    val description: String,
    val icon: String,
    @SerialName("system_prompt") val systemPrompt: String,
    /** Optional file under assets/knowledge/ that backs this agent's RAG store. */
    @SerialName("knowledge_file") val knowledgeFile: String? = null,
    /** True when the agent has a user-attached knowledge file saved on disk. */
    @SerialName("has_knowledge") val hasKnowledge: Boolean = false,
    /** Opts this agent into the built-in tool-call loop. */
    @SerialName("uses_tools") val usesTools: Boolean = false,
    /** Starter prompts shown as tappable chips when a chat is empty. */
    val examples: List<String> = emptyList(),
)

@Serializable
internal data class AgentCatalogRoot(val agents: List<AgentSpec>)
