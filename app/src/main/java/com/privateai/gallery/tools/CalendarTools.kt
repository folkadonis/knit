package com.privateai.gallery.tools

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.provider.CalendarContract
import androidx.core.content.ContextCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive
import java.text.SimpleDateFormat
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Date
import java.util.Locale

fun calendarReadTool(context: Context): Tool = Tool(
    name = "calendar_read",
    description = "Reads upcoming calendar events. Requires READ_CALENDAR permission (granted at runtime). " +
        "Args: days_ahead (1–30, default 7), max_events (1–20, default 10).",
    example = """{"tool":"calendar_read","args":{"days_ahead":7}}""",
    schema = ToolSchema(listOf(
        ArgSpec("days_ahead", ArgType.INT, description = "default 7"),
        ArgSpec("max_events", ArgType.INT, description = "default 10"),
    )),
    execute = { args ->
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.READ_CALENDAR)
            != PackageManager.PERMISSION_GRANTED
        ) {
            return@Tool buildJsonObject {
                put("error", JsonPrimitive("READ_CALENDAR permission not granted. Go to Android Settings > Apps > Knit > Permissions."))
            }
        }
        val daysAhead = args["days_ahead"]?.jsonPrimitive?.content?.toIntOrNull()?.coerceIn(1, 30) ?: 7
        val maxEvents = args["max_events"]?.jsonPrimitive?.content?.toIntOrNull()?.coerceIn(1, 20) ?: 10
        withContext(Dispatchers.IO) { readCalendar(context, daysAhead, maxEvents) }
    },
)

fun calendarAddTool(context: Context): Tool = Tool(
    name = "calendar_add",
    description = "Opens the calendar app to create an event. No permission needed — user confirms in the calendar app. " +
        "Args: title (required), start (ISO datetime 'YYYY-MM-DDTHH:MM'), end (ISO datetime), " +
        "description (optional), location (optional).",
    example = """{"tool":"calendar_add","args":{"title":"Team standup","start":"2024-06-01T09:00","end":"2024-06-01T09:30"}}""",
    execute = { args ->
        val title = args["title"]?.jsonPrimitive?.contentOrNull
            ?: throw IllegalArgumentException("missing 'title'")
        val startRaw = args["start"]?.jsonPrimitive?.contentOrNull
            ?: throw IllegalArgumentException("missing 'start'")
        val endRaw = args["end"]?.jsonPrimitive?.contentOrNull

        val fmt = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm")
        val zone = ZoneId.systemDefault()
        val startMs = LocalDateTime.parse(startRaw, fmt).atZone(zone).toInstant().toEpochMilli()
        val endMs = endRaw?.let {
            runCatching { LocalDateTime.parse(it, fmt).atZone(zone).toInstant().toEpochMilli() }.getOrNull()
        } ?: (startMs + 3_600_000L)

        val intent = Intent(Intent.ACTION_INSERT, CalendarContract.Events.CONTENT_URI).apply {
            putExtra(CalendarContract.EXTRA_EVENT_BEGIN_TIME, startMs)
            putExtra(CalendarContract.EXTRA_EVENT_END_TIME, endMs)
            putExtra(CalendarContract.Events.TITLE, title)
            args["description"]?.jsonPrimitive?.contentOrNull?.let {
                putExtra(CalendarContract.Events.DESCRIPTION, it)
            }
            args["location"]?.jsonPrimitive?.contentOrNull?.let {
                putExtra(CalendarContract.Events.EVENT_LOCATION, it)
            }
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
        buildJsonObject {
            put("launched", JsonPrimitive(true))
            put("title", JsonPrimitive(title))
            put("start", JsonPrimitive(startRaw))
        }
    },
)

private fun readCalendar(context: Context, daysAhead: Int, maxEvents: Int): kotlinx.serialization.json.JsonObject {
    val now = System.currentTimeMillis()
    val end = now + daysAhead * 86_400_000L
    val displayFmt = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US)
    val projection = arrayOf(
        CalendarContract.Events._ID,
        CalendarContract.Events.TITLE,
        CalendarContract.Events.DTSTART,
        CalendarContract.Events.DTEND,
        CalendarContract.Events.EVENT_LOCATION,
        CalendarContract.Events.ALL_DAY,
    )
    val selection = "${CalendarContract.Events.DTSTART} >= ? AND ${CalendarContract.Events.DTSTART} <= ? " +
        "AND ${CalendarContract.Events.DELETED} = 0"
    val selArgs = arrayOf(now.toString(), end.toString())
    val events = mutableListOf<kotlinx.serialization.json.JsonObject>()
    runCatching {
        context.contentResolver.query(
            CalendarContract.Events.CONTENT_URI,
            projection,
            selection,
            selArgs,
            "${CalendarContract.Events.DTSTART} ASC",
        )?.use { cursor ->
            while (cursor.moveToNext() && events.size < maxEvents) {
                val title = cursor.getString(cursor.getColumnIndexOrThrow(CalendarContract.Events.TITLE)) ?: ""
                val start = cursor.getLong(cursor.getColumnIndexOrThrow(CalendarContract.Events.DTSTART))
                val dtend = cursor.getLong(cursor.getColumnIndexOrThrow(CalendarContract.Events.DTEND))
                val location = cursor.getString(cursor.getColumnIndexOrThrow(CalendarContract.Events.EVENT_LOCATION))
                val allDay = cursor.getInt(cursor.getColumnIndexOrThrow(CalendarContract.Events.ALL_DAY)) == 1
                events += buildJsonObject {
                    put("title", JsonPrimitive(title))
                    put("start", JsonPrimitive(if (allDay) displayFmt.format(Date(start)).take(10) else displayFmt.format(Date(start))))
                    put("end", JsonPrimitive(if (allDay) displayFmt.format(Date(dtend)).take(10) else displayFmt.format(Date(dtend))))
                    if (!location.isNullOrBlank()) put("location", JsonPrimitive(location))
                    if (allDay) put("all_day", JsonPrimitive(true))
                }
            }
        }
    }
    return buildJsonObject {
        put("days_ahead", JsonPrimitive(daysAhead))
        put("event_count", JsonPrimitive(events.size))
        put("events", buildJsonArray { events.forEach { add(it) } })
    }
}
