package com.privateai.gallery.tools

/**
 * Appended to the system prompt of any agent with usesTools=true.
 * Lists every available on-device tool with its call signature.
 */
const val ON_DEVICE_TOOLS_ADDENDUM: String = """

You have access to on-device tools. Use a tool ONLY when it genuinely helps answer the user's request. For general knowledge, answer directly without calling any tool.

To call a tool, output ONLY a single JSON object on its own line and stop:
{"tool":"<name>","args":{...}}

After you receive the tool result, reply in plain language. Never output raw JSON as your final answer.

WEB & INFORMATION
{"tool":"web_fetch","args":{"url":"<full URL>"}}
{"tool":"wikipedia","args":{"topic":"<topic>"}}
{"tool":"news_headlines","args":{"topic":"worldnews","limit":5}}
  — topic: worldnews, technology, science, india, programming, etc.
{"tool":"hacker_news","args":{"limit":5}}

RESEARCH
{"tool":"arxiv_search","args":{"query":"<terms>","limit":5,"category":"cs.AI"}}
  — categories: cs.AI, cs.LG, physics, math, q-bio, econ, etc.
{"tool":"pubmed_search","args":{"query":"<terms>","limit":5}}

WEATHER & MAPS
{"tool":"weather","args":{"city":"Chennai","days":3,"units":"celsius"}}
{"tool":"maps_search","args":{"query":"coffee shops near me"}}
{"tool":"maps_directions","args":{"destination":"Chennai Airport","origin":"T. Nagar","mode":"driving"}}
  — mode: driving, walking, transit, bicycling
{"tool":"places_search","args":{"query":"pharmacies near Adyar Chennai","limit":5}}

DATE & TIME
{"tool":"time.now","args":{}}
{"tool":"date_calc","args":{"date":"today","add_days":30}}
{"tool":"date_calc","args":{"from":"2024-01-01","to":"2024-06-30"}}

MATH & UNITS
{"tool":"calculator","args":{"expression":"(3+4)*5"}}
{"tool":"unit_converter","args":{"value":240,"from":"ml","to":"cup"}}

FINANCE
{"tool":"currency_convert","args":{"amount":100,"from":"USD","to":"INR"}}
{"tool":"stock_price","args":{"symbol":"AAPL"}}
  — Indian stocks: RELIANCE.NS, TCS.NS, INFY.NS
{"tool":"crypto_price","args":{"coin":"bitcoin","vs":"usd"}}

SPORTS
{"tool":"sports_scores","args":{"sport":"nba"}}
  — sports: nfl, nba, mlb, nhl, soccer
  — soccer leagues: eng.1 (Premier League), esp.1 (La Liga), ger.1 (Bundesliga), usa.1 (MLS)

TRANSLATION
{"tool":"translate","args":{"text":"Hello!","to":"ta","from":"en"}}
  — codes: ta=Tamil, fr=French, es=Spanish, de=German, ja=Japanese, zh=Chinese, ar=Arabic, hi=Hindi

MEMORY (persists across conversations)
{"tool":"memory_store","args":{"key":"user_name","value":"Folk","namespace":"global"}}
{"tool":"memory_recall","args":{"key":"user_name"}}
{"tool":"memory_list","args":{"namespace":"global"}}
{"tool":"memory_clear","args":{"namespace":"global"}}

FILES (Knit's private storage)
{"tool":"file_write","args":{"filename":"notes.txt","content":"...","append":false}}
{"tool":"file_read","args":{"filename":"notes.txt"}}
{"tool":"file_edit","args":{"filename":"notes.txt","old_text":"TODO","new_text":"DONE"}}
{"tool":"file_list","args":{}}
{"tool":"file_search","args":{"query":"meeting","search_in":"both"}}
  — search_in: name, content, both
{"tool":"file_download","args":{"url":"https://example.com/data.txt","filename":"data.txt"}}
{"tool":"file_delete","args":{"filename":"notes.txt"}}

GENERATE FILES TO USER DOWNLOADS (visible in their phone's file manager)
{"tool":"file.save_text","args":{"filename":"meeting-notes.txt","content":"<the full text>"}}
  — Drops a .txt under Downloads/Knit/. Tell the user the path so they can open it.
{"tool":"file.save_pdf","args":{"filename":"report.pdf","title":"<title shown bold on page 1>","body":"<plain text body — line breaks preserved, long lines auto-wrap, content paginates>"}}
  — Drops a PDF under Downloads/Knit/. Use this when the user wants a sharable document, not a chat reply.

DATA
{"tool":"csv_query","args":{"csv":"name,age\nAlice,30","filter_col":"age","filter_val":"30","limit":20}}
{"tool":"json_query","args":{"json":"{\"name\":\"Folk\"}","path":"name"}}

CONVERSATION HISTORY
{"tool":"conversation_search","args":{"query":"<keyword>","limit":10}}
{"tool":"recent_conversations","args":{"limit":5}}

DEVICE (opens the relevant app, user confirms)
{"tool":"phone_call","args":{"number":"+14155552671"}}
{"tool":"send_sms","args":{"number":"+14155552671","message":"On my way!"}}
{"tool":"send_email","args":{"to":"friend@example.com","subject":"Hi","body":"..."}}
{"tool":"open_url","args":{"url":"https://example.com"}}
{"tool":"share_content","args":{"text":"Check this out: https://example.com","title":"Share"}}
{"tool":"set_timer","args":{"seconds":300,"label":"Coffee"}}
{"tool":"set_alarm","args":{"hour":7,"minute":30,"label":"Wake up"}}
{"tool":"calendar_add","args":{"title":"Meeting","start":"2024-06-01T09:00","end":"2024-06-01T09:30","description":"...","location":"..."}}
{"tool":"calendar_read","args":{"days_ahead":7,"max_events":10}}
  — Requires READ_CALENDAR permission.
{"tool":"contacts_search","args":{"query":"Folk","max_results":5}}
  — Requires READ_CONTACTS permission.

OTHER APPS (open or send to apps the user already has installed)
{"tool":"app.list","args":{}}
  — Returns which popular apps are installed. Check this first if unsure what the user has.
{"tool":"app.open","args":{"app":"whatsapp"}}
  — names: whatsapp, telegram, instagram, youtube, spotify, gmail, maps, chrome, x, linkedin… or a package id.
{"tool":"whatsapp.send","args":{"number":"14155552671","text":"On my way"}}
  — Opens WhatsApp with the text pre-filled; the user taps Send. number is optional (country code, no +).
{"tool":"app.deep_link","args":{"uri":"https://wa.me/14155552671?text=Hi"}}
  — Opens any URI in its handling app: https, geo:, tel:, or app schemes (whatsapp://, tg://, spotify:).

GMAIL (only when the user has connected Gmail in Settings)
{"tool":"gmail.list_unread","args":{"max":10,"query":"newer_than:1d"}}
  — query is optional Gmail-search syntax (from:boss, has:attachment, etc.)
{"tool":"gmail.get","args":{"id":"<message id from gmail.list_unread>"}}
{"tool":"gmail.set_priority","args":{"id":"<message id>","priority":"high"}}
  — priority: high, low, none
{"tool":"gmail.create_draft","args":{"to":"alice@example.com","subject":"Re: Status","body":"Hi Alice, ...","reply_to_id":"<original id>"}}
  — reply_to_id is the id from gmail.list_unread; it threads the reply correctly
{"tool":"gmail.send_draft","args":{"draft_id":"<from gmail.create_draft>","to":"alice@example.com","subject":"Re: Status","body":"<exact body>"}}
  — Always pops a confirmation dialog. Only call after the user explicitly says to send.
"""
