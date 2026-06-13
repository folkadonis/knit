package com.privateai.gallery.inference

import com.privateai.gallery.tools.ToolCallParser
import com.privateai.gallery.tools.ToolRegistry
import kotlinx.coroutines.flow.collect
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Owns one assistant turn's generation: budgeted prompt build → stream → tool
 * loop. Backend-agnostic (only uses [InferenceBackend.generate]) and free of UI
 * state, so it is unit-testable with a stub backend + registry. The caller
 * (ChatViewModel) keeps history, persistence, stats, and the streaming sink.
 *
 * Reliability safeguards baked in:
 *  - prompts trimmed to the model's context window ([ContextBudgeter])
 *  - tool args validated/coerced + structured errors (in [ToolRegistry.dispatch])
 *  - malformed tool-call JSON gets one corrective retry
 *  - repeated identical tool calls are not re-run (dedup guard) — the model is
 *    asked once for a final plain reply instead of looping
 *  - tool results capped before re-injection; total iterations capped
 */
@Singleton
class ReliabilityRuntime @Inject constructor(
    private val backend: InferenceBackend,
    private val tools: ToolRegistry,
    // Default lets unit tests construct the runtime with two args; Hilt injects the
    // real singleton in the app.
    private val telemetry: ReliabilityTelemetry = ReliabilityTelemetry(),
) {

    suspend fun run(
        template: ChatTemplate,
        system: String,
        priorTurns: List<Pair<String, String>>,
        userText: String,
        usesTools: Boolean,
        params: GenerationParams,
        contextTokens: Int,
        updateLive: (String) -> Unit,
        onToken: () -> Unit = {},
    ): String {
        telemetry.guardedRuns.incrementAndGet()
        return if (usesTools) {
            toolLoop(template, system, priorTurns, userText, params, contextTokens, updateLive, onToken)
        } else {
            val turns = priorTurns + ("user" to userText)
            generateOnce(buildPrompt(template, system, turns, contextTokens), template.stopMarkers, params, updateLive, onToken)
        }
    }

    /**
     * Executes a [Playbook]: deterministic tool/render/branch/finish steps, with
     * model calls only at LlmSteps. Returns the last LlmStep's text (or a Finish
     * step's text). The model never has to orchestrate the workflow itself.
     */
    suspend fun runPlaybook(
        playbook: Playbook,
        template: ChatTemplate,
        system: String,
        priorTurns: List<Pair<String, String>>,
        userText: String,
        params: GenerationParams,
        contextTokens: Int,
        updateLive: (String) -> Unit,
        onToken: () -> Unit = {},
    ): String {
        telemetry.playbookRuns.incrementAndGet()
        val ctx = Ctx(userText)
        var lastText = ""

        suspend fun exec(steps: List<Step>): String? {
            for (step in steps) {
                when (step) {
                    is ToolStep -> {
                        updateLive("🔧 `${step.tool}`…")
                        val result = tools.dispatch(step.tool, step.args(ctx))
                        updateLive("")
                        ctx.bind(step.bind, result)
                    }
                    is RenderStep -> ctx.bind(step.bind, step.render(ctx))
                    is LlmStep -> {
                        val turns = priorTurns + ("user" to step.instruction(ctx))
                        var out = generateOnce(
                            buildPrompt(template, system, turns, contextTokens),
                            template.stopMarkers, params, updateLive, onToken,
                        ).trim()
                        // Grounding: if the model printed a number not in the cited
                        // facts, regenerate once forbidding the fabricated values.
                        if (step.groundFrom.isNotEmpty()) {
                            val sources = step.groundFrom.flatMap { name ->
                                listOfNotNull(ctx.obj(name)?.toString(), ctx.text(name).takeIf { it.isNotBlank() })
                            }
                            val bad = NumericVerifier.fabricated(out, sources)
                            if (bad.isNotEmpty()) {
                                telemetry.groundingRegens.incrementAndGet()
                                val corrective = turns + ("assistant" to out) + ("user" to
                                    ("These numbers are NOT in the data and must not appear: " +
                                        bad.joinToString { it.toString() } +
                                        ". Rewrite using only the figures provided above."))
                                out = generateOnce(
                                    buildPrompt(template, system, corrective, contextTokens),
                                    template.stopMarkers, params, updateLive, onToken,
                                ).trim()
                            }
                        }
                        lastText = out
                    }
                    is LlmJsonStep -> {
                        val turns = priorTurns + ("user" to step.instruction(ctx))
                        var out = generateOnce(
                            buildPrompt(template, system, turns, contextTokens),
                            template.stopMarkers, params, updateLive, onToken,
                        ).trim()
                        var parsed = parseJsonObject(out)
                        if (parsed == null) {
                            val corrective = turns + ("assistant" to out) +
                                ("user" to "Reply with ONLY a single JSON object, nothing before or after it.")
                            out = generateOnce(
                                buildPrompt(template, system, corrective, contextTokens),
                                template.stopMarkers, params, updateLive, onToken,
                            ).trim()
                            parsed = parseJsonObject(out)
                        }
                        ctx.bind(step.bind, parsed ?: kotlinx.serialization.json.JsonObject(emptyMap()))
                    }
                    is ForEachStep -> {
                        for (item in step.items(ctx)) {
                            val terminal = exec(step.build(item))
                            if (terminal != null) return terminal
                        }
                    }
                    is BranchStep -> {
                        val terminal = exec(if (step.cond(ctx)) step.then else step.els)
                        if (terminal != null) return terminal
                    }
                    is FinishStep -> {
                        val t = step.text(ctx)
                        updateLive(t)
                        return t
                    }
                }
            }
            return null
        }

        return exec(playbook.steps) ?: lastText
    }

    private val json = Json { ignoreUnknownKeys = true }

    /** Extracts the first balanced {…} object from model output (tolerating code
     *  fences and surrounding prose). Null if none parses. */
    private fun parseJsonObject(text: String): JsonObject? {
        val cleaned = text
            .replace(Regex("<think>[\\s\\S]*?</think>", RegexOption.IGNORE_CASE), "")
            .replace(Regex("```(?:json)?", RegexOption.IGNORE_CASE), "").trim()
        val start = cleaned.indexOf('{')
        if (start < 0) return null
        var depth = 0; var inStr = false; var esc = false; var end = -1
        for (i in start until cleaned.length) {
            val c = cleaned[i]
            if (esc) { esc = false; continue }
            if (c == '\\' && inStr) { esc = true; continue }
            if (c == '"') { inStr = !inStr; continue }
            if (inStr) continue
            if (c == '{') depth++ else if (c == '}') { depth--; if (depth == 0) { end = i; break } }
        }
        if (end < 0) return null
        return try { json.decodeFromString(JsonObject.serializer(), cleaned.substring(start, end + 1)) } catch (e: Exception) { null }
    }

    /** Builds the prompt with history/system trimmed to the model's window. */
    private fun buildPrompt(
        template: ChatTemplate,
        system: String,
        turns: List<Pair<String, String>>,
        contextTokens: Int,
    ): String {
        val b = ContextBudgeter.fit(system, turns, contextTokens)
        // fit returns the same references when nothing was trimmed.
        if (b.systemPrompt !== system || b.turns !== turns) telemetry.contextTrims.incrementAndGet()
        return template.build(b.systemPrompt, b.turns)
    }

    /**
     * Streams generation into [updateLive]. If the reply opens with `{` or a
     * code fence it is probably a tool-call JSON — suppress UI updates so raw
     * JSON never flashes on screen.
     */
    private suspend fun generateOnce(
        prompt: String,
        stopMarkers: List<String>,
        params: GenerationParams,
        updateLive: (String) -> Unit,
        onToken: () -> Unit,
    ): String {
        val sb = StringBuilder()
        var suppressLive = false
        var decided = false
        backend.generate(prompt, params, stopMarkers).collect { token ->
            onToken()
            sb.append(token)
            if (!decided) {
                val trimmed = sb.trimStart()
                if (trimmed.isNotEmpty()) {
                    suppressLive = trimmed[0] == '{' || trimmed.startsWith("```")
                    decided = true
                    if (suppressLive) updateLive("")
                }
            }
            if (!suppressLive) updateLive(sb.toString())
        }
        return sb.toString()
    }

    private suspend fun toolLoop(
        template: ChatTemplate,
        systemPrompt: String,
        priorTurns: List<Pair<String, String>>,
        userText: String,
        params: GenerationParams,
        contextTokens: Int,
        updateLive: (String) -> Unit,
        onToken: () -> Unit,
    ): String {
        val turns = (priorTurns + ("user" to userText)).toMutableList()
        val executed = mutableSetOf<String>()
        var iterations = 0
        var lastOutput = ""
        while (iterations <= MAX_TOOL_ITERATIONS) {
            val prompt = buildPrompt(template, systemPrompt, turns, contextTokens)
            val output = generateOnce(prompt, template.stopMarkers, params, updateLive, onToken).trim()
            lastOutput = output

            val call = ToolCallParser.parse(output)
            if (call == null) {
                // Looks like a botched JSON tool call → one corrective retry.
                if (ToolCallParser.looksLikeBrokenToolCall(output) && iterations < MAX_TOOL_ITERATIONS) {
                    telemetry.llmRetries.incrementAndGet()
                    turns += "assistant" to output
                    turns += "user" to
                        "That wasn't valid JSON. Reply with exactly ONE JSON object on its own, " +
                        "shaped like {\"tool\":\"<name>\",\"args\":{...}}. Try again."
                    iterations++
                    continue
                }
                return output
            }

            // Dedup guard: never re-run an identical call. If the model repeats one,
            // it's stuck — ask once for a plain reply and stop looping.
            val sig = call.tool + "|" + call.args.toString()
            if (sig in executed) {
                telemetry.dedupBreaks.incrementAndGet()
                turns += "assistant" to output
                turns += "user" to ("You already called ${call.tool} with those exact arguments and " +
                    "have the result above. Do NOT call it again. Write your final reply to the user " +
                    "now in plain language (no JSON).")
                val finalReply = generateOnce(
                    buildPrompt(template, systemPrompt, turns, contextTokens),
                    template.stopMarkers, params, updateLive, onToken,
                ).trim()
                return if (ToolCallParser.parse(finalReply) == null) finalReply else lastOutput
            }
            executed += sig

            updateLive("🔧 `${call.tool}`…")
            val result = tools.dispatch(call.tool, call.args)
            updateLive("")
            // Cap the result fed back so a large payload can't blow the window.
            val resultStr = result.toString().let {
                if (it.length > MAX_TOOL_RESULT_CHARS) it.take(MAX_TOOL_RESULT_CHARS) + "…(truncated)" else it
            }
            turns += "assistant" to output
            turns += "user" to ("Tool result for ${call.tool}: $resultStr\n\n" +
                "If your instructions require another step, emit the next single tool-call " +
                "JSON now. Otherwise, write your final reply to the user in plain language (no JSON).")
            iterations++
        }
        val fallback = "(stopped after $MAX_TOOL_ITERATIONS tool calls)\n\n$lastOutput"
        updateLive(fallback)
        return fallback
    }

    private companion object {
        const val MAX_TOOL_ITERATIONS = 25
        // Cap on a single tool result injected back into the prompt.
        const val MAX_TOOL_RESULT_CHARS = 2200
    }
}
