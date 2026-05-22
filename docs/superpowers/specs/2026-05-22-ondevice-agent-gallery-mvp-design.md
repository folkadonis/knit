# On-Device Agent Gallery — MVP Design

Version: 1.0 (MVP design, derived from `agent_platform_spec.txt` v0.1)
Date: 2026-05-22
Status: Approved design, pending implementation plan

## Context

This is a lean MVP design carved out of the full `agent_platform_spec.txt`
(a 26-section, team-scale vision document). It was produced by critiquing
that spec for a **solo founder with a backend/systems background** and
deciding to start from a tightly-scoped MVP rather than building the full
platform.

Key strategic decisions from brainstorming:
- **Do not build llama.cpp JNI bindings from scratch.** Use a pre-built
  Android library so the hardest, most Android-native work is avoided.
- **Drop Phase 0–1 of the original spec's scope.** No marketplace, backend,
  creator tools, signing/PKI, or SDK in the MVP. The full spec remains the
  north-star vision document.
- **Model UX inspiration: Google AI Edge Gallery** — a browsable gallery of
  on-device AI agents, but supporting any GGUF model (not just Gemma via
  MediaPipe).

## 1. Scope & Goal

### The single goal
Prove that a 2–3B quantized model running on a mid-tier Android device
(6 GB RAM) can deliver a genuinely useful, private, on-device agent
experience — with RAG — within acceptable latency.

### What you're building
An Android app in the style of Google AI Edge Gallery: a **gallery of
on-device AI agents**, each running locally using any GGUF-format
open-weight model. Users browse agents, download the right model once, and
run conversations privately with zero cloud dependency.

### The gallery metaphor
- Home screen = scrollable grid of agent cards (icon, name, one-line
  description, model size badge).
- Each agent has a detail page with description, example chat preview, and a
  "Start" button.
- Agents share a downloaded model — user downloads once, all agents use it.
- Separate model manager screen: downloadable models, sizes, progress,
  delete.

### Success criteria
- Fresh install → model downloaded → first agent response: under 5 minutes
  of total user effort.
- Streaming tokens start in under 3 seconds on a mid-tier (6 GB RAM) device.
- A knowledge-heavy agent (RAG) answers correctly from bundled docs in
  airplane mode.
- Works on any Android device with 4 GB+ RAM.
- Zero crashes on model load, OOM, or app backgrounding.

### Bundled agents at launch (3–5, no marketplace)
| Agent | Demonstrates |
|---|---|
| General Assistant | Base model, no tools, streaming conversation |
| Document Q&A | RAG on a bundled PDF (e.g., open-source lease/contract template) |
| Tamil / Hindi Companion | Regional language, knowledge files in local language |
| Coding Helper | Tool call: calculator + unit converter |
| Indian Tax Helper | RAG on bundled 2025–26 tax slab knowledge |

### Explicitly out of scope (MVP)
Marketplace, backend services, creator tools, agent signing/PKI, QuickJS
custom tools, user accounts, cloud sync, telemetry, third-party SDK,
summarize-and-compress context, long-term memory.

## 2. Architecture

Three layers, nothing more.

```
┌─────────────────────────────────────────┐
│              ANDROID APP                │
│  ┌─────────────────────────────────┐   │
│  │         UI LAYER                │   │
│  │  Jetpack Compose                │   │
│  │  Agent Gallery · Chat · Models  │   │
│  └──────────────┬──────────────────┘   │
│  ┌──────────────▼──────────────────┐   │
│  │      ORCHESTRATOR (Kotlin)      │   │
│  │  Builds prompt · manages ctx    │   │
│  │  Runs RAG · dispatches tools    │   │
│  └───┬──────────┬──────────┬───────┘   │
│  ┌───▼──┐  ┌───▼──┐  ┌────▼────┐     │
│  │ LLM  │  │ RAG  │  │ TOOLS   │     │
│  │llama │  │sqlite│  │built-in │     │
│  │.cpp  │  │-vec  │  │only     │     │
│  └───┬──┘  └───┬──┘  └────┬────┘     │
│  ┌───▼──────────▼──────────▼───────┐  │
│  │        LOCAL SQLITE (Room)       │  │
│  │   agents · conversations · turns │  │
│  │   knowledge_chunks · models      │  │
│  └──────────────────────────────────┘  │
└─────────────────────────────────────────┘
         No network during inference.
    Network only: model download (one-time)
```

### Runtime library
**`llama.android`** — a pre-built Kotlin library wrapping llama.cpp. Clean
Kotlin API (`Llama.load()`, `Llama.send()`) without touching NDK or JNI.
Handles GGUF loading, mmap, quantization tiers, and token streaming via
Kotlin coroutines/Flow.

Keep a thin `InferenceBackend` interface from day one so MLC LLM's Android
SDK can be swapped in if `llama.android` proves insufficient (e.g., no
Vulkan support).

### Process isolation (required)
The inference runtime lives in a separate process
(`android:process=":inference"`) inside a foreground service with a
persistent notification ("Model active — tap to manage"). Non-negotiable —
Android kills background processes under memory pressure, and the model must
survive UI backgrounding.

### Technology choices
| Concern | Choice | Why |
|---|---|---|
| Language | Kotlin | Standard for modern Android |
| UI | Jetpack Compose + Material 3 | Fastest UI dev, AI Edge Gallery uses it |
| Inference | llama.android (llama.cpp) | GGUF, all model families, no NDK work |
| ORM | Room + SQLite | Standard, well-documented |
| Vector search | sqlite-vec extension | Lightweight (~200 KB), no separate process |
| Embedding model | all-MiniLM-L6-v2 int8 | ~25 MB, shared across agents |
| DI | Hilt | Standard Android DI |
| Async | Coroutines + Flow | Streaming tokens map naturally to Flow |
| Model download | WorkManager + DownloadManager | Resumable, survives app death |

## 3. Agent Format & Data Layer

### Agent format
Agents are bundled in the APK — no marketplace, no signing. Each agent is a
folder in `assets/agents/<slug>/`:

```
assets/agents/
  general-assistant/
    manifest.json
    system_prompt.md
    knowledge/           ← optional
  document-qa/
    manifest.json
    system_prompt.md
    knowledge/
      sample-contract.pdf
  tamil-companion/
    manifest.json
    system_prompt.md
    knowledge/
      recipes.md
      phrases.md
```

`manifest.json` (MVP essentials only):
```json
{
  "agent_id": "general-assistant",
  "name": "General Assistant",
  "description_short": "A private, offline assistant for everyday questions.",
  "icon": "ic_agent_general",
  "categories": ["productivity"],
  "languages": ["en"],
  "model_requirements": {
    "min_parameters_b": 1.0,
    "recommended_parameters_b": 3.0
  },
  "tools_used": [],
  "permissions": []
}
```

No version, signature, creator block, or size_bytes — unnecessary until a
marketplace exists.

System prompt: plain markdown, supports `{{user_name}}`, `{{current_date}}`,
`{{user_locale}}` resolved at runtime. 8,000-token hard limit.

### Database schema (5 tables)
```sql
CREATE TABLE models (
  model_id        TEXT PRIMARY KEY,
  display_name    TEXT NOT NULL,
  family          TEXT NOT NULL,
  parameters_b    REAL NOT NULL,
  quantization    TEXT NOT NULL,
  file_path       TEXT NOT NULL,
  file_size_bytes INTEGER NOT NULL,
  context_length  INTEGER NOT NULL,
  checksum_sha256 TEXT NOT NULL,
  downloaded_at   INTEGER NOT NULL,
  last_loaded_at  INTEGER
);

CREATE TABLE agents (
  agent_id          TEXT PRIMARY KEY,
  name              TEXT NOT NULL,
  description_short TEXT,
  icon_name         TEXT,
  categories_json   TEXT,
  system_prompt     TEXT NOT NULL,
  tools_json        TEXT NOT NULL,
  manifest_json     TEXT NOT NULL,
  installed_at      INTEGER NOT NULL,
  last_used_at      INTEGER,
  use_count         INTEGER DEFAULT 0,
  memory_enabled    INTEGER DEFAULT 0,
  preferred_model_id TEXT
);

CREATE TABLE conversations (
  conversation_id TEXT PRIMARY KEY,
  agent_id        TEXT NOT NULL,
  title           TEXT,
  created_at      INTEGER NOT NULL,
  updated_at      INTEGER NOT NULL,
  total_tokens    INTEGER DEFAULT 0,
  turn_count      INTEGER DEFAULT 0,
  FOREIGN KEY (agent_id) REFERENCES agents(agent_id) ON DELETE CASCADE
);

CREATE TABLE turns (
  turn_id         TEXT PRIMARY KEY,
  conversation_id TEXT NOT NULL,
  position        INTEGER NOT NULL,
  role            TEXT NOT NULL,    -- user | assistant | tool
  content         TEXT NOT NULL,
  token_count     INTEGER,
  model_id        TEXT,
  latency_ms      INTEGER,
  status          TEXT DEFAULT 'complete', -- complete | cancelled | failed
  created_at      INTEGER NOT NULL,
  FOREIGN KEY (conversation_id) REFERENCES conversations(conversation_id) ON DELETE CASCADE
);

CREATE TABLE knowledge_chunks (
  chunk_id       TEXT PRIMARY KEY,
  agent_id       TEXT NOT NULL,
  source_file    TEXT NOT NULL,
  source_locator TEXT,
  content        TEXT NOT NULL,
  token_count    INTEGER,
  embedding      BLOB NOT NULL,    -- float32[384]
  created_at     INTEGER NOT NULL,
  FOREIGN KEY (agent_id) REFERENCES agents(agent_id) ON DELETE CASCADE
);
CREATE VIRTUAL TABLE knowledge_chunks_vec USING vec0(
  chunk_id  TEXT PRIMARY KEY,
  embedding FLOAT[384]
);
```

Dropped from the original 12-table schema: `conversation_tool_calls`,
`agent_memories`, `agent_permissions`, `agent_kv`, `marketplace_cache`,
`settings` (use DataStore), `telemetry_queue`.

**Encryption:** SQLCipher on the full database, key from Android Keystore.

## 4. Request Flow & RAG

### End-to-end request flow
```
User taps Send
  [1] Orchestrator.sendMessage(agentId, text)
  [2] Load conversation state from Room
  [3] RAG retrieval (if agent has knowledge files)
        • Embed user message via all-MiniLM-L6-v2
        • sqlite-vec cosine search → top 5 chunks
        • Filter: similarity ≥ 0.65
        • Inject as "Knowledge:" block
  [4] Build prompt: system + knowledge + history (rolling window) + user msg
  [5] Check model loaded; if not, load (show "Preparing…")
  [6] InferenceBackend.generate(prompt, tools) → Flow<Token> → stream to UI
  [7] Tool call? → pause → execute built-in tool → append result → resume
  [8] On complete: persist user + assistant turns, update counters
  [9] UI renders final response
```

### Context window management (rolling window only)
```kotlin
fun buildContext(history: List<Turn>, budgetTokens: Int): List<Turn> {
    val systemTokens = estimateTokens(systemPrompt) + knowledgeTokens
    var remaining = budgetTokens - systemTokens - RESPONSE_RESERVE_TOKENS
    return history.reversed()
        .takeWhile { turn ->
            remaining -= (turn.tokenCount ?: estimateTokens(turn.content))
            remaining > 0
        }
        .reversed()
}
```
`RESPONSE_RESERVE_TOKENS = 512`. No summarization in MVP; overflowed turns
are dropped from the prompt but remain in the DB (scrollable history).

### RAG pipeline
**Ingestion** (once on first agent launch, background coroutine):
```
For each file in knowledge/:
  PDF → extract text per page (iTextG or PdfBox-Android)
  MD/TXT → read directly
  ↓ chunk 512 tokens, 64 overlap, respect paragraph boundaries
  ↓ embed via all-MiniLM-L6-v2 (ONNX Runtime Android)
  ↓ insert into knowledge_chunks + knowledge_chunks_vec
  ↓ show "Indexing knowledge files…" progress
```

**Embedding model:** all-MiniLM-L6-v2 (int8 ONNX, ~25 MB) bundled in APK at
`assets/models/embedding/`. Loaded into ONNX Runtime on first RAG query,
kept warm 5 minutes, then released. Separate from the LLM.

**Retrieval:**
```kotlin
suspend fun retrieve(query: String, agentId: String): List<Chunk> {
    val queryEmbedding = embeddingModel.embed(query)
    return db.knowledgeChunksVec
        .search(queryEmbedding, k = 5, agentId = agentId)
        .filter { it.similarity >= 0.65f }
}
```
Injected-chunk token budget: hard cap 2,000 tokens.

### Built-in tools (3)
| Tool | Why |
|---|---|
| `clock.now` | Zero-permission, tests tool-call loop |
| `calculator` | Demonstrates agentic tool use |
| `unit_converter` | Useful for cooking/recipe agents |

Tool call loop capped at 5 iterations. Tool errors return structured
`{"error": "..."}` so the model can adapt gracefully.

### Cancellation & interruption recovery
- Cancel → coroutine cancellation → partial output saved `status=cancelled`.
- App killed mid-generation → next launch detects orphaned turn → marks
  `failed` → UI offers retry.

## 5. UI Screens & Model Download UX

### Screen map (bottom nav, AI Edge Gallery style)
Five screens: **Gallery** (agent grid), **Agent Detail**, **Chat**,
**Models** (download/manage), **Settings** (privacy dashboard, storage,
defaults).

### First-launch onboarding (3 screens)
1. **Welcome** — "AI that runs entirely on your phone. Your conversations
   never leave this device."
2. **How it works** — "Downloads an AI model (~2 GB) once, then no internet
   needed. Private. Offline. Slower than cloud AI, but it's yours."
3. **Pick first model** — device-aware recommendation, Wi-Fi-only checkbox,
   download & continue.

Sets expectations honestly (including "slower than cloud") before the user
hits the slowness.

### Model download UX
```
NOT_DOWNLOADED → [Download • 2.0 GB]
  ↓ PRE-CHECK
    • storage ≥ size × 1.2? else "Need 2.4 GB free, you have 1.1 GB."
    • on Wi-Fi (if Wi-Fi-only)? else "Waiting for Wi-Fi… [use mobile data]"
  ↓ DOWNLOADING (WorkManager + DownloadManager)
    progress bar, %, MB, ETA, [Pause] [✕]
    • survives app close (foreground service)
    • resumable via HTTP Range (never restarts a 2 GB download)
    • SHA-256 verified on completion
  ↓ DOWNLOADED → ready to load
```

**Model catalog:** static `model_catalog.json` bundled in APK lists ~5
supported models (GGUF download URLs, sizes, checksums, RAM requirements).
Moves server-side post-MVP.

### Device-aware model recommendation
```kotlin
fun recommendModel(): Model {
    val totalRamGb = activityManager.memoryInfo.totalMem / 1e9
    return when {
        totalRamGb >= 8 -> mistral7b
        totalRamGb >= 6 -> llama3_2_3b
        else            -> llama3_2_1b
    }
}
```
`totalMem` is approximate — recommend conservatively, always allow override.

### Chat screen behaviors
Streaming Markdown render; "Preparing model…" on cold load; tool calls as
expandable chips; stop button; long-press → copy/regenerate; per-agent
conversation list.

## 6. Error Handling & Testing

### Failure modes (graceful degradation, never hard-crash)
| Failure | Handling |
|---|---|
| OOM on model load | Release model → "needs more memory, try a smaller model" → suggest next tier down |
| OOM mid-generation | Save partial as `failed` → retry button → suggest smaller model |
| Model file corrupt | SHA-256 mismatch → mark NOT_DOWNLOADED → re-download |
| Download interrupted | Auto-resume via Range; 3 fails → manual retry |
| Inference process killed | Next launch detects orphaned turn → `failed` → retry |
| Tool execution error | Structured error to model → model adapts |
| Tool loop > 5 | Force-stop → return best partial → log |
| RAG no chunks above threshold | Proceed with no knowledge block (don't error) |
| PDF extraction fails | Skip file, continue, surface "1 file couldn't be indexed" |
| Storage full mid-download | Pause → "Storage full." |
| Embedding model load fails | Disable RAG for session, agent works as plain chat, warn once |

Principle: the app must never hard-crash from a model/inference failure.

### Testing strategy
- **Unit (JVM):** prompt construction, rolling-window trimming, chunking,
  tool arg parsing, manifest/template resolution, model recommendation.
- **Instrumented (device/emulator):** Room migrations + CRUD, SQLCipher
  round-trip, sqlite-vec search correctness, WorkManager resume, ONNX
  embedding stability.
- **Integration (real device):** full install→ingest→load→send→RAG→stream→
  persist flow; **airplane-mode zero-network assertion**; cold-load latency
  budget; OOM graceful-failure.
- **Manual device matrix:** 4 GB / 6 GB / 8 GB+ devices — tokens/sec,
  time-to-first-token, battery drain, foreground-service survival in Doze.

**Phase 0 success gate:** the app produces a useful RAG-grounded answer with
the radio off (airplane-mode end-to-end). If that works, the value
proposition is proven.

## Deferred to later phases (north-star spec)
Marketplace + backend, creator platform, agent signing/PKI + public-key
trust model, server-side preview, QuickJS custom tools, accounts + cloud
sync, long-term memory, summarize-and-compress context, telemetry,
third-party SDK, ranking algorithm. See `agent_platform_spec.txt` for the
full vision.
