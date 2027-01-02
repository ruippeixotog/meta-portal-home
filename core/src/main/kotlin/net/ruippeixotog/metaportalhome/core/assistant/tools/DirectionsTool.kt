package net.ruippeixotog.metaportalhome.core.assistant.tools

import java.io.IOException
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import kotlinx.serialization.json.*
import net.ruippeixotog.metaportalhome.core.num
import net.ruippeixotog.metaportalhome.core.sources.DirectionsProblem
import net.ruippeixotog.metaportalhome.core.sources.DirectionsSource
import net.ruippeixotog.metaportalhome.core.sources.DirectionsSource.Companion.HOME
import net.ruippeixotog.metaportalhome.core.sources.Journey
import net.ruippeixotog.metaportalhome.core.sources.Leg
import net.ruippeixotog.metaportalhome.core.sources.Transport
import net.ruippeixotog.metaportalhome.core.sources.TripTime
import net.ruippeixotog.metaportalhome.core.str

fun directionsTool(source: DirectionsSource, zone: ZoneId = ZoneId.systemDefault()): Tool {
    val saved = (listOf(HOME) + source.places).joinToString { "\"$it\"" }
    val place = "A saved place ($saved), or the name, address or postcode of a place in London"
    return Tool(
        "get_directions",
        "How to get from one place to another in London by public transport, and how long it takes. Gives the best way, and the screen shows every step of it, so say only how long it takes, when to leave and which lines to take, and any notice that matters. For something in the calendar, give its location, and its start as arrive_by.",
        parameters(
            "to" to field("string", "Where to go. $place"),
            "from" to field("string", "Where to start, if not at home. $place"),
            "arrive_by" to
                field("string", "When to be there, as YYYY-MM-DDTHH:MM, if they said so"),
            "leave_at" to field("string", "When to leave, as YYYY-MM-DDTHH:MM, if that is not now"),
            "choice" to
                field("number", "2 for the second best way, and so on, if they want another one"),
            required = listOf("to"),
        ),
        doing = "Finding the way…",
    ) { args, _ ->
        val to = args.str("to") ?: return@Tool failure("to is needed")
        val by = args.str("arrive_by")
        val time =
            (by ?: args.str("leave_at"))?.let {
                val at =
                    runCatching { LocalDateTime.parse(it).atZone(zone).toInstant() }.getOrNull()
                        ?: return@Tool failure("Times must be such as 2026-01-31T18:30")
                TripTime(at, arriving = by != null)
            }
        val found =
            try {
                source.directions(to, args.str("from") ?: HOME, time)
            } catch (e: DirectionsProblem) {
                return@Tool failure("${e.message}. Another name or a full address may work")
            } catch (_: IOException) {
                return@Tool failure("Directions aren't available right now")
            }
        val choice = args.num("choice")?.toInt() ?: 1
        val journey =
            found.journeys.getOrNull(choice - 1)
                ?: return@Tool failure("Only ${found.journeys.size} ways were found")
        ToolResult(
            buildJsonObject {
                put("from", listOfNotNull(found.from.name, found.from.address).joinToString())
                put("to", listOfNotNull(found.to.name, found.to.address).joinToString())
                put("journey", describe(journey, zone))
            },
            Card.Way(journey),
        )
    }
}

private fun describe(journey: Journey, zone: ZoneId) = buildJsonObject {
    fun time(at: Instant) = at.atZone(zone).toLocalDateTime().toString()
    put("minutes", journey.minutes)
    put("leave", time(journey.start))
    put("arrive", time(journey.end))
    put("fare_pounds", journey.pence?.div(100.0))
    putJsonArray("steps") { journey.legs.forEach { add(describe(it)) } }
}

private fun describe(leg: Leg) = buildJsonObject {
    put("by", leg.transport.name.lowercase())
    put("line", leg.line?.name)
    put("towards", leg.towards)
    put("from", leg.from)
    put("to", leg.to)
    put("minutes", leg.minutes)
    if (leg.transport != Transport.WALK) put("stops", leg.stops)
    if (leg.notices.isNotEmpty())
        putJsonArray("notices") { leg.notices.forEach { add(it.take(300)) } }
}
