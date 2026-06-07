package com.privateai.gallery.inference

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject

/**
 * Declarative description of a built-in agent's flow (Phase 3 — Layer 2
 * orchestration). The ReliabilityRuntime executes the steps in order, so the
 * model no longer has to self-orchestrate a multi-step workflow (the source of
 * "quit after the first tool" failures). Custom user agents have no playbook and
 * fall back to guarded autonomy.
 */
class Playbook(val steps: List<Step>)

/** Named results bag flowing through a playbook's steps. [userText] is the
 *  current user message, available to step closures (e.g. to pick a tool arg). */
class Ctx(val userText: String = "") {
    private val store = mutableMapOf<String, Any>()
    fun bind(name: String, value: Any) { store[name] = value }
    fun obj(name: String): JsonObject? = store[name] as? JsonObject
    fun text(name: String): String = when (val v = store[name]) {
        is String -> v
        null -> ""
        else -> v.toString()
    }
    /** True when a bound tool result carried an `{"error":...}`. */
    fun hasError(name: String): Boolean = obj(name)?.get("error") != null
    fun int(name: String, key: String): Int? =
        (obj(name)?.get(key) as? JsonPrimitive)?.content?.toIntOrNull()
}

sealed interface Step

/** Runs a tool deterministically (no model) and binds its JSON result. */
class ToolStep(val tool: String, val args: (Ctx) -> JsonObject, val bind: String) : Step

/** Binds a deterministically-rendered fact block (slot-filling, Layer 3). */
class RenderStep(val render: (Ctx) -> String, val bind: String) : Step

/**
 * Invokes the model. [instruction] builds the user-turn text from the Ctx.
 * [groundFrom] names the Ctx binds whose figures are the only allowed numbers —
 * any number the model prints that isn't in them triggers one corrective
 * regenerate (NumericVerifier). Empty = no grounding check.
 */
class LlmStep(
    val instruction: (Ctx) -> String,
    val groundFrom: List<String> = emptyList(),
) : Step

/** Conditional branch on the Ctx. */
class BranchStep(
    val cond: (Ctx) -> Boolean,
    val then: List<Step>,
    val els: List<Step> = emptyList(),
) : Step

/** Ends the turn immediately with deterministic text (e.g. not-signed-in). */
class FinishStep(val text: (Ctx) -> String) : Step

/** Kotlin DSL for declaring a [Playbook]. */
class PlaybookBuilder {
    private val steps = mutableListOf<Step>()

    fun tool(name: String, bind: String, args: (Ctx) -> JsonObject = { buildJsonObject {} }) {
        steps += ToolStep(name, args, bind)
    }

    fun render(bind: String, render: (Ctx) -> String) {
        steps += RenderStep(render, bind)
    }

    fun llm(groundFrom: List<String> = emptyList(), instruction: (Ctx) -> String) {
        steps += LlmStep(instruction, groundFrom)
    }

    fun branch(
        cond: (Ctx) -> Boolean,
        then: PlaybookBuilder.() -> Unit,
        els: PlaybookBuilder.() -> Unit = {},
    ) {
        steps += BranchStep(
            cond,
            PlaybookBuilder().apply(then).build().steps,
            PlaybookBuilder().apply(els).build().steps,
        )
    }

    fun finish(text: (Ctx) -> String) {
        steps += FinishStep(text)
    }

    fun build(): Playbook = Playbook(steps.toList())
}

fun playbook(block: PlaybookBuilder.() -> Unit): Playbook =
    PlaybookBuilder().apply(block).build()
