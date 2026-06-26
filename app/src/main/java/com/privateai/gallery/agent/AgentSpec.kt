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
    /** When true AND usesTools=true, the chat layer will NOT auto-prepend
     *  ON_DEVICE_TOOLS_ADDENDUM (the global ~5.7KB tool cheat-sheet) to the
     *  system prompt. Use this when the agent's own system prompt already
     *  lists the JSON call format for the specific tools it needs —
     *  drastically cuts the prefix on small-context models. */
    @SerialName("skip_global_tool_addendum") val skipGlobalToolAddendum: Boolean = false,
    /** Category keys (web, math, apps, comms, gmail…) the agent's tool docs are
     *  scoped to. Only those sections are prefilled, cutting time-to-first-token.
     *  Empty = the full cheat-sheet (every tool). Ignored when usesTools=false or
     *  skipGlobalToolAddendum=true. */
    @SerialName("tool_scope") val toolScope: List<String> = emptyList(),
    /** Speech mode: when true, the agent reads each reply aloud via on-device
     *  TTS (requires the voice model — Settings → Voice). Per-agent override of
     *  the global "speak replies" toggle. */
    @SerialName("speaks_replies") val speaksReplies: Boolean = false,
    /** Starter prompts shown as tappable chips when a chat is empty. */
    val examples: List<String> = emptyList(),
)

@Serializable
internal data class AgentCatalogRoot(val agents: List<AgentSpec>)
