package com.privateai.gallery.tools

/**
 * Instruction block injected into any agent's system prompt when the user
 * flips the in-chat web search toggle. Kept verbatim with the Web Researcher
 * agent's tool instructions so model behaviour is consistent regardless of
 * which agent is calling search.
 */
const val WEB_SEARCH_PROMPT_ADDENDUM: String = """

You also have one extra tool you may use: web_search. Use it ONLY when the user asks for current information, recent events, or facts you genuinely don't know. For everything else, answer directly without calling it.

When you call the tool, output ONLY a single JSON object on its own and stop:
{"tool":"web_search","args":{"query":"<concise query>"}}

For "latest" / "recent" / "news" questions, narrow with the optional time_range arg ("day", "month", or "year"):
{"tool":"web_search","args":{"query":"India budget highlights","time_range":"month"}}

After you receive the tool_result, write the final answer in plain language and cite the URLs returned.

If web_search returns an error saying Cloud tools are off, tell the user to enable Cloud tools in Settings. Don't fabricate current-events answers.
"""
