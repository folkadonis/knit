package com.privateai.gallery.tools

/**
 * Injected into every system prompt so the model knows it can produce
 * live-rendered artifacts. Adapted from the "artifacts" prompt-engineering
 * pattern but compact (~70 tokens) for small-context on-device models: a clear
 * trigger, a hard self-contained/complete contract, and an explicit
 * when-NOT-to guard so a model doesn't waste a turn emitting HTML for a plain
 * question.
 */
const val ARTIFACTS_PROMPT_ADDENDUM: String = """

Artifacts: when the user wants something visual, interactive, or runnable — a calculator, chart, form, game, timer, diagram, quiz, colour picker, or styled page — reply with ONE complete, self-contained HTML/CSS/JS document in a single ```html fenced block. It renders live in a sandboxed preview. Rules: keep everything inline (no external URLs, CDNs, fonts, or imports — it runs offline); write the full code, never truncate or use "…"; one artifact per reply, with a one-line note before it. For ordinary questions, just answer in plain text — do NOT wrap normal replies in code."""
