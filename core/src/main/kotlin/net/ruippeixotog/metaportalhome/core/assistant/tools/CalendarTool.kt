package net.ruippeixotog.metaportalhome.core.assistant.tools

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import kotlinx.serialization.json.*
import net.ruippeixotog.metaportalhome.core.sources.CalendarEvent
import net.ruippeixotog.metaportalhome.core.sources.together
import net.ruippeixotog.metaportalhome.core.str

/** Each account gives its events, or null while they can't be read. */
fun calendarTool(
    accounts: Accounts<() -> List<CalendarEvent>?>,
    zone: ZoneId = ZoneId.systemDefault(),
) =
    Tool(
        "get_calendar",
        "The events in the family's calendars, from one date to another. Only the next few weeks are known. Events can't be added or changed." +
            if (accounts.several) " Say whose the events are." else "",
        accounts.addTo(
            parameters(
                "from" to field("string", "First date, as YYYY-MM-DD"),
                "to" to field("string", "Last date, as YYYY-MM-DD"),
                required = listOf("from", "to"),
            ),
            together = true,
        ),
    ) { args, _ ->
        val used = accounts.some(args) ?: return@Tool accounts.ask()
        val read = used.map { it.name to it.source() }
        val missing = read.filter { it.second == null }.map { it.first }
        if (missing.size == read.size)
            return@Tool failure(
                "The calendar isn't available. It may need signing in, in the settings",
            )
        val from =
            args.date("from") ?: return@Tool failure("from must be a date such as 2026-01-31")
        val to = args.date("to") ?: from
        val start = from.atStartOfDay(zone).toInstant()
        val end = to.plusDays(1).atStartOfDay(zone).toInstant()
        // A meeting that several people are in is listed once.
        val found =
            read
                .flatMap { (name, events) -> events.orEmpty().map { it to name } }
                .filter { (it, _) -> it.start < end && it.end > start }
                .groupBy({ (it, _) -> it.id to it.start }, { it })
                .values
                .map { same ->
                    together(same.map { it.first }) to same.mapNotNull { it.second }.distinct()
                }
                .sortedBy { (it, _) -> it.start }
                .take(40)
        val events = buildJsonArray {
            found.forEach { (e, whose) ->
                addJsonObject {
                    if (accounts.several) put("whose", whose.joinToString(" and "))
                    put("title", e.title)
                    put("calendar", e.calendars.joinToString(" and ") { it.name })
                    put("all_day", e.allDay)
                    put("location", e.location)
                    put("start", local(e.start, e.allDay, zone))
                    put("end", local(e.end, e.allDay, zone))
                }
            }
        }
        ToolResult(
            if (!accounts.several) events
            else
                buildJsonObject {
                    put("accounts_read", (used.map { it.name } - missing.toSet()).joinToString())
                    if (missing.isNotEmpty()) put("accounts_unavailable", missing.joinToString())
                    put("events", events)
                },
            Card.Events(found.map { it.first }).takeIf { found.isNotEmpty() },
        )
    }

private fun JsonObject.date(key: String) = runCatching { LocalDate.parse(str(key)) }.getOrNull()

private fun local(time: Instant, dateOnly: Boolean, zone: ZoneId) =
    time.atZone(zone).let {
        if (dateOnly) it.toLocalDate().toString() else it.toLocalDateTime().toString()
    }
