package com.privateai.gallery.inference

/**
 * Maps a built-in agent id to its [Playbook]. An agent with a playbook runs as a
 * deterministic pipeline; any agent NOT listed here (all of them, for now) runs
 * guarded autonomy via [ReliabilityRuntime.run]. Pipeline agents (Email Triage,
 * Money Coach, Daily Briefing) are migrated here in a later Phase 3 slice — the
 * empty map keeps current behavior identical until then.
 */
object AgentPlaybooks {
    private val byId: Map<String, Playbook> = emptyMap()

    fun forAgent(agentId: String): Playbook? = byId[agentId]
}
