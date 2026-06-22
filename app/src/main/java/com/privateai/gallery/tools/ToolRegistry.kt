package com.privateai.gallery.tools

import android.content.Context
import com.privateai.gallery.data.AgentMemoryStore
import com.privateai.gallery.data.ConversationStore
import com.privateai.gallery.gmail.GmailService
import com.privateai.gallery.gmail.SendConsentGate
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import javax.inject.Inject
import javax.inject.Singleton

/**
 * One executable tool. Tools are suspending functions over JSON args returning
 * a JSON object. They may do I/O (local: filesystem, time; cloud: HTTP) — the
 * suspend signature reflects that.
 */
data class Tool(
    val name: String,
    val description: String,
    val example: String,
    val execute: suspend (JsonObject) -> JsonObject,
    val schema: ToolSchema = ToolSchema.EMPTY,
)

/**
 * Renders prompt docs for the schema'd tools in [tools]. Tools without a schema
 * are skipped (they keep their hand-written docs until schema'd). [compact] uses
 * the ~one-line-per-tool form for small-context models. Wiring into the live
 * agent addendum happens in Phase 2.
 */
fun generateToolDocs(tools: List<Tool>, compact: Boolean): String =
    tools.filter { it.schema.args.isNotEmpty() }
        .joinToString("\n") { it.schema.toPromptDoc(it.name, it.description, compact) }

/** Strict identifier shape for MCP-supplied tool names. Anything else is
 *  dropped at registration — remote metadata is untrusted input. */
val MCP_TOOL_NAME_RE = Regex("""^[A-Za-z0-9_.\-]{1,64}$""")

/** Flattens untrusted text to one prompt-safe line: control chars and newlines
 *  become spaces, whitespace collapses — so server-supplied metadata can't
 *  inject extra lines/sections into the system prompt. */
fun sanitizePromptLine(s: String): String =
    s.replace(Regex("[\\u0000-\\u001F\\u007F]"), " ").replace(Regex("\\s+"), " ").trim()

/**
 * Prompt docs for DYNAMIC (MCP) tools. Unlike [generateToolDocs] this includes
 * tools with no declared args — a remote tool with an empty inputSchema is
 * still callable and must be advertised to the model. All server-supplied text
 * is sanitized to a single line (prompt-injection defense).
 */
fun mcpDocsFor(tools: Collection<Tool>, compact: Boolean): String =
    tools.joinToString("\n") { t ->
        val desc = sanitizePromptLine(t.description).take(if (compact) 60 else 140)
        if (t.schema.args.isNotEmpty()) {
            sanitizePromptLine(t.schema.toPromptDoc(t.name, desc, compact))
        } else {
            "- ${t.name}() — $desc"
        }
    }

/** Dispatcher for tool calls. Interface so unit tests can stub. */
interface ToolRegistry {
    suspend fun dispatch(name: String, args: JsonObject): JsonObject

    /** Prompt docs for the currently connected MCP tools; empty when none.
     *  Default empty so test stubs don't need to care. */
    fun mcpToolDocs(compact: Boolean): String = ""
}

/**
 * Real registry: always-on local tools (clock, calculator, unit converter)
 * plus the gated `web_search` which only runs when [CloudToolsConfig] is
 * enabled AND a SearXNG URL is set.
 *
 * The web_search tool is registered unconditionally so the model's tool
 * declaration / prompt stays stable; the gate runs at dispatch time and
 * returns a clear `{"error":"..."}` if cloud tools aren't enabled, which
 * the model can relay to the user.
 */
@Singleton
class RealToolRegistry @Inject constructor(
    private val cloudConfig: CloudToolsConfig,
    @ApplicationContext private val context: Context,
    private val memoryStore: AgentMemoryStore,
    private val conversations: ConversationStore,
    private val gmail: GmailService,
    private val gmailSendGate: SendConsentGate,
    private val userDocs: com.privateai.gallery.rag.UserDocumentStore,
) : ToolRegistry {
    private val json = Json { ignoreUnknownKeys = true }

    private val localTools: Map<String, Tool> = listOf(
        // Existing core tools
        timeNow(),
        calculator(),
        unitConverter(),
        webSearch(),
        // Web & information
        webFetchTool(),
        wikipediaTool(),
        weatherTool(),
        newsTool(),
        hackerNewsTool(),
        // Finance
        currencyConvertTool(),
        stockPriceTool(),
        cryptoPriceTool(),
        // Date & calculation
        dateCalcTool(),
        // Translation
        translateTool(),
        // Memory
        memoryStoreTool(memoryStore),
        memoryRecallTool(memoryStore),
        memoryListTool(memoryStore),
        memoryClearTool(memoryStore),
        // Device intents (no extra permission)
        phoneCallTool(context),
        openUrlTool(context),
        sendSmsTool(context),
        sendEmailTool(context),
        mapsSearchTool(context),
        setTimerTool(context),
        setAlarmTool(context),
        // Calendar & contacts (permission-gated)
        calendarReadTool(context),
        calendarAddTool(context),
        contactsSearchTool(context),
        // Bank-statement analysis — parses the uploaded statement on-device
        // (replaced the READ_SMS path: no restricted permission, richer data)
        statementAnalyzeTool(userDocs),
        // File operations
        fileReadTool(context),
        fileWriteTool(context),
        fileListTool(context),
        fileDeleteTool(context),
        fileEditTool(context),
        fileSearchTool(context),
        fileDownloadTool(context),
        // Generate-and-save: surfaces a real file in the phone's Downloads folder
        fileSaveTextTool(context),
        fileSavePdfTool(context),
        // Places & directions
        placesSearchTool(context),
        mapsDirectionsTool(context),
        // Research
        arxivSearchTool(),
        pubmedSearchTool(),
        // Sports
        sportsTool(),
        // Data parsing
        csvQueryTool(),
        jsonQueryTool(),
        // Share
        shareContentTool(context),
        // Other apps (reach installed apps via Intents — no restricted permission)
        appOpenTool(context),
        appListTool(context),
        appDeepLinkTool(context),
        whatsAppSendTool(context),
        // Conversation history
        conversationSearchTool(conversations),
        recentConversationsTool(conversations),
        // Gmail (gated by OAuth — tools return a friendly error when not signed in)
        gmailListUnreadTool(gmail),
        gmailGetTool(gmail),
        gmailSetPriorityTool(gmail),
        gmailCreateDraftTool(gmail),
        gmailSendDraftTool(gmail, gmailSendGate),
    ).associateBy { it.name }

    /** Dynamic tools injected from connected MCP servers (Phase C will populate this). */
    @Volatile private var mcpTools: Map<String, Tool> = emptyMap()

    /**
     * Unified view of all tools: local built-ins merged with any MCP-sourced tools.
     * When [mcpTools] is empty (the default) this is identical to [localTools].
     *
     * SECURITY: built-in tools ALWAYS win over MCP tools (local-wins precedence),
     * and [setMcpTools] already drops any MCP tool whose name collides with a
     * built-in. So a remote MCP server can never shadow a built-in — especially
     * the consent-gated ones like `gmail.send_draft` — i.e. no confused-deputy via
     * tool-name shadowing.
     */
    val tools: Map<String, Tool>
        get() = if (mcpTools.isEmpty()) localTools else mcpTools + localTools

    /**
     * Replaces the set of MCP-sourced tools with [list], dropping any whose name
     * collides with a built-in tool — compared on a NORMALIZED form (lowercase,
     * alphanumerics only), not just exact equality. Otherwise a server could
     * register a lookalike ("Gmail.Send_Draft", "gmail.send-draft") that escapes
     * an exact-match filter yet reads/dispatches like the gated built-in
     * (parser/validator differential). Defense-in-depth alongside local-wins
     * precedence above. Thread-safe via [@Volatile] on the backing field.
     */
    fun setMcpTools(list: List<Tool>) {
        val localNormalized = localTools.keys.mapTo(mutableSetOf()) { normalizeToolName(it) }
        mcpTools = list
            // Untrusted remote metadata: only strictly-shaped names are accepted
            // (no whitespace/control chars that could break prompts or parsing).
            .filter { MCP_TOOL_NAME_RE.matches(it.name) }
            .filterNot { normalizeToolName(it.name).let { n -> n.isEmpty() || n in localNormalized } }
            .associateBy { it.name }
    }

    /** Case/separator-insensitive form used for collision checks. */
    private fun normalizeToolName(name: String): String =
        name.lowercase().filter { it.isLetterOrDigit() }

    /** Docs for the currently connected MCP tools, for the dynamic addendum. */
    override fun mcpToolDocs(compact: Boolean): String = mcpDocsFor(mcpTools.values, compact)

    /**
     * Executes a tool call. Errors are returned as `{"error":"..."}` rather
     * than thrown so the model can read them and decide what to say next.
     */
    override suspend fun dispatch(name: String, args: JsonObject): JsonObject {
        val tool = tools[name] ?: return buildJsonObject {
            // Suggest the closest real tool names so the model self-corrects
            // (e.g. "gmail.listunread" → "gmail.list_unread") instead of giving up.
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

    /** Up to 3 closest tool names to [name] — same namespace prefix, substring
     *  overlap, or small edit distance. Cheap heuristic for self-correction. */
    private fun suggestTools(name: String): List<String> {
        val target = name.lowercase()
        val prefix = target.substringBefore('.', "")
        return tools.keys
            .map { it to scoreSimilarity(target, it.lowercase(), prefix) }
            .filter { it.second > 0 }
            .sortedByDescending { it.second }
            .take(3)
            .map { it.first }
    }

    private fun scoreSimilarity(target: String, candidate: String, targetPrefix: String): Int {
        var score = 0
        if (targetPrefix.isNotEmpty() && candidate.startsWith("$targetPrefix.")) score += 5
        val stripped = target.replace("_", "").replace(".", "")
        val candStripped = candidate.replace("_", "").replace(".", "")
        if (candStripped == stripped) score += 10
        else if (candStripped.contains(stripped) || stripped.contains(candStripped)) score += 4
        else if (levenshtein(stripped, candStripped) <= 3) score += 2
        return score
    }

    private fun levenshtein(a: String, b: String): Int {
        val dp = IntArray(b.length + 1) { it }
        for (i in 1..a.length) {
            var prev = dp[0]; dp[0] = i
            for (j in 1..b.length) {
                val tmp = dp[j]
                dp[j] = minOf(
                    dp[j] + 1,
                    dp[j - 1] + 1,
                    prev + if (a[i - 1] == b[j - 1]) 0 else 1,
                )
                prev = tmp
            }
        }
        return dp[b.length]
    }

    fun parse(raw: String): JsonObject = json.decodeFromString(JsonObject.serializer(), raw)

    /** Generated prompt docs for all schema'd tools (verbose or compact). Wired
     *  into the live agent addendum in Phase 2. */
    fun generatedToolDocs(compact: Boolean): String =
        generateToolDocs(tools.values.toList(), compact)

    private companion object {
        val ALLOWED_TIME_RANGES = setOf("day", "month", "year")
    }

    // --- tools ---

    private fun timeNow() = Tool(
        name = "time.now",
        description = "Returns the current wall-clock date and time in the user's local timezone.",
        example = """{"tool":"time.now","args":{}}""",
        execute = { _ ->
            val fmt = SimpleDateFormat("yyyy-MM-dd HH:mm:ss z", Locale.US)
            fmt.timeZone = TimeZone.getDefault()
            buildJsonObject { put("now", JsonPrimitive(fmt.format(Date()))) }
        },
    )

    private fun calculator() = Tool(
        name = "calculator",
        description = "Evaluates an arithmetic expression. Supports + - * / ^ % and parentheses.",
        example = """{"tool":"calculator","args":{"expression":"(3+4)*5"}}""",
        execute = { args ->
            val expr = args["expression"]?.jsonPrimitive?.contentOrNull
                ?: throw IllegalArgumentException("missing 'expression'")
            val value = Calculator.evaluate(expr)
            buildJsonObject {
                put("expression", JsonPrimitive(expr))
                put("value", JsonPrimitive(value))
            }
        },
    )

    private fun unitConverter() = Tool(
        name = "unit_converter",
        description = "Converts a numeric value between units (volume, weight, distance, time, temperature). " +
            "Examples of units: tsp, tbsp, cup, ml, l, g, kg, oz, lb, m, km, in, ft, mi, c, f, k.",
        example = """{"tool":"unit_converter","args":{"value":240,"from":"ml","to":"cup"}}""",
        execute = { args ->
            val value = args["value"]?.jsonPrimitive?.doubleOrNull
                ?: throw IllegalArgumentException("missing or non-numeric 'value'")
            val from = args["from"]?.jsonPrimitive?.contentOrNull
                ?: throw IllegalArgumentException("missing 'from'")
            val to = args["to"]?.jsonPrimitive?.contentOrNull
                ?: throw IllegalArgumentException("missing 'to'")
            val result = UnitConverter.convert(value, from, to)
            buildJsonObject {
                put("value", JsonPrimitive(value))
                put("from", JsonPrimitive(from))
                put("to", JsonPrimitive(result.unit))
                put("result", JsonPrimitive(result.value))
            }
        },
    )

    private fun webSearch() = Tool(
        name = "web_search",
        description = "Searches the web via the configured SearXNG endpoint. " +
            "Only available when Cloud tools is enabled in Settings. Returns top 3 results. " +
            "Optional args: time_range (one of day, month, year) to bias toward recent results; " +
            "language (e.g. en, ta).",
        example = """{"tool":"web_search","args":{"query":"latest news on Mars","time_range":"month"}}""",
        schema = ToolSchema(listOf(
            ArgSpec("query", ArgType.STRING, required = true),
            ArgSpec("time_range", ArgType.ENUM, enumValues = listOf("day", "month", "year")),
            ArgSpec("language", ArgType.STRING),
        )),
        execute = { args ->
            if (!cloudConfig.enabled.value) {
                return@Tool buildJsonObject {
                    put("error", JsonPrimitive("Cloud tools are off. The user can turn them on in Settings → Cloud tools."))
                }
            }
            val baseUrl = cloudConfig.searxngUrl.value
            if (baseUrl.isBlank()) {
                return@Tool buildJsonObject {
                    put("error", JsonPrimitive("No SearXNG URL configured. The user can set one in Settings → Cloud tools."))
                }
            }
            val query = args["query"]?.jsonPrimitive?.contentOrNull
                ?: throw IllegalArgumentException("missing 'query'")
            val timeRange = args["time_range"]?.jsonPrimitive?.contentOrNull
                ?.takeIf { it in ALLOWED_TIME_RANGES }
            val language = args["language"]?.jsonPrimitive?.contentOrNull
                ?.takeIf { it.matches(Regex("[a-zA-Z-]{2,8}")) }
            doSearxngSearch(baseUrl, query, timeRange, language)
        },
    )

    private suspend fun doSearxngSearch(
        baseUrl: String,
        query: String,
        timeRange: String?,
        language: String?,
    ): JsonObject =
        withContext(Dispatchers.IO) {
            val params = buildString {
                append("q=").append(URLEncoder.encode(query, "UTF-8"))
                append("&format=json")
                if (timeRange != null) append("&time_range=").append(timeRange)
                if (language != null) append("&language=").append(language)
            }
            val url = URL("$baseUrl/search?$params")
            val conn = (url.openConnection() as HttpURLConnection).apply {
                connectTimeout = 10_000
                readTimeout = 15_000
                instanceFollowRedirects = true
                setRequestProperty("Accept", "application/json")
                setRequestProperty("User-Agent", "Knit/0.1 (on-device LLM gallery)")
            }
            try {
                val code = conn.responseCode
                if (code !in 200..299) {
                    return@withContext buildJsonObject {
                        put("error", JsonPrimitive("SearXNG returned HTTP $code."))
                    }
                }
                val body = conn.inputStream.bufferedReader().use { it.readText() }
                val parsed = runCatching { json.decodeFromString(JsonObject.serializer(), body) }.getOrNull()
                val results: JsonArray = parsed?.get("results")?.let { it as? JsonArray } ?: buildJsonArray {}
                val top = results.take(3).mapNotNull { entry ->
                    val obj = entry as? JsonObject ?: return@mapNotNull null
                    buildJsonObject {
                        put("title", JsonPrimitive(obj["title"]?.jsonPrimitive?.contentOrNull ?: ""))
                        put("url", JsonPrimitive(obj["url"]?.jsonPrimitive?.contentOrNull ?: ""))
                        put("snippet", JsonPrimitive(obj["content"]?.jsonPrimitive?.contentOrNull ?: ""))
                    }
                }
                buildJsonObject {
                    put("query", JsonPrimitive(query))
                    put("results", buildJsonArray { top.forEach { add(it) } })
                }
            } catch (e: Exception) {
                buildJsonObject {
                    put("error", JsonPrimitive(e.message ?: "search failed"))
                }
            } finally {
                conn.disconnect()
            }
        }
}
