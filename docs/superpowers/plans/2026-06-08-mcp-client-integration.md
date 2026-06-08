# MCP Client Integration — Design + Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL after approval: superpowers:subagent-driven-development or executing-plans. Steps use checkbox (`- [ ]`) syntax. **Do not start coding until the user approves this plan.**

**Goal:** Let Knit agents use tools exposed by remote **MCP (Model Context Protocol)** servers — Slack, GitHub, Notion, Google Drive, custom, etc. — through the existing tool + reliability layer, as an **opt-in, clearly-labelled** capability that respects the on-device default.

**Why now:** MCP tools ship a JSON Schema for their args, which maps 1:1 onto the `ToolSchema`/`ArgSpec` we built in the reliability framework. So MCP tools become "just another `Tool`" that flows through `ReliabilityRuntime` (parser, validation, dedup, budgeter) with no new agent plumbing. It's also the standard path to the whole deferred integrations backlog (Slack/Telegram/GitHub/Notion/GCal/Todoist) without bespoke per-service Kotlin.

---

## Design decisions (locked, with rationale)

1. **Remote transport only — Streamable HTTP (HTTP POST + optional SSE).** Android apps can't spawn local `stdio` MCP server processes, so local servers are out of scope. Knit is an MCP *client* to remote/self-hosted servers.
2. **Hand-rolled minimal client, not the official `kotlin-sdk`.** We only need a small subset (`initialize`, `tools/list`, `tools/call`); a focused client keeps deps light and fits the "Knit is our own SDK" rule. (The official SDK stays an option if scope grows; using it for the wire protocol would be acceptable — like a JSON lib — but not needed for the MVP.)
3. **Tools only for the MVP.** Skip MCP `resources` and `prompts` initially — `tools` is the high-value 90%.
4. **Opt-in + gated, off by default.** MCP sends data to an external server, which breaks the on-device guarantee for those tools. It lives behind a Settings toggle, clearly labelled "this sends data to <server>", in the same spirit as the existing Cloud-tools/SearXNG gate. HTTPS required; URL + token stored in `EncryptedSharedPreferences`.
5. **Reuse the reliability layer.** Each MCP tool is registered as a `Tool` with a `ToolSchema` derived from its MCP `inputSchema`; calls go through `dispatch` → `ReliabilityRuntime` exactly like local tools.

---

## Architecture

```
Settings → Connections (MCP)              McpConfig (EncryptedSharedPreferences)
  add server: name, url, bearer token  ─►   servers: List<McpServer>, enabled flag
        │
        ▼
McpClient (per server)  ── Streamable HTTP / JSON-RPC 2.0 ──►  remote MCP server
  initialize() ; toolsList() : List<McpTool> ; callTool(name, args) : McpResult
        │
        ▼
McpToolSource  ── maps McpTool.inputSchema → ToolSchema, wraps callTool in Tool.execute ──►
        │
        ▼
RealToolRegistry  ──►  ReliabilityRuntime (parser · validate · dedup · budgeter)  ──►  agents
```

### New package `com.privateai.gallery.mcp`
- `JsonRpc.kt` — JSON-RPC 2.0 request/response/error data types (kotlinx.serialization).
- `McpTransport.kt` — interface `suspend fun rpc(method, params): JsonElement` + `HttpMcpTransport` (OkHttp/HttpURLConnection POST, handles JSON and `text/event-stream` responses). Interface so tests use a fake.
- `McpClient.kt` — `initialize()`, `toolsList()`, `callTool(name, args)`; holds a transport + the negotiated protocol version.
- `McpTool.kt` — `McpTool(name, description, inputSchema: JsonObject)`; `McpResult(text: String, isError: Boolean)`.
- `McpSchemaMapper.kt` — pure: JSON-Schema `inputSchema` → `ToolSchema` (`type`→`ArgType`, `enum`, `required`, `description`).
- `McpToolSource.kt` — given a connected `McpClient`, builds `List<Tool>` (each `execute` calls `callTool`, returns `{ "result": text }` or `{ "error": ... }`).
- `McpConfig.kt` — `@Singleton`, `EncryptedSharedPreferences`; CRUD for `McpServer(name, url, token, enabled)` + a global enable flag; `StateFlow`.

### Edits
- `RealToolRegistry` — accept dynamically-registered MCP tools (merge `McpToolSource` tools into the map; refresh when config changes).
- `AppScreen` Settings — a "Connections (MCP)" section (add/remove server, token field, enable toggle, "test connection").
- Hilt module — provide `McpConfig`, `McpClient` factory.

### Security
- HTTPS-only URL validation; token in `EncryptedSharedPreferences` (never logged).
- Off by default; each server explicitly enabled. Surfaced clearly as "external — data leaves your phone."
- Tool results capped before re-injection (the runtime already caps tool-result size).

---

## Phasing (each shippable)

- **Phase A — MCP client core** (pure-JVM, fake transport): JSON-RPC types, `McpTransport` interface + `McpClient` (`initialize`/`toolsList`/`callTool`), `McpSchemaMapper`. Fully unit-tested. No app wiring yet.
- **Phase B — Tool bridge:** `McpToolSource` maps tools and wraps calls; `RealToolRegistry` merges them. Stub-transport tests assert an MCP tool dispatches through the registry with validated args.
- **Phase C — Config + Settings UI:** `McpConfig` (encrypted), the Settings "Connections" section, `HttpMcpTransport` (real HTTP/SSE), "test connection", enable gating. On-device smoke test against a known MCP server.
- **Phase D (later):** OAuth for servers that need it; `resources`/`prompts`; per-agent allow-listing of MCP tools.

---

## Phase A — detailed tasks (TDD, pure-JVM)

**Test command:** `./gradlew :app:testDebugUnitTest --tests "com.privateai.gallery.mcp.*"`

### Task A1: JSON-RPC types + McpTool/McpResult
- [ ] **Failing test** `McpClientTest` (skeleton) referencing `JsonRpcRequest`, `McpTool`, `McpResult` — compile fails.
- [ ] **Implement** `JsonRpc.kt` (`JsonRpcRequest(id, method, params)`, `JsonRpcResponse(id, result, error)`, `JsonRpcError(code, message)`) + `McpTool.kt`.
- [ ] Run → pass. Commit `feat(mcp): JSON-RPC + MCP tool types`.

### Task A2: McpTransport interface + McpClient handshake/list/call
- [ ] **Failing test:** a `FakeTransport` returning canned JSON for `initialize` and `tools/list`; assert `McpClient.toolsList()` returns the parsed `McpTool`s (name/description/inputSchema), and `callTool` returns the text content of a `tools/call` result.

```kotlin
// sketch
class FakeTransport(val responses: Map<String, JsonElement>) : McpTransport {
    val calls = mutableListOf<Pair<String, JsonObject?>>()
    override suspend fun rpc(method: String, params: JsonObject?): JsonElement {
        calls += method to params
        return responses[method] ?: error("no canned response for $method")
    }
}
```

- [ ] **Implement** `McpTransport` interface + `McpClient(initialize/toolsList/callTool)` parsing JSON-RPC results.
- [ ] Run → pass. Commit `feat(mcp): client handshake, tools/list, tools/call`.

### Task A3: McpSchemaMapper (inputSchema → ToolSchema)
- [ ] **Failing test:** given an MCP `inputSchema` JSON (`properties` with string/integer/number/boolean/enum + `required`), assert the mapped `ToolSchema` has matching `ArgSpec`s (type, required, enumValues).
- [ ] **Implement** `McpSchemaMapper.toToolSchema(inputSchema: JsonObject): ToolSchema`.
- [ ] Run → pass. Commit `feat(mcp): map MCP inputSchema to ToolSchema`.

(Phase B/C tasks expanded after Phase A lands.)

---

## Done-when (Phase A)
- `com.privateai.gallery.mcp.*` unit tests green; no app behaviour change (nothing wired into the registry yet).
- A `McpClient` over a `FakeTransport` can initialize, list tools, call a tool, and map a tool's schema.

## Risks / mitigations
- *Privacy regression* → opt-in, off by default, explicit "data leaves device" labelling, encrypted token.
- *SSE/transport variance across servers* → isolate in `HttpMcpTransport` behind the interface; Phase A is transport-agnostic.
- *Scope creep (resources/prompts/OAuth)* → explicitly Phase D.
- *Schema variance* → mapper is lenient (unknown types → STRING), validated by the existing dispatch layer.
