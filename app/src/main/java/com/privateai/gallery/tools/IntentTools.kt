package com.privateai.gallery.tools

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.AlarmClock
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive

fun sendSmsTool(context: Context): Tool = Tool(
    name = "send_sms",
    description = "Opens the SMS app to send a message. User taps Send. No permission needed. " +
        "Args: number (phone number), message (optional pre-filled text).",
    example = """{"tool":"send_sms","args":{"number":"+14155552671","message":"On my way!"}}""",
    execute = { args ->
        val number = args["number"]?.jsonPrimitive?.contentOrNull
            ?: throw IllegalArgumentException("missing 'number'")
        val message = args["message"]?.jsonPrimitive?.contentOrNull ?: ""
        val uri = Uri.parse("smsto:$number")
        val intent = Intent(Intent.ACTION_SENDTO, uri).apply {
            putExtra("sms_body", message)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
        buildJsonObject {
            put("launched", JsonPrimitive(true))
            put("number", JsonPrimitive(number))
        }
    },
)

fun sendEmailTool(context: Context): Tool = Tool(
    name = "send_email",
    description = "Opens the email app with a pre-filled draft. User taps Send. No permission needed. " +
        "Args: to (email address), subject (optional), body (optional).",
    example = """{"tool":"send_email","args":{"to":"friend@example.com","subject":"Hello","body":"Hi there!"}}""",
    execute = { args ->
        val to = args["to"]?.jsonPrimitive?.contentOrNull
            ?: throw IllegalArgumentException("missing 'to'")
        val subject = args["subject"]?.jsonPrimitive?.contentOrNull ?: ""
        val body = args["body"]?.jsonPrimitive?.contentOrNull ?: ""
        val intent = Intent(Intent.ACTION_SENDTO, Uri.parse("mailto:$to")).apply {
            putExtra(Intent.EXTRA_SUBJECT, subject)
            putExtra(Intent.EXTRA_TEXT, body)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
        buildJsonObject {
            put("launched", JsonPrimitive(true))
            put("to", JsonPrimitive(to))
        }
    },
)

fun mapsSearchTool(context: Context): Tool = Tool(
    name = "maps_search",
    description = "Opens Google Maps (or default maps app) to search for a place or address. " +
        "Args: query (place name, address, or 'directions from X to Y').",
    example = """{"tool":"maps_search","args":{"query":"best coffee shops near me"}}""",
    execute = { args ->
        val query = args["query"]?.jsonPrimitive?.contentOrNull
            ?: throw IllegalArgumentException("missing 'query'")
        val uri = Uri.parse("geo:0,0?q=${Uri.encode(query)}")
        val intent = Intent(Intent.ACTION_VIEW, uri).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
        buildJsonObject {
            put("launched", JsonPrimitive(true))
            put("query", JsonPrimitive(query))
        }
    },
)

fun setTimerTool(context: Context): Tool = Tool(
    name = "set_timer",
    description = "Sets a countdown timer using the clock app. " +
        "Args: seconds (required, total duration in seconds), label (optional).",
    example = """{"tool":"set_timer","args":{"seconds":300,"label":"Coffee"}}""",
    execute = { args ->
        val seconds = args["seconds"]?.jsonPrimitive?.content?.toIntOrNull()
            ?: throw IllegalArgumentException("missing or non-numeric 'seconds'")
        val label = args["label"]?.jsonPrimitive?.contentOrNull ?: ""
        val intent = Intent(AlarmClock.ACTION_SET_TIMER).apply {
            putExtra(AlarmClock.EXTRA_LENGTH, seconds)
            putExtra(AlarmClock.EXTRA_MESSAGE, label)
            putExtra(AlarmClock.EXTRA_SKIP_UI, false)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
        buildJsonObject {
            put("launched", JsonPrimitive(true))
            put("seconds", JsonPrimitive(seconds))
            if (label.isNotBlank()) put("label", JsonPrimitive(label))
        }
    },
)

fun shareContentTool(context: Context): Tool = Tool(
    name = "share_content",
    description = "Opens the Android share sheet to share text via any app (WhatsApp, Telegram, email, etc.). " +
        "Args: text (required), title (optional, shown as share dialog title).",
    example = """{"tool":"share_content","args":{"text":"Check this out: https://example.com","title":"Share link"}}""",
    execute = { args ->
        val text = args["text"]?.jsonPrimitive?.contentOrNull
            ?: throw IllegalArgumentException("missing 'text'")
        val title = args["title"]?.jsonPrimitive?.contentOrNull ?: "Share"
        val intent = Intent.createChooser(
            Intent(Intent.ACTION_SEND).apply {
                type = "text/plain"
                putExtra(Intent.EXTRA_TEXT, text)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            },
            title,
        ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(intent)
        buildJsonObject {
            put("launched", JsonPrimitive(true))
            put("text_length", JsonPrimitive(text.length))
        }
    },
)

fun setAlarmTool(context: Context): Tool = Tool(
    name = "set_alarm",
    description = "Sets an alarm using the clock app. " +
        "Args: hour (0–23), minute (0–59), label (optional), days (optional list of day ints: 0=Mon, 6=Sun).",
    example = """{"tool":"set_alarm","args":{"hour":7,"minute":30,"label":"Wake up"}}""",
    execute = { args ->
        val hour = args["hour"]?.jsonPrimitive?.content?.toIntOrNull()
            ?: throw IllegalArgumentException("missing 'hour'")
        val minute = args["minute"]?.jsonPrimitive?.content?.toIntOrNull()
            ?: throw IllegalArgumentException("missing 'minute'")
        val label = args["label"]?.jsonPrimitive?.contentOrNull ?: ""
        val intent = Intent(AlarmClock.ACTION_SET_ALARM).apply {
            putExtra(AlarmClock.EXTRA_HOUR, hour)
            putExtra(AlarmClock.EXTRA_MINUTES, minute)
            if (label.isNotBlank()) putExtra(AlarmClock.EXTRA_MESSAGE, label)
            putExtra(AlarmClock.EXTRA_SKIP_UI, false)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
        buildJsonObject {
            put("launched", JsonPrimitive(true))
            put("hour", JsonPrimitive(hour))
            put("minute", JsonPrimitive(minute))
        }
    },
)
