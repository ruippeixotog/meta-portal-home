package net.ruippeixotog.metaportaldash.core

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

data class CalendarEvent(
    val id: String,
    val title: String,
    val start: Instant,
    val end: Instant,
    val allDay: Boolean,
    val calendar: String,
    val color: Long,
    val location: String? = null,
    val description: String? = null,
    val guests: List<String> = emptyList(),
    val meeting: String? = null,
) {
    fun on(day: LocalDate, zone: ZoneId): Boolean =
        start < day.plusDays(1).atStartOfDay(zone).toInstant() && end > day.atStartOfDay(zone).toInstant()
}

/** One of the account's calendars, and whether its events are shown. */
data class CalendarInfo(val id: String, val name: String, val color: Long, val shown: Boolean)

interface CalendarSource {
    val status: StateFlow<Status>
    /** Events from the start of today, for eight days, in order. Null until first read. */
    val events: StateFlow<List<CalendarEvent>?>
    val calendars: StateFlow<List<CalendarInfo>>
}

/** Google Calendar, read every [EVERY_MS]. Shows the calendars ticked in Google Calendar, except where [chosen] says otherwise. */
class GoogleCalendar(
    private val http: OkHttpClient,
    private val session: Session,
    private val zone: ZoneId = ZoneId.systemDefault(),
    private val api: String = "https://www.googleapis.com/calendar/v3",
    private val chosen: StateFlow<Map<String, Boolean>> = MutableStateFlow(emptyMap()),
) : CalendarSource {
    override val status = MutableStateFlow(if (session.signedIn) Status.CONNECTING else Status.SIGN_IN)
    override val events = MutableStateFlow<List<CalendarEvent>?>(null)

    override val calendars = MutableStateFlow<List<CalendarInfo>>(emptyList())

    suspend fun run() {
        while (true) {
            if (!session.signedIn) {
                status.value = Status.SIGN_IN
                events.value = null
                calendars.value = emptyList()
                delay(500)
                continue
            }
            val used = chosen.value
            try {
                events.value = read()
                status.value = Status.ONLINE
                withTimeoutOrNull(EVERY_MS) { chosen.first { it != used } }
            } catch (_: AuthException) {
            } catch (_: IOException) {
                status.value = Status.OFFLINE
                delay(EVERY_MS)
            }
        }
    }

    suspend fun read(): List<CalendarEvent> = coroutineScope {
        val from = LocalDate.now(zone).atStartOfDay(zone).toInstant()
        val to = LocalDate.now(zone).plusDays(8).atStartOfDay(zone).toInstant()
        val picks = chosen.value
        val all = pages("$api/users/me/calendarList", emptyMap()).map { it to info(it, picks) }
        val main = all.firstOrNull { (it.first["primary"] as? JsonPrimitive)?.booleanOrNull == true }?.second
        val birthdays = main?.let { CalendarInfo(BIRTHDAYS, "Birthdays", 0xFFF2A0B5, picks[BIRTHDAYS] ?: it.shown) }
        calendars.value = (all.map { it.second } + listOfNotNull(birthdays)).sortedBy { it.name.lowercase() }
        all.filter { (_, it) -> it.shown || it == main && birthdays?.shown == true }
            .map { (calendar, info) ->
                async {
                    events(calendar, from, to).mapNotNull { (event, birthday) ->
                        if (!birthday || birthdays == null) event.takeIf { info.shown }
                        else event.copy(calendar = birthdays.name, color = birthdays.color).takeIf { birthdays.shown }
                    }
                }
            }
            .awaitAll().flatten()
            // The same meeting appears in each calendar invited to it.
            .distinctBy { it.id to it.start }
            .sortedWith(compareBy({ !it.allDay }, { it.start }))
    }

    /** Each event, and whether it is a birthday. */
    private suspend fun events(calendar: JsonObject, from: Instant, to: Instant): List<Pair<CalendarEvent, Boolean>> {
        val url = api.toHttpUrl().newBuilder().addPathSegment("calendars").addPathSegment(calendar.str("id")!!).addPathSegment("events").build()
        return pages(url.toString(), mapOf(
            "singleEvents" to "true", "orderBy" to "startTime", "maxResults" to "250",
            "timeMin" to from.toString(), "timeMax" to to.toString(),
        )).mapNotNull { o -> parseEvent(o, calendar, zone)?.let { it to (o.str("eventType") == "birthday") } }
    }

    private suspend fun pages(url: String, query: Map<String, String>): List<JsonObject> {
        val items = ArrayList<JsonObject>()
        var next: String? = null
        do {
            val page = get(url, if (next == null) query else query + ("pageToken" to next))
            page.arr("items").mapTo(items) { it.jsonObject }
            next = page.str("nextPageToken")
        } while (next != null)
        return items
    }

    private suspend fun get(url: String, query: Map<String, String>): JsonObject {
        val access = session.access()
        return withContext(Dispatchers.IO) {
            val full = url.toHttpUrl().newBuilder().apply { query.forEach { (k, v) -> addQueryParameter(k, v) } }.build()
            http.newCall(Request.Builder().url(full).header("Authorization", "Bearer $access").build()).execute().use {
                if (!it.isSuccessful) throw IOException("Calendar returned ${it.code}")
                json.parseToJsonElement(it.body!!.string()).jsonObject
            }
        }
    }

    companion object {
        const val EVERY_MS = 30_000L

        /** Google keeps birthdays in the main calendar. They are listed here as a calendar of their own. */
        const val BIRTHDAYS = "birthdays"

        private fun name(calendar: JsonObject) = calendar.str("summaryOverride") ?: calendar.str("summary").orEmpty()
        private fun color(calendar: JsonObject) = calendar.str("backgroundColor")?.removePrefix("#")?.toLongOrNull(16)?.or(0xFF000000) ?: 0xFF7BA7F7

        fun info(calendar: JsonObject, chosen: Map<String, Boolean>): CalendarInfo {
            val id = calendar.str("id").orEmpty()
            return CalendarInfo(id, name(calendar), color(calendar), chosen[id] ?: ((calendar["selected"] as? JsonPrimitive)?.booleanOrNull == true))
        }

        fun parseEvent(o: JsonObject, calendar: JsonObject, zone: ZoneId): CalendarEvent? {
            if (o.str("status") == "cancelled") return null
            val guests = o.arr("attendees").map { it.jsonObject }
            if (guests.any { (it["self"] as? JsonPrimitive)?.booleanOrNull == true && it.str("responseStatus") == "declined" }) return null
            val allDay = o.obj("start")?.str("date") != null
            fun time(key: String): Instant? = o.obj(key)?.let { t ->
                t.str("date")?.let { LocalDate.parse(it).atStartOfDay(zone).toInstant() } ?: t.str("dateTime")?.let(::parseInstant)
            }
            return CalendarEvent(
                id = o.str("iCalUID") ?: o.str("id") ?: return null,
                title = o.str("summary") ?: "Busy",
                start = time("start") ?: return null,
                end = time("end") ?: return null,
                allDay = allDay,
                calendar = name(calendar),
                color = color(calendar),
                location = o.str("location"),
                description = o.str("description")?.replace(Regex("<br ?/?>|</p>"), "\n")?.replace(Regex("<[^>]+>"), "")
                    ?.replace("&nbsp;", " ")?.replace("&amp;", "&")?.trim()?.ifEmpty { null },
                guests = guests.filter { (it["resource"] as? JsonPrimitive)?.booleanOrNull != true }.mapNotNull { it.str("displayName") ?: it.str("email") },
                meeting = o.str("hangoutLink"),
            )
        }
    }
}
