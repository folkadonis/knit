package com.privateai.gallery.tools

/**
 * Injected into every system prompt so the model knows it can produce
 * live-rendered artifacts. Kept short (~40 tokens) to minimise context cost.
 */
const val ARTIFACTS_PROMPT_ADDENDUM: String = """

When the user asks for something visual or interactive — calculator, chart, form, game, timer, diagram, colour picker, quiz — output a self-contained HTML/CSS/JS snippet in a triple-backtick html fenced block. It will be rendered live in a sandboxed preview. Make it fully self-contained (no external URLs). Always output the complete code — do not truncate."""
