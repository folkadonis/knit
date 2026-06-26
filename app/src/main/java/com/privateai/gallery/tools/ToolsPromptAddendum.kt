package com.privateai.gallery.tools

/**
 * Appended to the system prompt of any agent with usesTools=true.
 *
 * Compact on purpose: this whole block is prefilled before the model emits its
 * first token (and re-prefilled on the first message of every fresh chat), so
 * its length directly drives time-to-first-token on-device. It lists every tool
 * with its arg names — enough for the model to form the call — without the
 * multi-line examples that used to ~triple its size.
 */
const val ON_DEVICE_TOOLS_ADDENDUM: String = """

You have on-device tools. Use one ONLY when it genuinely helps; for general knowledge, answer directly.
To call a tool, output ONLY one JSON object on its own line, then stop:
{"tool":"<name>","args":{...}}
After the result comes back, reply in plain language — never output raw JSON as your final answer.

Tools (name — args):
web_fetch — url
wikipedia — topic
news_headlines — topic, limit  (topic: worldnews, technology, science, india…)
hacker_news — limit
arxiv_search — query, limit, category(cs.AI, cs.LG, physics…)
pubmed_search — query, limit
weather — city, days, units
maps_search — query
maps_directions — destination, origin, mode(driving|walking|transit|bicycling)
places_search — query, limit
time.now — (no args)
date_calc — date, add_days  OR  from, to
calculator — expression
unit_converter — value, from, to
currency_convert — amount, from, to
stock_price — symbol  (Indian: RELIANCE.NS, TCS.NS)
crypto_price — coin, vs
sports_scores — sport(nfl|nba|mlb|nhl|soccer)
translate — text, to, from  (codes: ta,hi,fr,es,de,ja,zh,ar)
memory_store — key, value, namespace ; memory_recall — key ; memory_list — namespace ; memory_clear — namespace
file_write — filename, content, append ; file_read — filename ; file_edit — filename, old_text, new_text
file_list — (no args) ; file_search — query, search_in(name|content|both) ; file_download — url, filename ; file_delete — filename
file.save_text — filename, content  (saves to Downloads/Knit) ; file.save_pdf — filename, title, body  (saves to Downloads/Knit)
csv_query — csv, filter_col, filter_val, limit ; json_query — json, path
conversation_search — query, limit ; recent_conversations — limit
phone_call — number ; send_sms — number, message ; send_email — to, subject, body ; open_url — url
share_content — text, title ; set_timer — seconds, label ; set_alarm — hour, minute, label
calendar_add — title, start, end, description, location ; calendar_read — days_ahead, max_events
contacts_search — query, max_results

OTHER APPS (open or send to installed apps; the user taps the final Send):
app.list — (no args, returns installed apps) ; app.open — app(whatsapp|telegram|instagram|youtube|spotify|maps|chrome…)
whatsapp.send — text, number(optional, country code no +) ; app.deep_link — uri(https, geo:, tel:, whatsapp://, tg://, spotify:)

GMAIL (only when the user has connected Gmail in Settings):
gmail.list_unread — max, query(optional Gmail search: from:boss, has:attachment, newer_than:1d)
gmail.get — id ; gmail.set_priority — id, priority(high|low|none)
gmail.create_draft — to, subject, body, reply_to_id(threads the reply)
gmail.send_draft — draft_id, to, subject, body  (pops a confirm dialog; only call after the user says to send)
"""
