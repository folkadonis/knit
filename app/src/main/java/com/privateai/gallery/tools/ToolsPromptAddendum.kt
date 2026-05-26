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

INFORMATION & WEB
{"tool":"web_fetch","args":{"url":"<full URL>"}}
  — Fetches a URL, returns stripped text (up to 4000 chars).

{"tool":"wikipedia","args":{"topic":"<topic>"}}
  — Returns the Wikipedia intro for a topic.

{"tool":"news_headlines","args":{"topic":"worldnews","limit":5}}
  — Top news from Reddit. topic: worldnews, technology, science, india, etc.

{"tool":"hacker_news","args":{"limit":5}}
  — Top stories from Hacker News (tech/startup focus).

WEATHER & MAPS
{"tool":"weather","args":{"city":"Chennai","days":3,"units":"celsius"}}
  — Forecast via Open-Meteo (free). units: celsius or fahrenheit.

{"tool":"maps_search","args":{"query":"coffee shops near Sholinganallur"}}
  — Opens Google Maps to search for a place.

DATE & TIME
{"tool":"time.now","args":{}}
  — Current local date and time.

{"tool":"date_calc","args":{"date":"today","add_days":30}}
  — Shift a date. Use "today" or YYYY-MM-DD. Options: add_days, add_weeks, add_months, add_years.

{"tool":"date_calc","args":{"from":"2024-01-01","to":"2024-06-30"}}
  — Days between two dates.

MATH & UNITS
{"tool":"calculator","args":{"expression":"(3+4)*5"}}
  — Arithmetic. Supports + - * / ^ % and parentheses.

{"tool":"unit_converter","args":{"value":240,"from":"ml","to":"cup"}}
  — Converts units (volume, weight, distance, temperature, time).

FINANCE
{"tool":"currency_convert","args":{"amount":100,"from":"USD","to":"INR"}}
  — Live exchange rates via Frankfurter. Codes: USD, EUR, GBP, INR, JPY, CAD, AUD, CHF.

{"tool":"stock_price","args":{"symbol":"AAPL"}}
  — Current stock price (Yahoo Finance). Use .NS suffix for Indian stocks e.g. RELIANCE.NS.

{"tool":"crypto_price","args":{"coin":"bitcoin","vs":"usd"}}
  — Crypto price via CoinGecko. Coin ids: bitcoin, ethereum, solana, dogecoin, etc.

TRANSLATION
{"tool":"translate","args":{"text":"Hello!","to":"ta","from":"en"}}
  — Translates text (MyMemory, free). Lang codes: ta=Tamil, fr=French, es=Spanish, de=German, ja=Japanese, zh=Chinese, ar=Arabic.

MEMORY (persists across conversations)
{"tool":"memory_store","args":{"key":"user_name","value":"Folk","namespace":"global"}}
{"tool":"memory_recall","args":{"key":"user_name"}}
{"tool":"memory_list","args":{"namespace":"global"}}
{"tool":"memory_clear","args":{"namespace":"global"}}

FILES (Knit's private storage)
{"tool":"file_write","args":{"filename":"notes.txt","content":"...","append":false}}
{"tool":"file_read","args":{"filename":"notes.txt"}}
{"tool":"file_list","args":{}}
{"tool":"file_delete","args":{"filename":"notes.txt"}}

DEVICE (opens the relevant app, user confirms)
{"tool":"phone_call","args":{"number":"+14155552671"}}
{"tool":"send_sms","args":{"number":"+14155552671","message":"On my way!"}}
{"tool":"send_email","args":{"to":"friend@example.com","subject":"Hi","body":"..."}}
{"tool":"open_url","args":{"url":"https://example.com"}}
{"tool":"set_timer","args":{"seconds":300,"label":"Coffee"}}
{"tool":"set_alarm","args":{"hour":7,"minute":30,"label":"Wake up"}}
{"tool":"calendar_add","args":{"title":"Meeting","start":"2024-06-01T09:00","end":"2024-06-01T09:30","description":"optional","location":"optional"}}
{"tool":"calendar_read","args":{"days_ahead":7,"max_events":10}}
  — Requires READ_CALENDAR permission.
{"tool":"contacts_search","args":{"query":"Folk","max_results":5}}
  — Requires READ_CONTACTS permission.
"""
