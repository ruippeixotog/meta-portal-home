package net.ruippeixotog.metaportalhome.core.assistant.tools

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import kotlinx.serialization.json.*
import net.ruippeixotog.metaportalhome.core.sources.CalendarEvent
import net.ruippeixotog.metaportalhome.core.str

fun calendarTool(zone: ZoneId = ZoneId.systemDefault(), events: () -> List<CalendarEvent>?) =
    Tool(
        "get_calendar",
        "The events in the family's calendars, from one date to another. Only the next few weeks are known. Events can't be added or changed.",
        parameters(
            "from" to field("string", "First date, as YYYY-MM-DD"),
            "to" to field("string", "Last date, as YYYY-MM-DD"),
            required = listOf("from", "to"),
        ),
    ) { args, _ ->
        val all =
            events()
                ?: return@Tool failure(
                    "The calendar isn't available. It may need signing in, in the settings",
                )
        val from =
            args.date("from") ?: return@Tool failure("from must be a date such as 2026-01-31")
        val to = args.date("to") ?: from
        val start = from.atStartOfDay(zone).toInstant()
        val end = to.plusDays(1).atStartOfDay(zone).toInstant()
        val found = all.filter { it.start < end && it.end > start }.sortedBy { it.start }.take(40)
        ToolResult(
            buildJsonArray {
                found.forEach { e ->
                    addJsonObject {
                        put("title", e.title)
                        put("calendar", e.calendar)
                        put("all_day", e.allDay)
                        put("location", e.location)
                        put("start", local(e.start, e.allDay, zone))
                        put("end", local(e.end, e.allDay, zone))
                    }
                }
            },
            Card.Events(found).takeIf { found.isNotEmpty() },
        )
    }

private fun JsonObject.date(key: String) = runCatching { LocalDate.parse(str(key)) }.getOrNull()

private fun local(time: Instant, dateOnly: Boolean, zone: ZoneId) =
    time.atZone(zone).let {
        if (dateOnly) it.toLocalDate().toString() else it.toLocalDateTime().toString()
    }
