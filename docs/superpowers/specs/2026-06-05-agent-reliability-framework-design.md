# Agent Reliability Framework — Design

**Date:** 2026-06-05
**Status:** Approved design, ready for implementation planning
**Author:** Folk Nallathambi (with Claude)

## Problem

Knit ships ~14 agents and ~50 tools running on small on-device models (0.5B–7B,
two backends: llama.cpp/GGUF and LiteRT-LM). Reliability today is achieved by
hand-tuning each agent's prompt. That does not scale and keeps regressing:

- **Tool-call mechanics** — small models emit the wrong tool name, malformed or
  truncated JSON, reasoning before the call (`<think>…`), or wrong/missing args.
- **Output hallucination** — models invent numbers/facts or ignore tool results
  (e.g. fabricated spend totals in Money Coach).
- **Workflow orchestration** — models quit multi-step tasks early, loop forever,
  repeat a call, or run tools in the wrong order.
- **Speed** — large hand-written prompts + ungoverned history make prefill huge
  (observed ~200s) and overflow small context windows into garbage.

We want a **systematic reliability layer** so every agent is robust by
construction, not by per-agent prompt tuning.

## Goals

- One reliability runtime covering tool-call mechanics, grounding, orchestration,
  and context budgeting.
- Backend-agnostic (identical behavior on llama.cpp and LiteRT-LM).
- Backward compatible: existing agents/tools keep working during incremental
  rollout.
- Reliability is **measurable** (telemetry counters + a pure-JVM eval harness).

## Non-goals

- Cloud inference or a cloud fallback. Everything stays on-device.
- Replacing the model. A 0.5B model stays weaker than a 1.7B regardless; this
  framework maximizes whatever model is loaded.
- A user-facing visual pipeline builder. Playbooks are Kotlin, for built-in
  agents only.

## Key decisions (from brainstorming)

| Decision | Choice |
|---|---|
| Scope | All three failure classes, unified, **plus** a context layer |
| Control model | **Hybrid** — deterministic Playbooks for built-in pipeline agents; guarded autonomy for open-ended/custom agents |
| Grounding | **Slot-filling + verification** — render hard facts deterministically AND verify numbers the model adds |
| Definition | **Kotlin DSL** — type-safe, testable, built-ins only |
| Doc/build scope | Spec the entire framework now; implement in phases |

## Prior art mined (read-only, `D:\android-dev\refs\`)

- **RunAnywhere SDK** (`runanywhere-sdks`, Kotlin) — `toolcalling/` module
  (`ToolCallingTypes`, `ToolCallParser`, `ToolPromptFormatter`) is a near-exact
  Layer-1 reference; we **port the patterns into Knit's own stack** (per the
  "Knit is our own SDK" rule — never adopt a third-party SDK wholesale).
- **Odysseus** (`odysseus`, Python) — `src/tool_parsing.py`, `tool_schemas.py`,
  `agent_loop.py`, `context_compactor.py` give the multi-format parser, agent-loop
  safeguards, and the context trim/compact strategy.
- **Google AI Edge / Gallery** — confirms OpenAI-style function-schema shape and
  the on-device function-calling direction.

---

## Architecture

Four layers, composed by a single runtime that `ChatViewModel` calls per turn.

```
ChatViewModel.runAssistantTurn
        │
        ▼
ReliabilityRuntime.run(agentId, systemPrompt, history, userText, backend, settings) : Flow<String>
        │
        ├─ L0 ContextBudgeter ─ trim/compact prompt to the model's real window (speed + no overflow)
        │
        ├─ built-in agent has a Playbook?
        │     ├─ YES → pipeline mode: execute Steps
        │     │        ToolStep   → ToolRegistry.dispatch ─► L1 schema validate/coerce/repair
        │     │        RenderStep → deterministic fact block ─► L3 slot-filling
        │     │        LlmStep    → backend.generate ─► wrap: parse·repair·retry·dedup·token-cap ─► L3 verify
        │     │        Branch/Finish → deterministic control flow
        │     └─ NO  → guarded-autonomy mode: hardened tool loop (same wrapper, model decides calls)
        │
        └─ ReliabilityTelemetry counters throughout
```

### Package layout

New package `com.privateai.gallery.agent.reliability`:

- `ToolSchema.kt` — `ArgType`, `ArgSpec`, `ToolSchema`, validate/coerce, doc generation
- `ToolCallParser2.kt` — hardened multi-format parser (replaces `tools/ToolCallParser`)
- `Playbook.kt` — `Step` sealed types + the `playbook { … }` DSL + `Ctx`
- `ReliabilityRuntime.kt` — executes playbooks / guarded loop; the wrapper cycle
- `ContextBudgeter.kt` — token estimate, progressive trim, optional compaction
- `Grounding.kt` — `FactSet`, render helpers, `NumericVerifier`
- `AgentPlaybooks.kt` — `Map<agentId, Playbook>` for built-in pipeline agents
- `ReliabilityTelemetry.kt` — counters

Edits to existing files:

- `tools/ToolRegistry.kt` — `Tool` gains an optional `schema`; `dispatch()` validates first
- `data/CustomAgentStore.kt` — pipeline agents' prompts shrink to judgment-only text
- `ui/chat/ChatViewModel.kt` — `runToolLoop`/`generateOnce` delegate to `ReliabilityRuntime`
- `llama/.../llama-android.cpp` — (optional, Phase 4) GBNF grammar sampler for constrained tool-call JSON

### Two invariants that keep rollout safe

1. **Backward compatible** — a `Tool` with no schema skips validation; an agent
   with no playbook runs guarded autonomy. All current agents/tools keep working.
2. **Backend-agnostic** — the runtime only calls `InferenceBackend.generate(...)`.

---

## Layer 0 — Context Budgeter

Keeps the prompt inside the model's real context window. Directly attacks prefill
latency and overflow. Adapted from Odysseus `context_compactor.py`.

```kotlin
object ContextBudgeter {
    // ~3.3 chars/token (Odysseus uses chars*0.3). Cheap, good enough.
    fun estimateTokens(text: String): Int = (text.length * 0.3).toInt() + 4

    data class Budgeted(val systemPrompt: String, val turns: List<Pair<String,String>>)

    // contextTokens = the loaded model's real window; reserve for the reply.
    fun fit(systemPrompt: String, turns: List<Pair<String,String>>,
            contextTokens: Int, reserve: Int = 512): Budgeted
}
```

Progressive strategy (stop as soon as it fits):
1. Drop **optional** system addenda (tool cheat-sheet → compact variant → none;
   web/artifact addenda) before touching the agent's own prompt.
2. Drop **older** turns, but always protect the **recent N (default 8)** + the
   current user turn.
3. If still over, **truncate the system prompt** (keep head, append a notice).
4. If a single pasted user message alone overflows, **head+tail-truncate it** with
   a visible notice rather than dropping it (so the model never silently ignores a
   big paste).

Optional **compaction** (capable models only, off by default on ≤2B): at 85% of
the window, summarize the older half of the conversation into a dense structured
summary (Odysseus `SELF_SUMMARY_SYSTEM_PROMPT`) and keep the recent half. Gated
behind a setting because summarization costs a model pass and small models
summarize poorly.

Wiring: the runtime knows the loaded model's `contextLength` (already in
`ModelSpec` / passed to `backend.load`). `LiteRtLmBackend`'s existing
`estTokens`/overflow guard is replaced by this shared budgeter.

---

## Layer 1 — Typed tools + hardened parser + generated docs

### Schema data model (port of RunAnywhere `ToolCallingTypes`)

```kotlin
enum class ArgType { STRING, INT, NUMBER, BOOL, STRING_ARRAY, ENUM }

data class ArgSpec(
    val name: String,
    val type: ArgType,
    val required: Boolean = false,
    val enumValues: List<String> = emptyList(),
    val default: JsonElement? = null,
    val aliases: List<String> = emptyList(),   // e.g. "id" accepted for "ids"
    val description: String = "",
)
data class ToolSchema(val args: List<ArgSpec>)
```

`Tool` gains `val schema: ToolSchema = ToolSchema(emptyList())` — optional, so
unschema'd tools are untouched.

### Validation + coercion — `validateAndCoerce(args): Result<JsonObject>`

Does the work small models fumble:
- **Type coercion** — `"365"`→int, `"true"`→bool, `"12.5"`→number.
- **Array flex** — `"a,b"` or single `"a"` → `["a","b"]`/`["a"]` (the `set_priority` fix, permanent).
- **Aliases** — map near-miss keys/names to canonical.
- **Defaults** — fill omitted optionals.
- **Enum + required** checks.

On failure `dispatch()` returns a machine-actionable error (not a vague string):

```json
{"error":"invalid_args","tool":"gmail.create_draft",
 "problems":["missing required 'body'","'to' is not a valid email"],
 "expected":{"to":"string(email)","subject":"string?","body":"string"}}
```

### Hardened parser (port of RunAnywhere `ToolCallParser` + Odysseus `tool_parsing`)

Call convention becomes a **tag**: `<tool_call>{"tool":"name","args":{…}}</tool_call>`
(easier to extract, won't collide with prose). The parser accepts, in order:
1. **Strip `<think>…</think>` first** — DeepSeek-R1 emits reasoning before the call
   (current parser fails on this).
2. `<tool_call>…</tool_call>` tags.
3. **Unclosed/truncated** `<tool_call>{…` → `balanceBraces` appends missing `}`
   (repairs calls cut off by the token cap).
4. Inline `{"tool_call":{…}}` and bare `{ "tool":… }`.
5. `func(arg=val)` function-call style.
6. **Key-name variance**: `tool|name|function`; `args|arguments|parameters`.
7. **Repair pass**: strip code fences, quote unquoted keys, drop trailing commas,
   normalize smart quotes; then a **schema-aware** pass (coerce/alias/array-wrap)
   before declaring malformed.
8. **Tool-name alias map** (`shell→bash`, `listunread→list_unread`); on miss, the
   existing Levenshtein suggestion path.
`extractCleanText()` strips all tool-call forms (incl. unclosed) from display text.

### Generated docs — verbose + compact

`ToolSchema.toPromptDoc(compact: Boolean)` generates the cheat-sheet from schemas:
- **Verbose** for roomy models.
- **Ultra-compact (~80 tokens for 8 tools)** for 4K/small models — `name(param:typ,…) — short desc` (RunAnywhere `formatCompactForLocal`).
The global `ON_DEVICE_TOOLS_ADDENDUM` and per-agent tool lists become generated —
single source of truth, no drift, and the Context Budgeter can pick verbose vs
compact based on the window.
`toOpenAIFormat()` exports the OpenAI function schema for future native
function-calling backends.

### Adoption order

Schema the 8 high-traffic tools first (5 `gmail.*`, `sms.read_transactions`,
`calendar_read`, `web_search`); the other ~40 work unchanged until schema'd.

---

## Layer 2 — Playbooks + reliability runtime

### Step model + DSL

```kotlin
sealed interface Step
class ToolStep(val tool: String, val args: (Ctx)->JsonObject, val bind: String) : Step
class RenderStep(val render: (Ctx)->String, val bind: String) : Step
class LlmStep(val instruction: (Ctx)->String, val output: OutputSpec = Prose,
              val groundFrom: List<String> = emptyList(), val strict: Boolean = false) : Step
class BranchStep(val cond: (Ctx)->Boolean, val then: List<Step>, val els: List<Step> = emptyList()) : Step
class FinishStep(val text: (Ctx)->String) : Step

sealed interface OutputSpec
object Prose : OutputSpec
data class Json(val schema: ToolSchema) : OutputSpec   // model fills slots; we render
```

`Ctx` is a named results bag flowing through the steps. Example (Money Coach):

```kotlin
playbook {
    tool("sms.read_transactions") { mapOf("days" to userDaysOr(365)) } into "txns"
    branch({ it["txns"].hasError() }) { finish { "I need SMS access — tap Allow, then ask again." } }
    branch({ it["txns"].int("transaction_count") == 0 }) { finish { "No transaction SMS found…" } }
    render { renderMoneyFacts(it["txns"]) } into "facts"
    llm({ "Using ONLY these facts, write the analysis:\n${it["facts"]}" }, groundFrom = listOf("txns"))
}
```

### Runtime execution

- **ToolStep** → `ToolRegistry.dispatch` (Layer-1 validated). **No model.** The
  "model must remember to call X first" failure mode disappears.
- **RenderStep** → pure Kotlin fact block (Layer 3).
- **LlmStep** → `backend.generate`, wrapped in the reliability cycle:
  parse (hardened) → schema validate → auto-repair → **retry with structured
  error** (budget N=2) → **dedup guard** (identical tool+args twice ⇒ stop) →
  **token cap** → grounding (Layer 3).
- **Branch/Finish** → deterministic control flow; not-signed-in / empty cases
  never reach the model.

### Agent-loop safeguards (from Odysseus `agent_loop.py`)

Baked into the guarded-autonomy loop and the LlmStep wrapper:
- **Repeated-call guard** — never re-run an identical call; break instead.
- **Bulk-over-loop** — schemas prefer array args (e.g. `set_priority.ids`) so the
  model labels a batch in one call, not N turns.
- **Tool failure ≠ stop** — on a tool error, retry with a fix or surface it; don't
  go silent.
- **Success → don't second-guess** — after a successful tool, confirm briefly and
  move on (curbs small-model rambling).
- **MAX rounds** cap retained (safety net, not expected length).

### Pipeline vs guarded autonomy

`AgentPlaybooks: Map<agentId, Playbook>` holds the built-ins (Email Triage, Money
Coach, Daily Briefing). `ChatViewModel` looks it up: playbook ⇒ pipeline mode;
none ⇒ guarded-autonomy mode (the *same* runtime running today's loop + all the
above). Custom user agents (no Kotlin) are always guarded autonomy.

### Migration of pipeline agents

The 3 pipeline agents move from giant hand-tuned prompts to short playbooks; their
step-by-step JSON instructions are deleted (the runtime guarantees order now).
Their prompts shrink to the **judgment** guidance for the `LlmStep`s — which also
relieves 4K-context models.

Streaming UX unchanged: `LlmStep`s stream to the UI; tool/render steps show the
existing `🔧 tool…` affordance.

---

## Layer 3 — Grounding (slot-filling + verification)

### Slot-filling

`RenderStep` produces authoritative fact blocks (spend table, subscription list,
the email list) in pure Kotlin from tool results. The `LlmStep` embeds them and is
told to copy verbatim and only write judgment around them. The model never retypes
a number it could corrupt.

### Structured output

`OutputSpec.Json(schema)` — model returns JSON validated against a tiny schema and
**the framework renders it to text**, so the structured part can't be fabricated
(e.g. Money Coach actions list).

### NumericVerifier (safety net for prose)

1. Extract every number from the reply (`₹1,234.50`, `12%`, plain ints).
2. Build the allowed `FactSet`: numbers in `groundFrom` tool results + rendered
   facts + the user's message, compared by value with a small rounding tolerance.
3. Any number not in the set → **regenerate once** with a corrective note listing
   offenders. Still bad → fall back to the deterministic fact block (`strict`) or
   strip the offending sentence (lenient, the default to start).

### Completion check (adapted from Odysseus verifier, no second LLM)

For pipeline agents, a cheap **deterministic** post-check that the claimed
deliverable actually happened (draft created? label applied? — assert against the
`Ctx` tool results), surfaced as a one-line correction rather than a costly
second-model verification pass.

---

## Measurement

- **`ReliabilityTelemetry`** counters: `argRepairs`, `validationFailures`,
  `parseRecoveries`, `llmRetries`, `dedupBreaks`, `groundingViolations`,
  `groundingRegenerations`, `contextTrims`, `compactions`. Surfaced in
  **Settings → Debug** and attached per-turn (like the existing latency/token stats).
- **Eval harness** — `StubBackend : InferenceBackend`, scriptable to emit a queue
  of canned outputs (good / malformed / truncated / `<think>`-wrapped / wrong-tool
  / hallucinated-number). **Golden scenarios per pipeline agent** assert the full
  chain: parse → validate → repair → retry → verify. The **% of scenarios passing
  is the reliability score**, tracked over time, runs in CI without a device.

---

## Phasing (each phase independently shippable)

1. **Phase 1 — Layer 1 foundation.** `ToolSchema` + validate/coerce/structured
   errors + hardened `ToolCallParser2` (incl. `<think>` strip, balanceBraces, tag
   convention) + generated docs (verbose+compact). Schema the 8 high-traffic
   tools. Pure upgrade to `dispatch`/parsing; nothing else changes. **Also a
   standalone reliability + prompt-size win.**
2. **Phase 2 — Layer 0 + runtime (guarded mode).** `ContextBudgeter` + introduce
   `ReliabilityRuntime` in guarded-autonomy mode, route **all** agents through it
   (reproduces today's loop + Phase-1 validation + retries + dedup + token cap).
   Replaces `LiteRtLmBackend`'s ad-hoc overflow guard. Parity-test every agent.
3. **Phase 3 — Playbooks.** `Playbook` DSL + `AgentPlaybooks`; migrate the 3
   pipeline agents one at a time (Money Coach → Email Triage → Daily Briefing),
   deleting their prompt scaffolding as each is proven.
4. **Phase 4 — Grounding + measurement (+ optional GBNF).** `RenderStep`
   slot-filling, `Json` output, `NumericVerifier`, completion check, telemetry,
   eval harness. Optionally add a **GBNF grammar sampler** to llama.cpp so tool-call
   JSON is constrained at decode time (near-zero malformed calls); LiteRT uses its
   structured-output path where available.

---

## Testing

- **Pure-JVM unit tests** (no device): schema validate/coerce/alias/array-wrap;
  parser across all formats incl. `<think>`/truncated/func-style; `NumericVerifier`
  allow/deny + tolerance; `ContextBudgeter` trim order; DSL `Ctx`/branch/finish.
- **Stub-backend runtime tests**: the golden scenarios above (the reliability score).
- **Phase-2 parity guard**: golden autonomy transcripts behave identically
  before/after routing through the runtime.
- **On-device smoke**: each pipeline migration run on a small GGUF (Qwen3 1.7B) and
  a LiteRT model.
- Note: `ChatViewModelTest` is already broken (Robolectric gap) and won't gate
  this; the new logic lives in the runtime, JVM-testable without `Context`.

## Risks & mitigations

- *Runtime refactor is load-bearing* → Phase 2 ships behavior-parity first, before
  any playbook exists.
- *Verifier false-positives* (stripping legit numbers) → start lenient,
  tolerance-based, telemetry-tuned before going strict.
- *DSL too rigid for some agent* → it simply stays guarded autonomy; playbooks are
  opt-in.
- *Compaction cost/quality on tiny models* → off by default ≤2B; trimming (cheap,
  deterministic) is the primary path.
- *Tag convention vs existing prompts* → the parser still accepts bare JSON, so the
  switch is non-breaking; prompts move to tags gradually.

## Success criteria

- Eval-harness reliability score defined and ≥ an agreed bar (set after a Phase-1
  baseline) for each pipeline agent.
- No malformed-tool-call user-visible failures on the golden set.
- Measurable prefill reduction on long sessions from Context Budgeter.
- Pipeline agents (Money Coach / Email Triage / Daily Briefing) complete their full
  flow without early-quit or fabricated numbers on the golden set.
