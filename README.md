<div align="center">

<img src="docs/logo.svg" alt="Knit logo" width="120" height="120">

# Knit

**Local AI. Woven in.**

On-device LLM gallery for Android with agentic Gmail triage, RAG-based document Q&A, and tool-using assistants — all running locally on your phone.

</div>

---

## What it is

Knit runs open-weight language models (Qwen 2.5/3, Phi-4 Mini, Gemma 3, Llama 3.2, SmolLM, DeepSeek R1) entirely on your phone. No data leaves the device for inference. Pick a model, pick an agent, chat.

Two backends are bundled:

- **llama.cpp** (CPU + KleidiAI ARM-optimised matmul) — for GGUF Q4_K_M models
- **LiteRT-LM** by Google AI Edge (GPU on Mali / Adreno; CPU fallback via TFLite XNNPACK) — for `.task` models from `litert-community`

The model picker handles both transparently.

---

## Default agents

Three agents ship as defaults and cannot be deleted. The rest are starter agents — present on first install, removable at will.

| Agent | What it does |
|---|---|
| 💬 **Quick Chat** | General-purpose assistant. Match-your-tone, no fluff. |
| 📬 **Email Triage** | Reads your Gmail via OAuth, categorises P0/P1/P2, applies `Priority/High` & `Priority/Low` labels, drafts replies in your Drafts folder, asks for tap-confirmation before sending. |
| 📄 **Doc Q&A** | Upload a PDF, image, or text file. Asks questions strictly from the document. Refuses to fall back to world knowledge. BM25 + TF-IDF hybrid retrieval. |

**Starter agents (deletable):** Deep Researcher · Senior Engineer · Writing Editor · Study Buddy · Founder's Co-pilot · Tamil Companion · Hindi Companion · India Tax Helper · Fitness Coach.

Tap **+ New agent** in Home to add your own with a custom system prompt + knowledge file.

---

## Privacy posture

- **Inference** is on-device. Replies never traverse the network.
- **Chats** are stored in an SQLCipher-encrypted SQLite database (AES-256). The key lives in the Android Keystore — can't be exfiltrated from a phone backup.
- **Uploaded documents** are encrypted on disk via `EncryptedFile`.
- **Gmail tokens** sit in `EncryptedSharedPreferences` with the same Keystore-bound master key.
- **Cloud tools** (web search via SearXNG) are OFF by default. Off → the only network traffic is model downloads.
- **Voice input** uses your phone's speech recognizer. On most Android phones that ships audio to Google. Switch to on-device speech in system settings for full privacy.

---

## Supported models

The catalog ships in `app/src/main/assets/model_catalog.json`. URLs and exact sizes are verified at build time.

### LiteRT-LM (GPU on Mali / Adreno, CPU fallback)

| Model | Size | Context | Best for |
|---|---|---|---|
| SmolLM 135M Instruct | 159 MB | 1.3K | Instant chat, tiny |
| Qwen2.5 0.5B Instruct | 521 MB | 1.3K | Lightweight |
| TinyLlama 1.1B Chat | 1.1 GB | 1.3K | Classic small chatbot |
| Qwen2.5 1.5B Instruct | 1.5 GB | 1.3K / 4K | Balanced default |
| DeepSeek-R1 Distill Qwen 1.5B | 1.78 GB | 1.3K / 4K | Step-by-step reasoning |
| Phi-4 Mini Instruct | 3.77 GB | 1.3K / 4K | Strongest small Phi |

### llama.cpp (CPU + KleidiAI)

| Model | Size | Context |
|---|---|---|
| Qwen3 0.6B Instruct Q4_K_M | 396 MB | 32K |
| Qwen2.5 1.5B Instruct Q4_K_M | 1.04 GB | 32K |
| Gemma 2 2B Instruct Q4_K_M | 1.59 GB | 8K |
| Qwen2.5 3B Instruct Q4_K_M | 1.80 GB | 32K |
| Llama 3.2 3B Instruct Q4_K_M | 1.88 GB | 128K |
| Gemma 3 4B IT QAT Q4_K_M | 2.32 GB | 128K |
| Qwen3 4B Instruct Q4_K_M | 2.33 GB | 32K |
| Phi-4 Mini Instruct Q4_K_M | 2.32 GB | 128K |
| xLAM-2 3B (function-calling) | 1.80 GB | 32K |
| Qwen2.5 7B Instruct Q4_K_M | 4.36 GB | 128K |

**Sideloading** custom GGUF files is supported — Settings → "Add document" picker accepts `.gguf` via the same Storage Access Framework dialog.

### Picking the right model

- **Want speed?** SmolLM 135M (~100 t/s) or Qwen2.5 0.5B LiteRT (~40–60 t/s)
- **Best balance?** Qwen2.5 1.5B Instruct (LiteRT) — reliably hits 13 t/s on a Dimensity 7300
- **Most capable that fits 6 GB phones?** Qwen3 4B (GGUF) or Phi-4 Mini Q4 (GGUF)
- **Agentic / tool-calling?** Phi-4 Mini (any quant) — strongest at structured JSON output

---

## Gmail integration (Email Triage agent)

Knit never embeds a developer OAuth Client ID — each user supplies their own Google Cloud OAuth client. Your inbox stays bound to your project, your quota, your audit logs.

### One-time setup

1. **Google Cloud Console** → APIs & Services → Credentials → **+ Create credentials** → OAuth client ID
2. Application type: **Web application** (not Android — Web type lets us register a custom redirect URI)
3. **Authorized redirect URIs** → Add: `com.privateai.gallery.knit:/oauth2redirect`
4. **APIs & Services** → Library → enable **Gmail API**
5. **OAuth consent screen** → Edit App → **Scopes** → add:
   - `https://www.googleapis.com/auth/gmail.readonly`
   - `https://www.googleapis.com/auth/gmail.modify`
   - `https://www.googleapis.com/auth/gmail.send`
6. **Test users** → add your Gmail address (required while the consent screen is in Testing mode)
7. In Knit: **Settings → Gmail (Email Triage)** → paste your Client ID → **Save** → **Connect Gmail**

### Workflow

Open the Email Triage agent → "Triage my inbox" →

1. `gmail.list_unread` — fetches up to 10 unread
2. `gmail.set_priority` per message — `Priority/High` / `Priority/Low` Gmail labels
3. `gmail.create_draft` for actionable P0 messages — drafts saved to Gmail Drafts
4. Plain-English summary: P0/P1/P2 counts + drafts queued
5. To send: say "send the draft to alice" → confirmation dialog with the full body → tap **Send** or **Cancel**

`gmail.send_draft` always pops the consent dialog. The agent can never auto-send.

---

## Document Q&A

1. **Settings → Documents → Add document** → pick a PDF, image, or `.txt`
2. PDFs are parsed with PDFBox; images are OCR'd with ML Kit
3. Content is chunked → indexed by a hybrid BM25 + TF-IDF retriever (`HybridIndex`)
4. The Doc Q&A agent's system prompt enforces: answers come **only** from retrieved chunks, never from world knowledge

Multiple documents can sit in the library at once. The retriever scores across all of them.

---

## Settings

| Section | What it controls |
|---|---|
| **Privacy** | Wipe all chats, remove imported documents |
| **Downloads** | Wi-Fi-only model downloads, total weights on disk, "Remove all model files" |
| **Cloud tools** | Off by default. When on, agents can call `web_search` via your SearXNG endpoint |
| **Gmail (Email Triage)** | Paste OAuth Client ID, Connect / Disconnect, account status |
| **Agents** | Manage agents (delete starters, edit custom ones) |
| **About** | Currently loaded model |

---

## Building from source

### Prerequisites

| Tool | Version |
|---|---|
| Android Studio / JDK | 17 |
| Android Gradle Plugin | 8.8.2 |
| Kotlin | 2.2.0 |
| KSP | 2.3.6 |
| Hilt | 2.58 |
| Android NDK | 27.0.x (for llama.cpp native build) |
| Gradle | 8.10.2 (via wrapper) |

### Build

```bash
git clone <repo-url> knit
cd knit
./gradlew assembleDebug
# APK appears at app/build/outputs/apk/debug/app-debug.apk
```

The first build downloads AGP 8.8.2, Kotlin 2.2.0, LiteRT-LM 0.11.0, and compiles llama.cpp + KleidiAI for `arm64-v8a`. Expect ~5–10 min on a cold cache.

### Modules

```
:app       — the Android app + Compose UI + agents + Gmail + RAG + tools
:llama     — vendored llama.cpp with KleidiAI enabled (-DGGML_CPU_KLEIDIAI=ON)
:mlc4j     — stub for MLC-LLM (unused; will be activated when mlc4j is built)
```

LiteRT-LM ships as a Maven AAR (`com.google.ai.edge.litertlm:litertlm-android:0.11.0`).

---

## Architecture

```
┌──────────────────────────────────────────────────────────┐
│  Compose UI ─ AppScreen / ChatScreen / Settings          │
└─────────┬────────────────────────────────────────────────┘
          │
┌─────────▼────────────────────────────────────────────────┐
│  ViewModels (Hilt + StateFlow)                           │
│    MainViewModel / ChatViewModel / Portfolio… / Gmail…   │
└─────────┬────────────────────────────────────────────────┘
          │
┌─────────▼────────────────────────────────────────────────┐
│  Inference dispatcher                                    │
│    DispatchingInferenceBackend                           │
│       ├─ LlamaCppBackend  (GGUF via :llama JNI)          │
│       └─ LiteRtLmBackend  (.task via litertlm GPU/CPU)   │
└─────────┬────────────────────────────────────────────────┘
          │
┌─────────▼────────────────────────────────────────────────┐
│  Agent + tool layer                                      │
│    PromptBuilder + ChatTemplate (Qwen / Llama / Gemma /  │
│        Phi-4) → tool loop → ToolCallParser →             │
│        RealToolRegistry (~50 tools)                      │
└─────────┬────────────────────────────────────────────────┘
          │
┌─────────▼────────────────────────────────────────────────┐
│  Data + RAG                                              │
│    SQLCipher Room (chats, agents)                        │
│    EncryptedFile (uploaded docs)                         │
│    HybridIndex (BM25 + TF-IDF retrieval)                 │
│    EncryptedSharedPreferences (Gmail tokens, settings)   │
└──────────────────────────────────────────────────────────┘
```

### Tool calling

Tool-using agents emit a single JSON line:

```json
{"tool":"gmail.list_unread","args":{"max":10}}
```

`ToolCallParser` extracts the call, `RealToolRegistry.dispatch` runs it, and the result is appended to the conversation as the next user message. Loop continues until the model emits plain text (final answer) or `MAX_TOOL_ITERATIONS = 25` (cap for the Email Triage workflow).

Every tool is documented inline in the model's system prompt via `ToolsPromptAddendum`.

---

## Adding a custom agent

In-app: **Home → + → New agent**. Provide:

- **Name** + emoji **icon**
- **System prompt** (the persona / instructions)
- Optional **knowledge file** (.txt / .pdf — RAG-indexed)
- Optional **uses tools** toggle (turns on the tool loop)

The agent is persisted in `EncryptedSharedPreferences` (key: `custom_agents`).

Programmatic: drop an `AgentSpec(...)` into `CustomAgentStore.SEED_AGENTS` to bake it into a new build.

---

## Troubleshooting

| Symptom | Fix |
|---|---|
| **"Can't start sign-in: IllegalArgumentException"** | OAuth Client ID wasn't pasted in Settings, or has a typo. |
| **"Custom URI scheme is not enabled"** during Gmail consent | Google Cloud Console → your OAuth client → Advanced settings → enable Custom URI scheme → wait 5 min. |
| **"Error 403: access_denied"** after picking your Google account | OAuth consent screen → Test users — add the same Gmail address. Also check that all 3 Gmail scopes are declared on the consent screen. |
| **`redirect_uri_mismatch`** during Gmail consent | The OAuth client is Android-type, not Web. Create a Web Application client and register `com.privateai.gallery.knit:/oauth2redirect` as a redirect URI. |
| **"Failed to create engine: internal error"** when loading a LiteRT-LM `.task` | Q8 models don't have GPU kernels in LiteRT-LM 0.11.0 — the backend falls back to CPU automatically. If both fail, the file likely isn't a valid `.task` zip (corrupt download, wrong format). |
| **Model doesn't call tools** | Small models (< 1.5B) drift after 2–3 tool calls. Switch to Phi-4 Mini or Qwen 2.5 1.5B with explicit "use tools" examples. |
| **"BUILD FAILED: OutOfMemoryError"** during D8 dex merge | Increase `org.gradle.jvmargs=-Xmx4096m` in `gradle.properties`. |
| **App closes when tapping Connect Gmail** | Library/manifest conflict — pull latest, rebuild. The fix removes a redundant `RedirectUriReceiverActivity` redeclaration. |

---

## Tech stack

| Layer | Tech |
|---|---|
| UI | Jetpack Compose + Material 3 + custom Knit theme |
| DI | Hilt 2.58 |
| Persistence | Room 2.7 (SQLCipher-encrypted) + EncryptedSharedPreferences |
| LLM inference | llama.cpp (vendored) · LiteRT-LM 0.11.0 |
| OAuth | AppAuth 0.11.1 (PKCE) |
| RAG | BM25 + TF-IDF hybrid retriever |
| PDF | PDFBox-Android 2.0.27.0 |
| OCR | Google ML Kit Text Recognition |
| Networking | java.net.HttpURLConnection (no OkHttp) |

---

## Author

**Folk Nallathambi** — solo founder. Strongest in backend/systems, new to Android — which is partly why Knit's architecture stays pragmatic (simple stores, simple state flows, no premature abstractions).

- GitHub: [@folkadonis](https://github.com/folkadonis)
- Repo: [folkadonis/knit](https://github.com/folkadonis/knit)
- Email: [folkadonis7@gmail.com](mailto:folkadonis7@gmail.com)
- Web docs: [docs/index.html](docs/index.html) (also publishable via GitHub Pages → `/docs`)

Issues, PRs, and ideas welcome. Knit is the work of one developer figuring out what genuinely useful on-device AI looks like on a mid-range phone.

---

## Licenses

- **App code** — see `LICENSE` (Apache 2.0)
- **Models** — each has its own license. Apache 2.0 (Qwen, SmolLM, TinyLlama), MIT (Phi-4, DeepSeek-R1 distill), Gemma terms (Gemma 2/3), Llama 3 Community (Llama 3.2), CC-BY-NC-4.0 (xLAM-2 — non-commercial only).
- **LiteRT-LM** — Apache 2.0 (Google).
- **llama.cpp** — MIT (Georgi Gerganov).
- **AppAuth** — Apache 2.0.

---

## Project layout

```
.
├── app/
│   ├── src/main/assets/
│   │   ├── model_catalog.json       — model registry
│   │   └── knowledge/               — bundled agent knowledge files
│   └── src/main/java/com/privateai/gallery/
│       ├── agent/                   — AgentSpec, catalog
│       ├── data/                    — Room entities, DAOs, stores, KeyVault
│       ├── di/                      — Hilt modules
│       ├── finance/                 — (removed; placeholder for future)
│       ├── gmail/                   — OAuth + REST + consent gate
│       ├── inference/               — backends + chat templates + prompt builder
│       ├── model/                   — ModelSpec, downloader, sideload
│       ├── rag/                     — chunker, BM25, TF-IDF, hybrid index
│       ├── tools/                   — RealToolRegistry + ~50 tool factories
│       └── ui/                      — Compose screens + ViewModels + theme
├── llama/                           — vendored llama.cpp + KleidiAI build
├── mlc4j/                           — MLC-LLM stub
├── docs/
│   ├── index.html              — themed landing / docs page (publishable as GitHub Pages)
│   └── logo.svg                — standalone SVG of the Knit lattice mark
└── README.md
```

---

<div align="center">

Built for phones. Stays on your phone.

</div>
