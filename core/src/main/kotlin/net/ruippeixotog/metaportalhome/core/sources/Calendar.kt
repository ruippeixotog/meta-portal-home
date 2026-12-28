package net.ruippeixotog.metaportalhome.core.sources

import java.io.IOException
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import net.ruippeixotog.metaportalhome.core.AuthException
import net.ruippeixotog.metaportalhome.core.Session
import net.ruippeixotog.metaportalhome.core.arr
import net.ruippeixotog.metaportalhome.core.flag
import net.ruippeixotog.metaportalhome.core.get
import net.ruippeixotog.metaportalhome.core.obj
import net.ruippeixotog.metaportalhome.core.parseObject
import net.ruippeixotog.metaportalhome.core.query
import net.ruippeixotog.metaportalhome.core.str
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient

/** An event in one [calendar], and in the [others] once its copies are put together. */
data class CalendarEvent(
    val id: String,
    val title: String,
    val start: Instant,
    val end: Instant,
    val allDay: Boolean,
    val calendar: String,
    val calendarId: String,
    val color: Long,
    val location: String? = null,
    val description: String? = null,
    val guests: List<String> = emptyList(),
    val meeting: String? = null,
    val others: List<CalendarInfo> = emptyList(),
) {
    /** Every calendar it is in. */
    val calendars: List<CalendarInfo>
        get() = listOf(CalendarInfo(calendarId, calendar, color, true)) + others

    /** The colours of its calendars, without repeats. */
    val colors: List<Long>
        get() = calendars.map { it.color }.distinct()

    fun on(day: LocalDate, zone: ZoneId): Boolean =
        start < day.plusDays(1).atStartOfDay(zone).toInstant() &&
            end > day.atStartOfDay(zone).toInstant()
}

/**
 * One of the account's calendars, and whether its events are shown by widgets that make no choice
 * about it.
 */
data class CalendarInfo(val id: String, val name: String, val color: Long, val shown: Boolean)

/** The first of an event's [copies] in several calendars, with the calendars of them all. */
fun together(copies: List<CalendarEvent>): CalendarEvent {
    val first = copies.first()
    val all = copies.flatMap { it.calendars }.distinctBy { it.id }
    return first.copy(others = all.filter { it.id != first.calendarId })
}

/**
 * The calendars one widget shows: those in [picks] by their ID, then those called [names], or the
 * account's own choice when there are none.
 */
data class CalendarChoice(
    val names: List<String> = emptyList(),
    val picks: Map<String, Boolean> = emptyMap(),
) {
    fun shows(calendar: CalendarInfo): Boolean =
        picks[calendar.id] ?: if (names.isEmpty()) calendar.shown else calendar.name in names

    /**
     * The widget's part of a source's [events]. A meeting in several of its calendars is listed
     * once, with all of them.
     */
    fun filter(events: List<CalendarEvent>, calendars: List<CalendarInfo>): List<CalendarEvent> {
        val ids = calendars.filter(::shows).map { it.id }.toSet()
        return events
            .filter { it.calendarId in ids }
            .groupBy { it.id to it.start }
            .map { (_, copies) -> together(copies) }
    }
}

/** The first event with a time that starts later on the day of [now]. */
fun List<CalendarEvent>.nextToday(now: ZonedDateTime): CalendarEvent? {
    val today = filter { !it.allDay && it.on(now.toLocalDate(), now.zone) }
    return today.filter { it.start > now.toInstant() }.minByOrNull { it.start }
}

interface CalendarSource : Source {
    override val status: StateFlow<Status>
    /**
     * Events from the start of today, for eight days, in order. Null until first read. They cover
     * the calendars of every widget, and repeat a meeting for each calendar it is in, so they are
     * shown through [CalendarChoice.filter].
     */
    val events: StateFlow<List<CalendarEvent>?>
    val calendars: StateFlow<List<CalendarInfo>>
}

/**
 * Google Calendar, read every [EVERY_MS]. Reads the calendars that at least one of [choices] shows.
 * [defaults] replaces what is ticked in Google Calendar, by calendar ID.
 */
class GoogleCalendar(
    private val http: OkHttpClient,
    private val session: Session,
    private val zone: ZoneId = ZoneId.systemDefault(),
    private val api: String = "https://www.googleapis.com/calendar/v3",
    private val defaults: Map<String, Boolean> = emptyMap(),
    private val choices: StateFlow<List<CalendarChoice>> =
        MutableStateFlow(listOf(CalendarChoice())),
) : CalendarSource {
    override val status =
        MutableStateFlow(if (session.signedIn) Status.CONNECTING else Status.SIGN_IN)
    override val events = MutableStateFlow<List<CalendarEvent>?>(null)

    override val calendars = MutableStateFlow<List<CalendarInfo>>(emptyList())

    override suspend fun run() {
        while (true) {
            if (!session.signedIn) {
                status.value = Status.SIGN_IN
                events.value = null
                calendars.value = emptyList()
                delay(500)
                continue
            }
            val used = choices.value
            try {
                events.value = read()
                status.value = Status.ONLINE
                withTimeoutOrNull(EVERY_MS) { choices.first { it != used } }
            } catch (_: AuthException) {} catch (_: IOException) {
                status.value = Status.OFFLINE
                delay(EVERY_MS)
            }
        }
    }

    suspend fun read(): List<CalendarEvent> = coroutineScope {
        val today = LocalDate.now(zone)
        val from = today.atStartOfDay(zone).toInstant()
        val to = today.plusDays(8).atStartOfDay(zone).toInstant()
        val wanted = choices.value
        fun shown(calendar: CalendarInfo) = wanted.any { it.shows(calendar) }
        val all = pages("$api/users/me/calendarList", emptyMap()).map { it to info(it, defaults) }
        val main = all.firstOrNull { it.first.flag("primary") }?.second
        val birthdays = main?.let {
            CalendarInfo(BIRTHDAYS, "Birthdays", 0xFFF2A0B5, defaults[BIRTHDAYS] ?: it.shown)
        }
        calendars.value =
            (all.map { it.second } + listOfNotNull(birthdays)).sortedBy { it.name.lowercase() }
        val withBirthdays = birthdays != null && shown(birthdays)
        all.filter { (_, it) -> shown(it) || it == main && withBirthdays }
            .map { (calendar, info) ->
                async {
                    events(calendar, from, to).mapNotNull { (event, birthday) ->
                        if (!birthday || birthdays == null) event.takeIf { shown(info) }
                        else
                            event
                                .copy(
                                    calendar = birthdays.name,
                                    calendarId = birthdays.id,
                                    color = birthdays.color,
                                )
                                .takeIf { withBirthdays }
                    }
                }
            }
            .awaitAll()
            .flatten()
            .sortedWith(compareBy({ !it.allDay }, { it.start }))
    }

    /** Each event, and whether it is a birthday. */
    private suspend fun events(
        calendar: JsonObject,
        from: Instant,
        to: Instant,
    ): List<Pair<CalendarEvent, Boolean>> {
        val url =
            api.toHttpUrl()
                .newBuilder()
                .addPathSegment("calendars")
                .addPathSegment(calendar.str("id")!!)
                .addPathSegment("events")
                .build()
        return pages(
                url.toString(),
                mapOf(
                    "singleEvents" to "true",
                    "orderBy" to "startTime",
                    "maxResults" to "250",
                    "timeMin" to from.toString(),
                    "timeMax" to to.toString(),
                ),
            )
            .mapNotNull { o ->
                parseEvent(o, calendar, zone)?.let { it to (o.str("eventType") == "birthday") }
            }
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
            val full = url.toHttpUrl().newBuilder().query(*query.toList().toTypedArray()).build()
            parseObject(http.get(full, "Calendar", "Authorization" to "Bearer $access"))
        }
    }

    companion object {
        const val EVERY_MS = 30_000L

        /**
         * Google keeps birthdays in the main calendar. They are listed here as a calendar of their
         * own.
         */
        const val BIRTHDAYS = "birthdays"

        private fun name(calendar: JsonObject) =
            calendar.str("summaryOverride") ?: calendar.str("summary").orEmpty()

        private fun color(calendar: JsonObject) =
            calendar.str("backgroundColor")?.removePrefix("#")?.toLongOrNull(16)?.or(0xFF000000)
                ?: 0xFF7BA7F7

        fun info(calendar: JsonObject, defaults: Map<String, Boolean>): CalendarInfo {
            val id = calendar.str("id").orEmpty()
            return CalendarInfo(
                id,
                name(calendar),
                color(calendar),
                defaults[id] ?: calendar.flag("selected"),
            )
        }

        fun parseEvent(o: JsonObject, calendar: JsonObject, zone: ZoneId): CalendarEvent? {
            if (o.str("status") == "cancelled") return null
            val guests = o.arr("attendees").map { it.jsonObject }
            if (
                guests.any {
                    it.flag("self") && it.str("responseStatus") == "declined"
                }
            )
                return null
            val allDay = o.obj("start")?.str("date") != null
            fun time(key: String): Instant? =
                o.obj(key)?.let { t ->
                    t.str("date")?.let { LocalDate.parse(it).atStartOfDay(zone).toInstant() }
                        ?: t.str("dateTime")?.let(::parseInstant)
                }
            return CalendarEvent(
                id = o.str("iCalUID") ?: o.str("id") ?: return null,
                title = o.str("summary") ?: "Busy",
                start = time("start") ?: return null,
                end = time("end") ?: return null,
                allDay = allDay,
                calendar = name(calendar),
                calendarId = calendar.str("id").orEmpty(),
                color = color(calendar),
                location = o.str("location"),
                description =
                    o.str("description")
                        ?.replace(Regex("<br ?/?>|</p>"), "\n")
                        ?.replace(Regex("<[^>]+>"), "")
                        ?.replace("&nbsp;", " ")
                        ?.replace("&amp;", "&")
                        ?.trim()
                        ?.ifEmpty { null },
                guests =
                    guests
                        .filter { !it.flag("resource") }
                        .mapNotNull { it.str("displayName") ?: it.str("email") },
                meeting = o.str("hangoutLink"),
            )
        }
    }
}
