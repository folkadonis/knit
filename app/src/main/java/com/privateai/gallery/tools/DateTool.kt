package com.privateai.gallery.tools

import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit

fun dateCalcTool(): Tool = Tool(
    name = "date_calc",
    description = "Performs date arithmetic. " +
        "Mode 1 — shift a date: date (YYYY-MM-DD or 'today'), plus optional add_days/add_weeks/add_months/add_years (negative to subtract). " +
        "Mode 2 — diff two dates: from (YYYY-MM-DD), to (YYYY-MM-DD). " +
        "Returns result date and days_from_today.",
    example = """{"tool":"date_calc","args":{"date":"today","add_days":30}}""",
    execute = { args ->
        val fmt = DateTimeFormatter.ISO_LOCAL_DATE
        val today = LocalDate.now()

        val fromRaw = args["from"]?.jsonPrimitive?.contentOrNull
        val toRaw = args["to"]?.jsonPrimitive?.contentOrNull

        if (fromRaw != null && toRaw != null) {
            val fromDate = if (fromRaw == "today") today else LocalDate.parse(fromRaw, fmt)
            val toDate = if (toRaw == "today") today else LocalDate.parse(toRaw, fmt)
            val diff = ChronoUnit.DAYS.between(fromDate, toDate)
            buildJsonObject {
                put("from", JsonPrimitive(fromDate.format(fmt)))
                put("to", JsonPrimitive(toDate.format(fmt)))
                put("days_between", JsonPrimitive(diff))
            }
        } else {
            val dateRaw = args["date"]?.jsonPrimitive?.contentOrNull ?: "today"
            var date = if (dateRaw == "today") today else LocalDate.parse(dateRaw, fmt)

            args["add_days"]?.jsonPrimitive?.content?.toLongOrNull()?.let { date = date.plusDays(it) }
            args["add_weeks"]?.jsonPrimitive?.content?.toLongOrNull()?.let { date = date.plusWeeks(it) }
            args["add_months"]?.jsonPrimitive?.content?.toLongOrNull()?.let { date = date.plusMonths(it) }
            args["add_years"]?.jsonPrimitive?.content?.toLongOrNull()?.let { date = date.plusYears(it) }

            val daysFromToday = ChronoUnit.DAYS.between(today, date)
            buildJsonObject {
                put("result", JsonPrimitive(date.format(fmt)))
                put("days_from_today", JsonPrimitive(daysFromToday))
                put("day_of_week", JsonPrimitive(date.dayOfWeek.name.lowercase().replaceFirstChar { it.uppercase() }))
            }
        }
    },
)
