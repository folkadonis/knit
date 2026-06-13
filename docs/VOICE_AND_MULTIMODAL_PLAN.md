# Knit — Voice & Multimodal Adoption Plan

Adopting the on-device capabilities from RunAnywhere-SDK into Knit, phased by
value × effort × risk. Each phase ships a working APK before the next starts.

RunAnywhere's recipe (verified): **llama.cpp** for LLM (Knit already has this) +
**sherpa-onnx** (Apache-2.0) for STT/TTS/VAD, shipped as a prebuilt Android AAR
with bundled arm64 `.so` — no C++ compilation, same pattern as our LiteRT-LM AAR.

---

## Phase 1 — Voice input (STT)  ⭐ flagship, biggest gap
**Why first:** Knit's current voice input uses the system recognizer, which
ships audio to Google — breaks the "nothing leaves the device" promise.
Offline Whisper fixes that and is the single most valuable missing feature.

- Add sherpa-onnx AAR dependency (`com.k2-fsa:sherpa-onnx` via JitPack, or
  vendored AAR in `app/libs/`).
- `RECORD_AUDIO` permission + runtime request.
- `VoiceTranscriber` (commonising RunAnywhere's `AudioCaptureManager`): mic →
  16kHz PCM → sherpa-onnx Whisper → text.
- Whisper-tiny model in the catalog (~75 MB, downloads like any model).
- Mic button in the chat input bar → press-to-talk → transcribe → fills the
  text field (user reviews before sending).
- Replace the privacy-leaking system-recognizer path; update the Settings
  privacy copy.

**Effort:** ~3 days · **Risk:** medium (native AAR + audio plumbing) ·
**Device testing required.**

---

## Phase 2 — Voice output (TTS)
- sherpa-onnx TTS (a VITS/Piper/Kokoro voice, ~60 MB).
- `VoiceSynthesizer`: text → PCM → AudioTrack playback.
- "Speak replies" toggle (global + per-agent override).
- Streaming synthesis so playback starts before the full reply is generated.

**Effort:** ~2 days · **Risk:** low-medium (reuses Phase 1 native infra).

---

## Phase 3 — Voice Assistant pipeline (hands-free)
- Silero VAD (sherpa-onnx, ~2 MB) for automatic turn detection.
- Orchestrator: VAD → STT → agent (existing tool loop) → TTS, looped.
- Full-screen "voice mode" — tap once, then just talk. The natural pairing
  with the agents (talk to Email Triage / Daily Briefing hands-free).

**Effort:** ~2 days · **Risk:** medium (state machine + barge-in handling).

---

## Phase 4 — Typed tool-calling + streaming metrics  (pure Kotlin, no native)
- Adopt RunAnywhere's typed `ToolDefinition` / `ToolCall` / `ToolValue` schema
  alongside the current JSON-string `ToolCallParser` (keep the parser as the
  wire format; add types on top for safety + validation).
- Surface live TTFT + tokens/sec from the backends (partially exists).

**Effort:** ~1 day · **Risk:** low, BUT touches the working tool loop —
do it behind tests so Email Triage / Daily Briefing don't regress.

---

## Phase 5 — VLM (image understanding)
- A multimodal small model (SmolVLM / Qwen2-VL) via llama.cpp `mmproj`, or a
  LiteRT-LM vision build.
- Image attach button in chat → `describeImage(image, prompt)`.
- **Risk:** high — the vendored llama.cpp JNI wrapper doesn't currently expose
  multimodal/mmproj; needs wrapper changes + a vision model in the catalog.

**Effort:** ~4 days · **Risk:** high.

---

## Phase 6 — LoRA adapters
- Expose llama.cpp LoRA load/unload through the `:llama` JNI wrapper.
- UI to attach an adapter onto a loaded base model.

**Effort:** ~2 days · **Risk:** medium (JNI wrapper change).

---

## Explicitly deferred / out of scope
- **Image generation** (on-device diffusion) — huge models, slow on mid-range
  phones, niche for an agent app.
- **Multi-platform SDK** (iOS/Web/RN/Flutter) — Knit is an Android product,
  not a library. Different goal than RunAnywhere.

---

## Sequencing
1 → 2 → 3 delivers the whole offline voice assistant (the real prize).
4 can slot in anytime (independent, pure-Kotlin).
5 and 6 are heavier / riskier — do after voice lands and only if wanted.

Ship an APK at the end of every phase. Native phases need on-device testing
on the Moto G86 (Dimensity 7300, Mali-G615).
