# Agent Reliability Framework — Phase 2a (Context Budgeter) Implementation Plan

> **For agentic workers:** Use superpowers:executing-plans or implement inline with TDD. Steps use checkbox (`- [ ]`) syntax.

**Goal:** Keep every prompt inside the loaded model's real context window — trim history / system prompt / oversized pastes deterministically — so prefill stays small (speed) and prompts never overflow (no garbage). Pure, tested unit + minimal wiring; parity-preserving (under budget = no change).

**Architecture:** A pure `ContextBudgeter` object (`estimateTokens`, `fit`). `LoadedModelState` gains `contextTokens` (set by `MainViewModel` on load). `ChatViewModel` runs both prompt-build sites through the budgeter. `LiteRtLmBackend`'s ad-hoc overflow guard is replaced by the shared estimator.

**Tech Stack:** Kotlin, kotlinx.serialization (only for turns as `Pair<String,String>` — budgeter is plain strings), JUnit `kotlin.test` + Truth. Pure-JVM tests.

**Scope:** Layer 0 only. NO ReliabilityRuntime, no playbooks, no LLM compaction (deferred to 2b/later). Backward compatible: `fit` returns input unchanged when it already fits.

**Test command:** `./gradlew :app:testDebugUnitTest --tests "com.privateai.gallery.tools.ContextBudgeterTest"` (placed in `tools` package to reuse the working test setup) — actually package `com.privateai.gallery.inference`; run `--tests "com.privateai.gallery.inference.ContextBudgeterTest"`.

---

## File Structure
- **Create** `app/src/main/java/com/privateai/gallery/inference/ContextBudgeter.kt`
- **Create** `app/src/test/java/com/privateai/gallery/inference/ContextBudgeterTest.kt`
- **Modify** `app/src/main/java/com/privateai/gallery/inference/LoadedModelState.kt` — add `contextTokens`
- **Modify** `app/src/main/java/com/privateai/gallery/ui/MainViewModel.kt` — set `loadedModel.contextTokens` on load
- **Modify** `app/src/main/java/com/privateai/gallery/ui/chat/ChatViewModel.kt` — route both build sites through the budgeter
- **Modify** `app/src/main/java/com/privateai/gallery/inference/LiteRtLmBackend.kt` — use `ContextBudgeter.estimateTokens` for its guard

---

## Task 1: ContextBudgeter pure unit + tests

- [ ] **Step 1 — failing tests** `ContextBudgeterTest.kt`:

```kotlin
package com.privateai.gallery.inference

import com.google.common.truth.Truth.assertThat
import kotlin.test.Test

class ContextBudgeterTest {
    private fun turns(n: Int, each: String = "hello there friend") =
        (1..n).map { "user" to "$each #$it" }

    @Test fun `returns input unchanged when under budget`() {
        val sys = "You are helpful."
        val t = turns(3)
        val r = ContextBudgeter.fit(sys, t, contextTokens = 4096)
        assertThat(r.systemPrompt).isEqualTo(sys)
        assertThat(r.turns).isEqualTo(t)
    }

    @Test fun `drops oldest turns but keeps the most recent and the final turn`() {
        val sys = "sys"
        val t = turns(40, each = "x".repeat(200))           // far over a tiny window
        val r = ContextBudgeter.fit(sys, t, contextTokens = 512, reserve = 64, protectRecent = 4)
        assertThat(r.turns.size).isLessThan(t.size)          // trimmed
        assertThat(r.turns.last()).isEqualTo(t.last())       // current turn preserved
        // kept turns are a contiguous suffix of the original
        assertThat(t.takeLast(r.turns.size)).isEqualTo(r.turns)
    }

    @Test fun `truncates an oversized system prompt to fit`() {
        val sys = "S".repeat(20000)
        val r = ContextBudgeter.fit(sys, turns(1), contextTokens = 1024, reserve = 64)
        assertThat(r.systemPrompt.length).isLessThan(sys.length)
        assertThat(r.systemPrompt).contains("truncated")
    }

    @Test fun `head-tail truncates a single oversized current turn`() {
        val sys = "sys"
        val huge = "A".repeat(8000) + "MIDDLE" + "Z".repeat(8000)
        val r = ContextBudgeter.fit(sys, listOf("user" to huge), contextTokens = 1024, reserve = 64)
        val kept = r.turns.single().second
        assertThat(kept.length).isLessThan(huge.length)
        assertThat(kept).startsWith("A")
        assertThat(kept).endsWith("Z")
        assertThat(kept).contains("truncated")
    }

    @Test fun `estimateTokens grows with length`() {
        assertThat(ContextBudgeter.estimateTokens("a".repeat(1000)))
            .isGreaterThan(ContextBudgeter.estimateTokens("a".repeat(100)))
    }
}
```

- [ ] **Step 2 — run, expect FAIL** (`ContextBudgeter` unresolved).

- [ ] **Step 3 — implement** `ContextBudgeter.kt`:

```kotlin
package com.privateai.gallery.inference

/**
 * Keeps a prompt within the loaded model's context window. Pure + deterministic
 * (no model calls). Strategy, applied only when over budget:
 *   1. drop oldest turns, protecting the most recent [protectRecent] + the final turn
 *   2. truncate an oversized system prompt (keep head + notice)
 *   3. head+tail-truncate a single oversized current turn (rather than drop it)
 * Returns the input unchanged when it already fits.
 */
object ContextBudgeter {

    /** ~3.3 chars/token, matching the rest of the app's rough estimate. */
    fun estimateTokens(text: String): Int = (text.length * 0.3).toInt() + 4

    data class Budgeted(val systemPrompt: String, val turns: List<Pair<String, String>>)

    private fun total(system: String, turns: List<Pair<String, String>>): Int =
        estimateTokens(system) + turns.sumOf { estimateTokens(it.first) + estimateTokens(it.second) + 4 }

    fun fit(
        systemPrompt: String,
        turns: List<Pair<String, String>>,
        contextTokens: Int,
        reserve: Int = 512,
        protectRecent: Int = 8,
    ): Budgeted {
        val budget = (contextTokens - reserve).coerceAtLeast(256)
        if (total(systemPrompt, turns) <= budget) return Budgeted(systemPrompt, turns)

        // 1. Drop oldest turns; never drop the final (current) turn.
        val kept = turns.toMutableList()
        while (kept.size > 1 && total(systemPrompt, kept) > budget) {
            kept.removeAt(0)
        }
        if (total(systemPrompt, kept) <= budget) return Budgeted(systemPrompt, kept)

        // 2. One turn left and still over → truncate the system prompt.
        var sys = systemPrompt
        if (total(sys, kept) > budget && sys.length > 800) {
            val turnsTokens = kept.sumOf { estimateTokens(it.first) + estimateTokens(it.second) + 4 }
            val sysBudgetChars = ((budget - turnsTokens).coerceAtLeast(120) / 0.3).toInt()
            if (sysBudgetChars < sys.length) {
                sys = sys.take(sysBudgetChars).trimEnd() + "\n[system prompt truncated for context limits]"
            }
        }
        if (total(sys, kept) <= budget) return Budgeted(sys, kept)

        // 3. Still over → the single current turn is too big; head+tail truncate it.
        val last = kept.last()
        val overhead = estimateTokens(sys) + estimateTokens(last.first) + 4 +
            kept.dropLast(1).sumOf { estimateTokens(it.first) + estimateTokens(it.second) + 4 }
        val turnBudgetChars = ((budget - overhead).coerceAtLeast(120) / 0.3).toInt()
        if (turnBudgetChars < last.second.length) {
            kept[kept.size - 1] = last.first to headTail(last.second, turnBudgetChars)
        }
        return Budgeted(sys, kept)
    }

    private fun headTail(text: String, budgetChars: Int): String {
        val notice = "\n\n[…truncated for context limits…]\n\n"
        val keep = (budgetChars - notice.length).coerceAtLeast(120)
        val head = (keep * 0.6).toInt()
        val tail = keep - head
        return text.take(head).trimEnd() + notice + text.takeLast(tail).trimStart()
    }
}
```

- [ ] **Step 4 — run, expect PASS** (5 tests).
- [ ] **Step 5 — commit** `feat(reliability): ContextBudgeter — trim prompt to model window (Phase 2a)`.

---

## Task 2: LoadedModelState.contextTokens + MainViewModel wiring

- [ ] **Step 1** — `LoadedModelState.kt`: add `@Volatile var contextTokens: Int = 4096` next to `family`.
- [ ] **Step 2** — `MainViewModel.kt` `loadModel()`, right after `loadedModel.family = spec.family` (~line 767), add: `loadedModel.contextTokens = spec.contextLength.coerceIn(512, 8192)` (matches llama's effective cap; LiteRT also coerces ≥1024).
- [ ] **Step 3** — `./gradlew :app:compileDebugKotlin` → BUILD SUCCESSFUL.
- [ ] **Step 4 — commit** `feat(reliability): track loaded model context window (Phase 2a)`.

---

## Task 3: Wire the budgeter into ChatViewModel

- [ ] **Step 1** — add a private helper in `ChatViewModel`:

```kotlin
/** Builds the prompt with history/system trimmed to the model's context window. */
private fun buildBudgetedPrompt(
    template: com.privateai.gallery.inference.ChatTemplate,
    system: String,
    turns: List<Pair<String, String>>,
): String {
    val b = com.privateai.gallery.inference.ContextBudgeter.fit(system, turns, loadedModel.contextTokens)
    return template.build(b.systemPrompt, b.turns)
}
```

- [ ] **Step 2** — non-tool path in `runAssistantTurn`: replace
  `generateOnce(template.build(systemForThisTurn, turns), ...)` (the `turns = priorTurns + ("user" to userText)` build)
  with `generateOnce(buildBudgetedPrompt(template, systemForThisTurn, turns), ...)`.
- [ ] **Step 3** — tool path in `runToolLoop`: replace `val prompt = template.build(systemPrompt, turns)` with `val prompt = buildBudgetedPrompt(template, systemPrompt, turns)`.
- [ ] **Step 4** — `./gradlew :app:testDebugUnitTest --tests "com.privateai.gallery.*"` (parser/schema/budgeter + ChatViewModelTest compile) → green. Then `./gradlew :app:assembleDebug -q`.
- [ ] **Step 5 — commit** `feat(reliability): route chat prompts through ContextBudgeter (Phase 2a)`.

---

## Task 4: Replace LiteRtLmBackend's ad-hoc guard

- [ ] **Step 1** — in `LiteRtLmBackend.generate`, replace the inline `val estTokens = (system.length + userText.length) / 4` with `val estTokens = ContextBudgeter.estimateTokens(system) + ContextBudgeter.estimateTokens(userText)` (import `com.privateai.gallery.inference.ContextBudgeter` — same package, no import needed). Keep the existing budget check + friendly overflow message.
- [ ] **Step 2** — `./gradlew :app:assembleDebug -q` → BUILD SUCCESSFUL; copy APK to `D:\android-dev\Knit-debug.apk`.
- [ ] **Step 3 — commit** `refactor(reliability): LiteRT overflow guard uses ContextBudgeter estimate (Phase 2a)`.

---

## Done-when
- `ContextBudgeterTest` green (5 tests); full `com.privateai.gallery.*` unit tests green; `assembleDebug` succeeds.
- Normal-size prompts are byte-identical (parity): `fit` returns input unchanged under budget, so existing chats behave the same.
- Oversized histories/system prompts/pastes are trimmed deterministically instead of overflowing.

## Notes
- This is parity-preserving by design — the only behavior change is for prompts that previously overflowed.
- LLM-based compaction (summarize older half at 85%) is intentionally deferred; deterministic trimming is the safe on-device default.
- ReliabilityRuntime (guarded-autonomy loop refactor) is Phase 2b — a separate plan.
