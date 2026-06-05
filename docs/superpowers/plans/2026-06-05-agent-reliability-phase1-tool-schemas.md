# Agent Reliability Framework — Phase 1 (Tool Schema Foundation) Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Make on-device tool calls robust by construction — typed tool schemas with validation/coercion + structured errors, a hardened multi-format tool-call parser, and a generated tool-docs builder — without breaking any existing agent or tool.

**Architecture:** Add an optional `ToolSchema` to each `Tool`. `RealToolRegistry.dispatch` validates/coerces args against the schema before executing and returns a machine-actionable error on failure. The existing `ToolCallParser` is hardened in place (same public API) to accept the many shapes small models emit. A `generatedToolDocs()` builder renders the prompt cheat-sheet from schemas (verbose + ultra-compact). Backward compatible: a `Tool` with no schema skips validation; bare-JSON tool calls still parse.

**Tech Stack:** Kotlin, kotlinx.serialization JSON, JUnit (`kotlin.test`) + Google Truth, Gradle. Pure-JVM unit tests (no device, no Hilt/Context).

**Scope note (deviation from spec packaging):** Phase 1 artifacts live in the existing `com.privateai.gallery.tools` package (next to `Tool`/`ToolRegistry`) for cohesion — `ToolSchema` is used directly by `Tool`. The dedicated `agent.reliability` package arrives in Phase 2 with the runtime. Live wiring of generated docs into `ON_DEVICE_TOOLS_ADDENDUM` is deferred to Phase 2 (when the Context Budgeter picks verbose vs compact); Phase 1 lands and tests the generator and keeps the static addendum so the ~42 un-schema'd tools keep their docs.

**Test command (all tasks):**
```
./gradlew :app:testDebugUnitTest --tests "com.privateai.gallery.tools.*"
```
Run a single class with e.g. `--tests "com.privateai.gallery.tools.ToolSchemaTest"`.

---

## File Structure

- **Create** `app/src/main/java/com/privateai/gallery/tools/ToolSchema.kt` — `ArgType`, `ArgSpec`, `ToolSchema`, `CoerceResult`, `validateAndCoerce`, `invalidArgsError`, `toPromptDoc`.
- **Create** `app/src/test/java/com/privateai/gallery/tools/ToolSchemaTest.kt` — validation/coercion/docs tests.
- **Create** `app/src/test/java/com/privateai/gallery/tools/ToolCallParserTest.kt` — parser format tests.
- **Modify** `app/src/main/java/com/privateai/gallery/tools/ToolRegistry.kt` — add `schema` to `Tool`; validate in `dispatch`; add `generatedToolDocs`.
- **Modify** `app/src/main/java/com/privateai/gallery/tools/ToolCallParser.kt` — harden internals (keep `Call`, `parse`, `looksLikeBrokenToolCall` API).
- **Modify** `app/src/main/java/com/privateai/gallery/tools/GmailTools.kt` — schemas for the 5 `gmail.*` tools.
- **Modify** `app/src/main/java/com/privateai/gallery/tools/SmsTools.kt` — schema for `sms.read_transactions`.
- **Modify** `app/src/main/java/com/privateai/gallery/tools/CalendarTools.kt` — schema for `calendar_read`.

---

## Task 1: ToolSchema types + validateAndCoerce (happy path)

**Files:**
- Create: `app/src/main/java/com/privateai/gallery/tools/ToolSchema.kt`
- Test: `app/src/test/java/com/privateai/gallery/tools/ToolSchemaTest.kt`

- [ ] **Step 1: Write the failing test**

Create `app/src/test/java/com/privateai/gallery/tools/ToolSchemaTest.kt`:

```kotlin
package com.privateai.gallery.tools

import com.google.common.truth.Truth.assertThat
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.int
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.double
import kotlinx.serialization.json.jsonPrimitive
import kotlin.test.Test

class ToolSchemaTest {

    private fun ok(r: CoerceResult): JsonObject =
        (r as CoerceResult.Ok).args

    @Test
    fun `coerces string-typed numbers and bools to typed json`() {
        val schema = ToolSchema(listOf(
            ArgSpec("days", ArgType.INT, required = true),
            ArgSpec("ratio", ArgType.NUMBER),
            ArgSpec("flag", ArgType.BOOL),
            ArgSpec("name", ArgType.STRING),
        ))
        val raw = buildJsonObject {
            put("days", JsonPrimitive("365"))   // string -> int
            put("ratio", JsonPrimitive("12.5"))  // string -> number
            put("flag", JsonPrimitive("true"))   // string -> bool
            put("name", JsonPrimitive("Folk"))
        }
        val args = ok(schema.validateAndCoerce(raw))
        assertThat(args["days"]!!.jsonPrimitive.int).isEqualTo(365)
        assertThat(args["ratio"]!!.jsonPrimitive.double).isEqualTo(12.5)
        assertThat(args["flag"]!!.jsonPrimitive.boolean).isTrue()
        assertThat(args["name"]!!.jsonPrimitive.content).isEqualTo("Folk")
    }

    @Test
    fun `passes through unknown keys unchanged`() {
        val schema = ToolSchema(listOf(ArgSpec("a", ArgType.STRING)))
        val raw = buildJsonObject {
            put("a", JsonPrimitive("x"))
            put("extra", JsonPrimitive("keep me"))
        }
        val args = ok(schema.validateAndCoerce(raw))
        assertThat(args["extra"]!!.jsonPrimitive.content).isEqualTo("keep me")
    }
}
```

- [ ] **Step 2: Run test to verify it fails**

Run: `./gradlew :app:testDebugUnitTest --tests "com.privateai.gallery.tools.ToolSchemaTest"`
Expected: FAIL — `ToolSchema`, `ArgSpec`, `ArgType`, `CoerceResult` unresolved.

- [ ] **Step 3: Write minimal implementation**

Create `app/src/main/java/com/privateai/gallery/tools/ToolSchema.kt`:

```kotlin
package com.privateai.gallery.tools

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonPrimitive

/** Argument value type for a tool parameter. */
enum class ArgType { STRING, INT, NUMBER, BOOL, STRING_ARRAY, ENUM }

/**
 * One declared tool argument. [aliases] are alternative keys a model might use
 * (e.g. "id" for "ids"); [default] is applied when the arg is absent.
 */
data class ArgSpec(
    val name: String,
    val type: ArgType,
    val required: Boolean = false,
    val enumValues: List<String> = emptyList(),
    val default: JsonElement? = null,
    val aliases: List<String> = emptyList(),
    val description: String = "",
)

/** Result of validating/coercing a tool call's raw args against a [ToolSchema]. */
sealed class CoerceResult {
    data class Ok(val args: JsonObject) : CoerceResult()
    data class Invalid(val problems: List<String>) : CoerceResult()
}

/**
 * The declared argument schema for a tool. Empty schema = no validation
 * (backward compatible). [validateAndCoerce] fixes the things small models get
 * wrong: stringy numbers/bools, comma-or-single values for arrays, near-miss
 * key names, missing optionals (defaults), and reports required/enum violations.
 */
data class ToolSchema(val args: List<ArgSpec>) {

    fun validateAndCoerce(raw: JsonObject): CoerceResult {
        val problems = mutableListOf<String>()
        // Start from raw so unknown keys pass through; we overwrite known ones.
        val out = raw.toMutableMap()

        for (spec in args) {
            // Resolve the value from the canonical key or any alias.
            val aliasKey = spec.aliases.firstOrNull { raw.containsKey(it) }
            val present = raw.containsKey(spec.name) || aliasKey != null
            val rawValue: JsonElement? = raw[spec.name] ?: aliasKey?.let { raw[it] }

            // Drop alias keys so only the canonical name remains.
            spec.aliases.forEach { out.remove(it) }

            if (!present || rawValue == null) {
                when {
                    spec.default != null -> out[spec.name] = spec.default
                    spec.required -> problems += "missing required '${spec.name}'"
                    else -> out.remove(spec.name)
                }
                continue
            }

            when (val coerced = coerce(spec, rawValue)) {
                null -> problems += "'${spec.name}' must be ${describe(spec)} (got ${rawValue})"
                else -> out[spec.name] = coerced
            }
        }

        return if (problems.isEmpty()) CoerceResult.Ok(JsonObject(out))
        else CoerceResult.Invalid(problems)
    }

    private fun coerce(spec: ArgSpec, value: JsonElement): JsonElement? {
        val str = (value as? JsonPrimitive)?.content
        return when (spec.type) {
            ArgType.STRING -> if (str != null) JsonPrimitive(str) else null
            ArgType.INT -> str?.let {
                it.toLongOrNull()?.let { n -> JsonPrimitive(n) }
                    ?: it.toDoubleOrNull()?.takeIf { d -> d % 1.0 == 0.0 }?.let { d -> JsonPrimitive(d.toLong()) }
            }
            ArgType.NUMBER -> str?.toDoubleOrNull()?.let { JsonPrimitive(it) }
            ArgType.BOOL -> when (str?.lowercase()) {
                "true", "1", "yes", "y" -> JsonPrimitive(true)
                "false", "0", "no", "n" -> JsonPrimitive(false)
                else -> null
            }
            ArgType.STRING_ARRAY -> coerceArray(value)
            ArgType.ENUM -> {
                val match = spec.enumValues.firstOrNull { it.equals(str, ignoreCase = true) }
                match?.let { JsonPrimitive(it) }
            }
        }
    }

    private fun coerceArray(value: JsonElement): JsonElement {
        return when (value) {
            is JsonArray -> JsonArray(value.map { el ->
                JsonPrimitive((el as? JsonPrimitive)?.content ?: el.toString())
            })
            is JsonPrimitive -> {
                val s = value.content
                val parts = if (s.contains(",")) s.split(",").map { it.trim() }.filter { it.isNotEmpty() }
                else listOf(s)
                JsonArray(parts.map { JsonPrimitive(it) })
            }
            else -> JsonArray(emptyList())
        }
    }

    private fun describe(spec: ArgSpec): String = when (spec.type) {
        ArgType.STRING -> "a string"
        ArgType.INT -> "an integer"
        ArgType.NUMBER -> "a number"
        ArgType.BOOL -> "a boolean"
        ArgType.STRING_ARRAY -> "a string array"
        ArgType.ENUM -> "one of ${spec.enumValues.joinToString("/")}"
    }

    companion object {
        val EMPTY = ToolSchema(emptyList())
    }
}
```

- [ ] **Step 4: Run test to verify it passes**

Run: `./gradlew :app:testDebugUnitTest --tests "com.privateai.gallery.tools.ToolSchemaTest"`
Expected: PASS (2 tests).

- [ ] **Step 5: Commit**

```bash
git add app/src/main/java/com/privateai/gallery/tools/ToolSchema.kt app/src/test/java/com/privateai/gallery/tools/ToolSchemaTest.kt
git commit -m "$(cat <<'EOF'
feat(reliability): ToolSchema types + validate/coerce (Phase 1)

Co-Authored-By: Claude Opus 4.8 <noreply@anthropic.com>
EOF
)"
```

---

## Task 2: array-flex, aliases, defaults, enum, required-missing

**Files:**
- Test: `app/src/test/java/com/privateai/gallery/tools/ToolSchemaTest.kt` (add tests)
- (Implementation already written in Task 1 — these tests verify the remaining branches.)

- [ ] **Step 1: Write the failing tests**

Append to `ToolSchemaTest.kt` (inside the class):

```kotlin
    @Test
    fun `array flex turns single and comma strings into arrays`() {
        val schema = ToolSchema(listOf(ArgSpec("ids", ArgType.STRING_ARRAY)))
        val single = ok(schema.validateAndCoerce(buildJsonObject { put("ids", JsonPrimitive("a")) }))
        assertThat((single["ids"] as kotlinx.serialization.json.JsonArray).map { it.jsonPrimitive.content })
            .containsExactly("a")
        val csv = ok(schema.validateAndCoerce(buildJsonObject { put("ids", JsonPrimitive("a, b ,c")) }))
        assertThat((csv["ids"] as kotlinx.serialization.json.JsonArray).map { it.jsonPrimitive.content })
            .containsExactly("a", "b", "c").inOrder()
    }

    @Test
    fun `alias key maps to canonical name`() {
        val schema = ToolSchema(listOf(
            ArgSpec("ids", ArgType.STRING_ARRAY, aliases = listOf("id"))
        ))
        val args = ok(schema.validateAndCoerce(buildJsonObject { put("id", JsonPrimitive("x")) }))
        assertThat(args.containsKey("id")).isFalse()
        assertThat((args["ids"] as kotlinx.serialization.json.JsonArray).map { it.jsonPrimitive.content })
            .containsExactly("x")
    }

    @Test
    fun `default fills an omitted optional`() {
        val schema = ToolSchema(listOf(
            ArgSpec("days", ArgType.INT, default = JsonPrimitive(365))
        ))
        val args = ok(schema.validateAndCoerce(buildJsonObject { }))
        assertThat(args["days"]!!.jsonPrimitive.int).isEqualTo(365)
    }

    @Test
    fun `enum accepts a valid value case-insensitively and rejects others`() {
        val schema = ToolSchema(listOf(
            ArgSpec("priority", ArgType.ENUM, enumValues = listOf("high", "low", "none"))
        ))
        val good = schema.validateAndCoerce(buildJsonObject { put("priority", JsonPrimitive("HIGH")) })
        assertThat((good as CoerceResult.Ok).args["priority"]!!.jsonPrimitive.content).isEqualTo("high")
        val bad = schema.validateAndCoerce(buildJsonObject { put("priority", JsonPrimitive("urgent")) })
        assertThat(bad).isInstanceOf(CoerceResult.Invalid::class.java)
    }

    @Test
    fun `missing required arg yields Invalid with a clear problem`() {
        val schema = ToolSchema(listOf(ArgSpec("body", ArgType.STRING, required = true)))
        val r = schema.validateAndCoerce(buildJsonObject { })
        assertThat(r).isInstanceOf(CoerceResult.Invalid::class.java)
        assertThat((r as CoerceResult.Invalid).problems).contains("missing required 'body'")
    }
```

- [ ] **Step 2: Run tests to verify they pass (implementation already exists)**

Run: `./gradlew :app:testDebugUnitTest --tests "com.privateai.gallery.tools.ToolSchemaTest"`
Expected: PASS (all). If any fail, fix `coerce`/`validateAndCoerce` in `ToolSchema.kt` until green.

- [ ] **Step 3: Commit**

```bash
git add app/src/test/java/com/privateai/gallery/tools/ToolSchemaTest.kt
git commit -m "$(cat <<'EOF'
test(reliability): cover array-flex/alias/default/enum/required (Phase 1)

Co-Authored-By: Claude Opus 4.8 <noreply@anthropic.com>
EOF
)"
```

---

## Task 3: Structured invalid-args error object

**Files:**
- Modify: `app/src/main/java/com/privateai/gallery/tools/ToolSchema.kt`
- Test: `app/src/test/java/com/privateai/gallery/tools/ToolSchemaTest.kt`

- [ ] **Step 1: Write the failing test**

Append to `ToolSchemaTest.kt`:

```kotlin
    @Test
    fun `invalidArgsError builds a machine-actionable object`() {
        val schema = ToolSchema(listOf(
            ArgSpec("to", ArgType.STRING, required = true, description = "email"),
            ArgSpec("body", ArgType.STRING, required = true),
        ))
        val err = invalidArgsError("gmail.create_draft", listOf("missing required 'body'"), schema)
        assertThat(err["error"]!!.jsonPrimitive.content).isEqualTo("invalid_args")
        assertThat(err["tool"]!!.jsonPrimitive.content).isEqualTo("gmail.create_draft")
        val problems = (err["problems"] as kotlinx.serialization.json.JsonArray).map { it.jsonPrimitive.content }
        assertThat(problems).contains("missing required 'body'")
        // expected lists every declared arg
        val expected = err["expected"] as JsonObject
        assertThat(expected.keys).containsExactly("to", "body")
    }
```

- [ ] **Step 2: Run test to verify it fails**

Run: `./gradlew :app:testDebugUnitTest --tests "com.privateai.gallery.tools.ToolSchemaTest"`
Expected: FAIL — `invalidArgsError` unresolved.

- [ ] **Step 3: Write minimal implementation**

Add to `ToolSchema.kt` (top-level function, after the class):

```kotlin
/** Builds the structured error a model can self-correct from. */
fun invalidArgsError(
    toolName: String,
    problems: List<String>,
    schema: ToolSchema,
): JsonObject = buildJsonObject {
    put("error", JsonPrimitive("invalid_args"))
    put("tool", JsonPrimitive(toolName))
    put("problems", kotlinx.serialization.json.JsonArray(problems.map { JsonPrimitive(it) }))
    put("expected", buildJsonObject {
        schema.args.forEach { spec ->
            val req = if (spec.required) "" else "?"
            val type = spec.type.name.lowercase()
            put(spec.name, JsonPrimitive("$type$req"))
        }
    })
}
```

- [ ] **Step 4: Run test to verify it passes**

Run: `./gradlew :app:testDebugUnitTest --tests "com.privateai.gallery.tools.ToolSchemaTest"`
Expected: PASS.

- [ ] **Step 5: Commit**

```bash
git add app/src/main/java/com/privateai/gallery/tools/ToolSchema.kt app/src/test/java/com/privateai/gallery/tools/ToolSchemaTest.kt
git commit -m "$(cat <<'EOF'
feat(reliability): structured invalid_args error object (Phase 1)

Co-Authored-By: Claude Opus 4.8 <noreply@anthropic.com>
EOF
)"
```

---

## Task 4: toPromptDoc — verbose + ultra-compact

**Files:**
- Modify: `app/src/main/java/com/privateai/gallery/tools/ToolSchema.kt`
- Test: `app/src/test/java/com/privateai/gallery/tools/ToolSchemaTest.kt`

- [ ] **Step 1: Write the failing test**

Append to `ToolSchemaTest.kt`:

```kotlin
    @Test
    fun `toPromptDoc verbose lists params and compact is a one-liner`() {
        val schema = ToolSchema(listOf(
            ArgSpec("priority", ArgType.ENUM, required = true, enumValues = listOf("high", "low", "none")),
            ArgSpec("ids", ArgType.STRING_ARRAY, description = "message ids"),
        ))
        val verbose = schema.toPromptDoc("gmail.set_priority", "Label messages by priority", compact = false)
        assertThat(verbose).contains("gmail.set_priority")
        assertThat(verbose).contains("priority")
        assertThat(verbose).contains("high/low/none")

        val compact = schema.toPromptDoc("gmail.set_priority", "Label messages by priority", compact = true)
        // compact: single line, no newlines inside, much shorter than verbose
        assertThat(compact.trim().lines()).hasSize(1)
        assertThat(compact).contains("gmail.set_priority(")
        assertThat(compact.length).isLessThan(verbose.length)
    }
```

- [ ] **Step 2: Run test to verify it fails**

Run: `./gradlew :app:testDebugUnitTest --tests "com.privateai.gallery.tools.ToolSchemaTest"`
Expected: FAIL — `toPromptDoc` unresolved.

- [ ] **Step 3: Write minimal implementation**

Add as a member of `ToolSchema` (inside the class, before `companion object`):

```kotlin
    /**
     * Renders this tool's cheat-sheet line(s) from the schema. [compact] gives an
     * ~one-line form for small-context models; verbose lists each param.
     */
    fun toPromptDoc(toolName: String, toolDescription: String, compact: Boolean): String {
        if (compact) {
            val params = args.joinToString(",") { p ->
                val t = p.type.name.lowercase().take(3)
                if (p.required) "${p.name}:$t" else "${p.name}?:$t"
            }
            return "- $toolName($params) — ${toolDescription.take(60)}"
        }
        val sb = StringBuilder()
        sb.append("- ").append(toolName).append(": ").append(toolDescription).append('\n')
        if (args.isNotEmpty()) {
            sb.append("  args: ")
            sb.append(args.joinToString(", ") { p ->
                val req = if (p.required) "required" else "optional"
                val enum = if (p.type == ArgType.ENUM) " [${p.enumValues.joinToString("/")}]" else ""
                "${p.name} (${p.type.name.lowercase()}, $req$enum)"
            })
        }
        return sb.toString()
    }
```

- [ ] **Step 4: Run test to verify it passes**

Run: `./gradlew :app:testDebugUnitTest --tests "com.privateai.gallery.tools.ToolSchemaTest"`
Expected: PASS.

- [ ] **Step 5: Commit**

```bash
git add app/src/main/java/com/privateai/gallery/tools/ToolSchema.kt app/src/test/java/com/privateai/gallery/tools/ToolSchemaTest.kt
git commit -m "$(cat <<'EOF'
feat(reliability): generated tool docs (verbose + compact) (Phase 1)

Co-Authored-By: Claude Opus 4.8 <noreply@anthropic.com>
EOF
)"
```

---

## Task 5: Tool gains `schema`; dispatch validates

**Files:**
- Modify: `app/src/main/java/com/privateai/gallery/tools/ToolRegistry.kt` (data class `Tool` ~lines 37-42; `dispatch` ~lines 146-162)

- [ ] **Step 1: Add the `schema` field to `Tool`**

In `ToolRegistry.kt`, change the `Tool` data class:

```kotlin
data class Tool(
    val name: String,
    val description: String,
    val example: String,
    val execute: suspend (JsonObject) -> JsonObject,
    val schema: ToolSchema = ToolSchema.EMPTY,
)
```

- [ ] **Step 2: Validate in `dispatch` before executing**

Replace the body of `dispatch` (the `return try { tool.execute(args) } ...` part) so it validates first:

```kotlin
    override suspend fun dispatch(name: String, args: JsonObject): JsonObject {
        val tool = tools[name] ?: return buildJsonObject {
            val suggestions = suggestTools(name)
            val hint = if (suggestions.isNotEmpty())
                "unknown tool: $name. Did you mean: ${suggestions.joinToString(", ")}?"
            else
                "unknown tool: $name. Use one of the tools listed in your instructions."
            put("error", JsonPrimitive(hint))
        }
        // Validate/coerce args when the tool declares a schema (no schema = skip).
        val effectiveArgs = if (tool.schema.args.isEmpty()) {
            args
        } else when (val r = tool.schema.validateAndCoerce(args)) {
            is CoerceResult.Ok -> r.args
            is CoerceResult.Invalid -> return invalidArgsError(name, r.problems, tool.schema)
        }
        return try {
            tool.execute(effectiveArgs)
        } catch (e: Exception) {
            buildJsonObject { put("error", JsonPrimitive(e.message ?: "tool failed")) }
        }
    }
```

- [ ] **Step 3: Verify it compiles (no behavior change yet — all tools still schema-less)**

Run: `./gradlew :app:compileDebugKotlin`
Expected: BUILD SUCCESSFUL. (Existing tool-using agents behave identically because every `Tool` still uses `ToolSchema.EMPTY`.)

- [ ] **Step 4: Commit**

```bash
git add app/src/main/java/com/privateai/gallery/tools/ToolRegistry.kt
git commit -m "$(cat <<'EOF'
feat(reliability): dispatch validates args against tool schema (Phase 1)

Co-Authored-By: Claude Opus 4.8 <noreply@anthropic.com>
EOF
)"
```

---

## Task 6: Harden ToolCallParser — strip `<think>`, tag form, keep bare JSON

**Files:**
- Modify: `app/src/main/java/com/privateai/gallery/tools/ToolCallParser.kt`
- Test: `app/src/test/java/com/privateai/gallery/tools/ToolCallParserTest.kt`

Keep the existing public API: `data class Call(val tool: String, val args: JsonObject)`, `fun parse(rawOutput: String): Call?`, `fun looksLikeBrokenToolCall(rawOutput: String): Boolean`.

- [ ] **Step 1: Write the failing test**

Create `app/src/test/java/com/privateai/gallery/tools/ToolCallParserTest.kt`:

```kotlin
package com.privateai.gallery.tools

import com.google.common.truth.Truth.assertThat
import kotlinx.serialization.json.jsonPrimitive
import kotlin.test.Test

class ToolCallParserTest {

    @Test
    fun `parses bare json on a line`() {
        val c = ToolCallParser.parse("""{"tool":"time.now","args":{}}""")
        assertThat(c).isNotNull()
        assertThat(c!!.tool).isEqualTo("time.now")
    }

    @Test
    fun `parses tool_call tag form`() {
        val c = ToolCallParser.parse("""sure!<tool_call>{"tool":"weather","args":{"city":"Chennai"}}</tool_call>""")
        assertThat(c).isNotNull()
        assertThat(c!!.tool).isEqualTo("weather")
        assertThat(c.args["city"]!!.jsonPrimitive.content).isEqualTo("Chennai")
    }

    @Test
    fun `strips think block before the call`() {
        val raw = "<think>The user wants the time. I should call time.now.</think>\n" +
            """{"tool":"time.now","args":{}}"""
        val c = ToolCallParser.parse(raw)
        assertThat(c).isNotNull()
        assertThat(c!!.tool).isEqualTo("time.now")
    }
}
```

- [ ] **Step 2: Run test to verify it fails**

Run: `./gradlew :app:testDebugUnitTest --tests "com.privateai.gallery.tools.ToolCallParserTest"`
Expected: FAIL — the `<tool_call>` tag and `<think>` cases return null with the current parser.

- [ ] **Step 3: Write minimal implementation**

Edit `ToolCallParser.kt`. Add the regexes and a `<think>`/tag pre-pass, then run the existing extraction. Replace the `parse` function and add helpers (keep `tryDecode`, `repair`, `extractJsonObject` as they are):

```kotlin
    private val thinkRe = Regex("<think>[\\s\\S]*?</think>", RegexOption.IGNORE_CASE)
    private val toolCallTagRe = Regex("<tool_call>([\\s\\S]*?)</tool_call>", RegexOption.IGNORE_CASE)

    fun parse(rawOutput: String): Call? {
        // Strip DeepSeek-R1 style reasoning so it doesn't shadow the call.
        val noThink = rawOutput.replace(thinkRe, "").trim()

        // Prefer an explicit <tool_call>…</tool_call> tag if present.
        val tagInner = toolCallTagRe.find(noThink)?.groupValues?.get(1)?.trim()
        val source = tagInner ?: noThink

        val cleaned = source.replace(fence, "").trim()
        val candidate = extractJsonObject(cleaned) ?: return null
        return tryDecode(candidate) ?: tryDecode(repair(candidate))
    }
```

Also update `looksLikeBrokenToolCall` to account for the tag + think strip:

```kotlin
    fun looksLikeBrokenToolCall(rawOutput: String): Boolean {
        val noThink = rawOutput.replace(thinkRe, "").trim()
        val hasTag = toolCallTagRe.containsMatchIn(noThink)
        val cleaned = noThink.replace(fence, "").trim()
        if (!hasTag && !cleaned.startsWith("{")) return false
        return parse(rawOutput) == null
    }
```

- [ ] **Step 4: Run test to verify it passes**

Run: `./gradlew :app:testDebugUnitTest --tests "com.privateai.gallery.tools.ToolCallParserTest"`
Expected: PASS (3 tests).

- [ ] **Step 5: Commit**

```bash
git add app/src/main/java/com/privateai/gallery/tools/ToolCallParser.kt app/src/test/java/com/privateai/gallery/tools/ToolCallParserTest.kt
git commit -m "$(cat <<'EOF'
feat(reliability): parser strips <think> + accepts <tool_call> tag (Phase 1)

Co-Authored-By: Claude Opus 4.8 <noreply@anthropic.com>
EOF
)"
```

---

## Task 7: Parser — truncated JSON repair, key-name variance, tool-name aliases

**Files:**
- Modify: `app/src/main/java/com/privateai/gallery/tools/ToolCallParser.kt`
- Test: `app/src/test/java/com/privateai/gallery/tools/ToolCallParserTest.kt`

- [ ] **Step 1: Write the failing tests**

Append to `ToolCallParserTest.kt`:

```kotlin
    @Test
    fun `repairs an unclosed truncated tool_call`() {
        // Model ran out of tokens: tag not closed, JSON missing braces.
        val raw = """<tool_call>{"tool":"weather","args":{"city":"Chennai""""
        val c = ToolCallParser.parse(raw)
        assertThat(c).isNotNull()
        assertThat(c!!.tool).isEqualTo("weather")
        assertThat(c.args["city"]!!.jsonPrimitive.content).isEqualTo("Chennai")
    }

    @Test
    fun `accepts name and parameters key variants`() {
        val c = ToolCallParser.parse("""{"name":"time.now","parameters":{}}""")
        assertThat(c).isNotNull()
        assertThat(c!!.tool).isEqualTo("time.now")
    }

    @Test
    fun `maps a tool-name alias to canonical`() {
        val c = ToolCallParser.parse("""{"tool":"listunread","args":{"max":5}}""")
        assertThat(c).isNotNull()
        assertThat(c!!.tool).isEqualTo("gmail.list_unread")
    }
```

- [ ] **Step 2: Run tests to verify they fail**

Run: `./gradlew :app:testDebugUnitTest --tests "com.privateai.gallery.tools.ToolCallParserTest"`
Expected: FAIL — truncated repair, `name`/`parameters` variants, and alias mapping not handled.

- [ ] **Step 3: Write minimal implementation**

In `ToolCallParser.kt`:

(a) Add the alias map and a `balanceBraces` helper near the other privates:

```kotlin
    // Common model name-variants → our canonical tool names. Misses fall through
    // unchanged (dispatch then suggests near-matches).
    private val nameAliases = mapOf(
        "listunread" to "gmail.list_unread",
        "list_unread" to "gmail.list_unread",
        "setpriority" to "gmail.set_priority",
        "set_priority" to "gmail.set_priority",
        "createdraft" to "gmail.create_draft",
        "create_draft" to "gmail.create_draft",
        "senddraft" to "gmail.send_draft",
        "readsms" to "sms.read_transactions",
        "calendarread" to "calendar_read",
        "websearch" to "web_search",
        "search" to "web_search",
    )

    private fun canonicalName(name: String): String =
        nameAliases[name.lowercase().replace(".", "").replace("-", "")] ?: name

    private fun balanceBraces(input: String): String {
        var depth = 0; var inString = false; var escaped = false
        for (c in input) {
            if (escaped) { escaped = false; continue }
            if (c == '\\' && inString) { escaped = true; continue }
            if (c == '"') { inString = !inString; continue }
            if (!inString) { if (c == '{') depth++ else if (c == '}') depth-- }
        }
        val sb = StringBuilder(input)
        while (depth > 0) { sb.append('}'); depth-- }
        return sb.toString()
    }
```

(b) Update `tryDecode` to accept key variants and canonicalize the name:

```kotlin
    private fun tryDecode(candidate: String): Call? = try {
        val obj = json.decodeFromString(JsonObject.serializer(), candidate)
        val rawName = obj["tool"]?.jsonPrimitive?.content
            ?: obj["name"]?.jsonPrimitive?.content
            ?: obj["function"]?.jsonPrimitive?.content
        val args = (obj["args"] ?: obj["arguments"] ?: obj["parameters"])?.jsonObject
        if (rawName != null && args != null) Call(canonicalName(rawName), args) else null
    } catch (e: Exception) {
        null
    }
```

(c) In `parse`, when no closed tag is found but an unclosed `<tool_call>{` exists, balance it. Replace `parse` body with:

```kotlin
    fun parse(rawOutput: String): Call? {
        val noThink = rawOutput.replace(thinkRe, "").trim()

        val tagInner = toolCallTagRe.find(noThink)?.groupValues?.get(1)?.trim()
        val unclosed = if (tagInner == null) {
            Regex("<tool_call>\\s*(\\{[\\s\\S]*)", RegexOption.IGNORE_CASE)
                .find(noThink)?.groupValues?.get(1)?.trim()
        } else null
        val source = tagInner ?: unclosed ?: noThink

        val cleaned = source.replace(fence, "").trim()
        val candidate0 = extractJsonObject(cleaned)
            ?: cleaned.indexOf('{').takeIf { it >= 0 }?.let { balanceBraces(cleaned.substring(it)) }
            ?: return null
        val candidate = if (extractJsonObject(candidate0) != null) candidate0 else balanceBraces(candidate0)
        return tryDecode(candidate) ?: tryDecode(repair(candidate)) ?: tryDecode(repair(balanceBraces(candidate)))
    }
```

Ensure `import kotlinx.serialization.json.jsonObject` is present (it is used by `jsonObject`).

- [ ] **Step 4: Run tests to verify they pass**

Run: `./gradlew :app:testDebugUnitTest --tests "com.privateai.gallery.tools.ToolCallParserTest"`
Expected: PASS (all 6). If the earlier `parses bare json` / tag tests regressed, reconcile `parse` so all pass.

- [ ] **Step 5: Commit**

```bash
git add app/src/main/java/com/privateai/gallery/tools/ToolCallParser.kt app/src/test/java/com/privateai/gallery/tools/ToolCallParserTest.kt
git commit -m "$(cat <<'EOF'
feat(reliability): parser repairs truncated JSON, key variants, name aliases (Phase 1)

Co-Authored-By: Claude Opus 4.8 <noreply@anthropic.com>
EOF
)"
```

---

## Task 8: Schema the 8 high-traffic tools

**Files:**
- Modify: `app/src/main/java/com/privateai/gallery/tools/GmailTools.kt` (5 tools)
- Modify: `app/src/main/java/com/privateai/gallery/tools/SmsTools.kt` (1 tool)
- Modify: `app/src/main/java/com/privateai/gallery/tools/CalendarTools.kt` (`calendar_read`)
- Modify: `app/src/main/java/com/privateai/gallery/tools/ToolRegistry.kt` (`web_search`, in `webSearch()`)

For each tool, add a `schema = ToolSchema(listOf(...))` argument to the `Tool(...)` constructor. Do NOT change `execute` bodies — they already read args defensively, and coercion only makes their inputs cleaner.

- [ ] **Step 1: Add schemas to the Gmail tools**

In `GmailTools.kt`, add to each `Tool(...)`:

`gmailListUnreadTool`:
```kotlin
    schema = ToolSchema(listOf(
        ArgSpec("max", ArgType.INT, description = "1-25, default 10"),
        ArgSpec("query", ArgType.STRING, description = "extra Gmail search filter"),
    )),
```
`gmailGetTool`:
```kotlin
    schema = ToolSchema(listOf(
        ArgSpec("id", ArgType.STRING, required = true, description = "message id"),
    )),
```
`gmailSetPriorityTool`:
```kotlin
    schema = ToolSchema(listOf(
        ArgSpec("ids", ArgType.STRING_ARRAY, aliases = listOf("id"), description = "message ids"),
        ArgSpec("priority", ArgType.ENUM, required = true, enumValues = listOf("high", "low", "none")),
    )),
```
`gmailCreateDraftTool`:
```kotlin
    schema = ToolSchema(listOf(
        ArgSpec("body", ArgType.STRING, required = true),
        ArgSpec("to", ArgType.STRING, description = "derived from reply_to_id if omitted"),
        ArgSpec("subject", ArgType.STRING),
        ArgSpec("reply_to_id", ArgType.STRING),
    )),
```
`gmailSendDraftTool`:
```kotlin
    schema = ToolSchema(listOf(
        ArgSpec("draft_id", ArgType.STRING, required = true),
        ArgSpec("to", ArgType.STRING),
        ArgSpec("subject", ArgType.STRING),
        ArgSpec("body", ArgType.STRING),
    )),
```

Note: `gmail.set_priority` now declares `ids` as the canonical key with `id` as an alias — the existing `execute` already reads both `id` and `ids`, so coercion (single→array, `id`→`ids`) is purely additive.

- [ ] **Step 2: Add schema to the SMS tool**

In `SmsTools.kt`, add to the `Tool(...)` in `smsReadTransactionsTool`:
```kotlin
    schema = ToolSchema(listOf(
        ArgSpec("days", ArgType.INT, default = JsonPrimitive(365), description = "lookback window, max 365"),
        ArgSpec("max", ArgType.INT, description = "messages to scan"),
    )),
```
Add the import at the top of `SmsTools.kt` if missing: `import kotlinx.serialization.json.JsonPrimitive` (already present).

- [ ] **Step 3: Add schema to calendar_read**

In `CalendarTools.kt`, find `calendarReadTool` and add to its `Tool(...)`:
```kotlin
    schema = ToolSchema(listOf(
        ArgSpec("days_ahead", ArgType.INT, description = "default 7"),
        ArgSpec("max_events", ArgType.INT, description = "default 10"),
    )),
```

- [ ] **Step 4: Add schema to web_search**

In `ToolRegistry.kt`, inside `webSearch()`'s `Tool(...)`, add:
```kotlin
    schema = ToolSchema(listOf(
        ArgSpec("query", ArgType.STRING, required = true),
        ArgSpec("time_range", ArgType.ENUM, enumValues = listOf("day", "month", "year")),
        ArgSpec("language", ArgType.STRING),
    )),
```

- [ ] **Step 5: Verify the whole module compiles + existing tests pass**

Run: `./gradlew :app:testDebugUnitTest --tests "com.privateai.gallery.tools.*"`
Expected: BUILD SUCCESSFUL, all parser/schema tests PASS.

- [ ] **Step 6: Build the APK to confirm nothing broke**

Run: `./gradlew :app:assembleDebug -q`
Expected: BUILD SUCCESSFUL.

- [ ] **Step 7: Commit**

```bash
git add app/src/main/java/com/privateai/gallery/tools/GmailTools.kt app/src/main/java/com/privateai/gallery/tools/SmsTools.kt app/src/main/java/com/privateai/gallery/tools/CalendarTools.kt app/src/main/java/com/privateai/gallery/tools/ToolRegistry.kt
git commit -m "$(cat <<'EOF'
feat(reliability): schemas for the 8 high-traffic tools (Phase 1)

gmail.* (5), sms.read_transactions, calendar_read, web_search now declare typed
arg schemas, so dispatch coerces/validates their inputs (e.g. set_priority id->ids
single->array, stringy days->int). Other tools remain schema-less (no-op).

Co-Authored-By: Claude Opus 4.8 <noreply@anthropic.com>
EOF
)"
```

---

## Task 9: Generated tool-docs builder on the registry

**Files:**
- Modify: `app/src/main/java/com/privateai/gallery/tools/ToolRegistry.kt`
- Test: `app/src/test/java/com/privateai/gallery/tools/ToolSchemaTest.kt` (registry-free doc test) — actually a new small test class to avoid Hilt: `app/src/test/java/com/privateai/gallery/tools/GeneratedDocsTest.kt`

This lands the generator and proves it; **wiring it into the live `ON_DEVICE_TOOLS_ADDENDUM` is deferred to Phase 2** (Context Budgeter chooses verbose vs compact). The builder is a pure function over a list of `Tool`, so it needs no Hilt/Context.

- [ ] **Step 1: Write the failing test**

Create `app/src/test/java/com/privateai/gallery/tools/GeneratedDocsTest.kt`:

```kotlin
package com.privateai.gallery.tools

import com.google.common.truth.Truth.assertThat
import kotlinx.serialization.json.buildJsonObject
import kotlin.test.Test

class GeneratedDocsTest {

    private val sampleTools = listOf(
        Tool(
            name = "web_search", description = "Search the web", example = "",
            execute = { buildJsonObject {} },
            schema = ToolSchema(listOf(
                ArgSpec("query", ArgType.STRING, required = true),
                ArgSpec("time_range", ArgType.ENUM, enumValues = listOf("day", "month", "year")),
            )),
        ),
        Tool(
            name = "time.now", description = "Current time", example = "",
            execute = { buildJsonObject {} },
            // no schema -> excluded from generated docs
        ),
    )

    @Test
    fun `generated docs include schema'd tools only and compact is shorter`() {
        val verbose = generateToolDocs(sampleTools, compact = false)
        val compact = generateToolDocs(sampleTools, compact = true)
        assertThat(verbose).contains("web_search")
        assertThat(verbose).doesNotContain("time.now")   // no schema -> not generated
        assertThat(compact).contains("web_search(")
        assertThat(compact.length).isLessThan(verbose.length)
    }
}
```

- [ ] **Step 2: Run test to verify it fails**

Run: `./gradlew :app:testDebugUnitTest --tests "com.privateai.gallery.tools.GeneratedDocsTest"`
Expected: FAIL — `generateToolDocs` unresolved.

- [ ] **Step 3: Write minimal implementation**

Add a top-level function in `ToolRegistry.kt` (outside the class, e.g. just above `interface ToolRegistry`):

```kotlin
/**
 * Renders prompt docs for the schema'd tools in [tools]. Tools without a schema
 * are skipped (they keep their hand-written docs until schema'd). [compact] uses
 * the ~one-line-per-tool form for small-context models. Wiring into the live
 * agent addendum happens in Phase 2.
 */
fun generateToolDocs(tools: List<Tool>, compact: Boolean): String =
    tools.filter { it.schema.args.isNotEmpty() }
        .joinToString("\n") { it.schema.toPromptDoc(it.name, it.description, compact) }
```

Also expose it from `RealToolRegistry` for later use:

```kotlin
    fun generatedToolDocs(compact: Boolean): String =
        generateToolDocs(tools.values.toList(), compact)
```

- [ ] **Step 4: Run test to verify it passes**

Run: `./gradlew :app:testDebugUnitTest --tests "com.privateai.gallery.tools.GeneratedDocsTest"`
Expected: PASS.

- [ ] **Step 5: Full test sweep + build**

Run: `./gradlew :app:testDebugUnitTest --tests "com.privateai.gallery.tools.*"` then `./gradlew :app:assembleDebug -q`
Expected: all PASS, BUILD SUCCESSFUL.

- [ ] **Step 6: Commit**

```bash
git add app/src/main/java/com/privateai/gallery/tools/ToolRegistry.kt app/src/test/java/com/privateai/gallery/tools/GeneratedDocsTest.kt
git commit -m "$(cat <<'EOF'
feat(reliability): generated tool-docs builder from schemas (Phase 1)

Co-Authored-By: Claude Opus 4.8 <noreply@anthropic.com>
EOF
)"
```

---

## Done-when (Phase 1 acceptance)

- `./gradlew :app:testDebugUnitTest --tests "com.privateai.gallery.tools.*"` is green (ToolSchema, ToolCallParser, GeneratedDocs).
- `./gradlew :app:assembleDebug` succeeds; APK copied to `D:\android-dev\Knit-debug.apk`.
- The 8 tools declare schemas; `dispatch` coerces/validates them and returns `invalid_args` on bad input; all other tools/agents behave exactly as before.
- The parser handles bare JSON, `<tool_call>` tags, `<think>`-prefixed output, truncated/unclosed JSON, `name`/`parameters` key variants, and tool-name aliases.
- `generateToolDocs` produces verbose + compact docs for schema'd tools (not yet wired into the live addendum — Phase 2).

## Notes for the implementer

- **Deliberately deferred parser formats (YAGNI):** the spec listed inline
  `{"tool_call":{…}}` and `func(arg=val)` styles. Knit's agents prompt for bare
  JSON / `<tool_call>` tags, and we have no UI-action tools, so those two formats
  are omitted from Phase 1. Add them later only if telemetry shows a model
  emitting them — the parser structure (a pre-pass producing a JSON candidate
  string) makes adding a format a localized change.
- **Do not** touch `ChatViewModel`, the backends, the agent prompts, or `ON_DEVICE_TOOLS_ADDENDUM` in Phase 1. Those belong to later phases. Keeping Phase 1 to schema + parser + docs is what makes it safe.
- The Gradle daemon can OOM during dex; if a build fails with OOM, retry once. Unit-test tasks (`testDebugUnitTest`) are cheap and don't dex.
- Match existing import style in each file (kotlinx.serialization.json.* is already imported in the tool files).
