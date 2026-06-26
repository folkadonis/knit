package com.privateai.gallery.tools

/**
 * Tool documentation appended to a tool-using agent's system prompt.
 *
 * This block is prefilled before the model's first token, so its length drives
 * time-to-first-token on-device. Two levers keep it small:
 *  1. compact one-line-per-tool signatures (no multi-line examples), and
 *  2. PER-AGENT SCOPING — an agent can declare [AgentSpec.toolScope] with the
 *     category keys it actually needs, and only those sections are emitted.
 *     Empty scope = all tools (backward compatible).
 *
 * Category keys: web, research, weathermap, datetime, math, finance, sports,
 * translate, memory, files, data, history, comms, deviceutil, apps, gmail.
 */

private const val ADDENDUM_HEADER = """

You have on-device tools. Use one ONLY when it genuinely helps; for general knowledge, answer directly.
To call a tool, output ONLY one JSON object on its own line, then stop:
{"tool":"<name>","args":{...}}
After the result comes back, reply in plain language — never output raw JSON as your final answer.

Tools (name — args):"""

/** Ordered (categoryKey → signature lines). The single source of tool docs. */
val TOOL_DOC_SECTIONS: List<Pair<String, String>> = listOf(
    "web" to """web_fetch — url
wikipedia — topic
news_headlines — topic, limit  (topic: worldnews, technology, science, india…)
hacker_news — limit""",
    "research" to """arxiv_search — query, limit, category(cs.AI, cs.LG, physics…)
pubmed_search — query, limit""",
    "weathermap" to """weather — city, days, units
maps_search — query
maps_directions — destination, origin, mode(driving|walking|transit|bicycling)
places_search — query, limit""",
    "datetime" to """time.now — (no args)
date_calc — date, add_days  OR  from, to""",
    "math" to """calculator — expression
unit_converter — value, from, to""",
    "finance" to """currency_convert — amount, from, to
stock_price — symbol  (Indian: RELIANCE.NS, TCS.NS)
crypto_price — coin, vs""",
    "sports" to "sports_scores — sport(nfl|nba|mlb|nhl|soccer)",
    "translate" to "translate — text, to, from  (codes: ta,hi,fr,es,de,ja,zh,ar)",
    "memory" to """memory_store — key, value, namespace ; memory_recall — key ; memory_list — namespace ; memory_clear — namespace""",
    "files" to """file_write — filename, content, append ; file_read — filename ; file_edit — filename, old_text, new_text
file_list — (no args) ; file_search — query, search_in(name|content|both) ; file_download — url, filename ; file_delete — filename
file.save_text — filename, content  (saves to Downloads/Knit) ; file.save_pdf — filename, title, body  (saves to Downloads/Knit)""",
    "data" to """csv_query — csv, filter_col, filter_val, limit ; json_query — json, path""",
    "history" to """conversation_search — query, limit ; recent_conversations — limit""",
    "comms" to """phone_call — number ; send_sms — number, message ; send_email — to, subject, body ; share_content — text, title""",
    "deviceutil" to """open_url — url ; set_timer — seconds, label ; set_alarm — hour, minute, label
calendar_add — title, start, end, description, location ; calendar_read — days_ahead, max_events ; contacts_search — query, max_results""",
    "apps" to """OTHER APPS (open or send to installed apps; the user taps the final Send):
app.list — (no args, returns installed apps) ; app.open — app(whatsapp|telegram|instagram|youtube|spotify|maps|chrome…)
whatsapp.send — text, number(optional, country code no +) ; app.deep_link — uri(https, geo:, tel:, whatsapp://, tg://, spotify:)""",
    "gmail" to """GMAIL (only when the user has connected Gmail in Settings):
gmail.list_unread — max, query(optional Gmail search: from:boss, has:attachment, newer_than:1d)
gmail.get — id ; gmail.set_priority — id, priority(high|low|none)
gmail.create_draft — to, subject, body, reply_to_id(threads the reply)
gmail.send_draft — draft_id, to, subject, body  (pops a confirm dialog; only call after the user says to send)""",
)

/**
 * Builds the tool addendum for an agent. [scope] is the agent's category keys;
 * empty = all sections (the full cheat-sheet). Unknown keys are ignored.
 */
fun toolsAddendum(scope: Collection<String> = emptyList()): String {
    val keys = scope.map { it.trim().lowercase() }.filter { it.isNotEmpty() }.toSet()
    val sections = if (keys.isEmpty()) TOOL_DOC_SECTIONS else TOOL_DOC_SECTIONS.filter { it.first in keys }
    if (sections.isEmpty()) return ADDENDUM_HEADER  // scope matched nothing → just the format rule
    return ADDENDUM_HEADER + "\n" + sections.joinToString("\n") { it.second }
}

/** Full cheat-sheet (all tools) — the default when an agent declares no scope. */
val ON_DEVICE_TOOLS_ADDENDUM: String = toolsAddendum()
