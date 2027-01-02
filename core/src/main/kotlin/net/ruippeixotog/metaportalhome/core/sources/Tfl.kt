package net.ruippeixotog.metaportalhome.core.sources

import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import net.ruippeixotog.metaportalhome.core.HttpProblem
import net.ruippeixotog.metaportalhome.core.get
import net.ruippeixotog.metaportalhome.core.json
import net.ruippeixotog.metaportalhome.core.num
import net.ruippeixotog.metaportalhome.core.obj
import net.ruippeixotog.metaportalhome.core.objects
import net.ruippeixotog.metaportalhome.core.parseObject
import net.ruippeixotog.metaportalhome.core.query
import net.ruippeixotog.metaportalhome.core.str
import net.ruippeixotog.metaportalhome.core.strings
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient

/**
 * Journeys by public transport in London, from Transport for London's open data. Places other than
 * stations are found in OpenStreetMap, through Nominatim. Neither needs an account.
 *
 * An answer has only about three journeys, often all on the fastest lines. The ways with the fewest
 * changes, without National Rail, are asked for as well.
 *
 * [saved] are the places it knows by name. The ways to those [followed] are read every [EVERY_MS].
 */
class Tfl(
    http: OkHttpClient,
    private val home: () -> String?,
    private val saved: Map<String, String>,
    private val followed: Set<String> = emptySet(),
    private val api: String = "https://api.tfl.gov.uk",
    private val search: String = "https://nominatim.openstreetmap.org",
    private val now: () -> Instant = Instant::now,
) : DirectionsSource {
    override val places
        get() = saved.keys

    override val ways = MutableStateFlow<Map<String, Directions>>(emptyMap())

    /** Transport for London sometimes takes over 10 seconds to answer. */
    private val http = http.newBuilder().readTimeout(30, TimeUnit.SECONDS).build()

    /** What was found for each text or code, which is null for nothing. */
    private val found = HashMap<String, TripEnd?>()
    private val searches = HashMap<String, List<TripEnd>>()
    private val finding = Mutex()
    private var lastSearch = 0L

    override suspend fun run() {
        while (followed.isNotEmpty()) {
            for (place in followed) {
                try {
                    val way = directions(place)
                    ways.update { it + (place to way) }
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {}
            }
            delay(if (ways.value.size == followed.size) EVERY_MS else RETRY_MS)
        }
    }

    override suspend fun search(text: String): List<TripEnd> =
        withContext(Dispatchers.IO) {
            finding.withLock {
                searches.getOrPut(text) {
                    (stations(text).take(MOST_STATIONS) + addresses(text))
                        .distinctBy { it.name to it.address }
                        .onEach { found[it.code] = it }
                }
            }
        }

    override suspend fun directions(to: String, from: String, time: TripTime?): Directions =
        withContext(Dispatchers.IO) {
            val start = find(from)
            val end = find(to)
            val url =
                api.toHttpUrl()
                    .newBuilder()
                    .addPathSegments("Journey/JourneyResults")
                    .addPathSegment(start.code)
                    .addPathSegment("to")
                    .addPathSegment(end.code)
            if (time != null) {
                val at = time.at.atZone(zone)
                url.query(
                    "date" to DateTimeFormatter.ofPattern("yyyyMMdd").format(at),
                    "time" to DateTimeFormatter.ofPattern("HHmm").format(at),
                    "timeIs" to if (time.arriving) "Arriving" else "Departing",
                )
            }
            val asked = now()
            val fastest = url.build()
            val simplest =
                url.query("journeyPreference" to "LeastInterchange", "mode" to OWN_MODES).build()
            val all =
                listOf(fastest, simplest)
                    .map { async { journeys(it, start, end) } }
                    .awaitAll()
                    .flatten()
                    .distinctBy { it.legs }
            val found = Directions(start, end, all.bestFirst(time))
            val directions = if (time == null) found.after(asked) else found
            if (directions.journeys.isEmpty())
                throw DirectionsProblem("No way was found from ${start.name} to ${end.name}")
            directions
        }

    private fun journeys(url: HttpUrl, from: TripEnd, to: TripEnd): List<Journey> =
        try {
            parse(http.get(url, "Directions"), from.name, to.name)
        } catch (e: HttpProblem) {
            if (e.code == 404) emptyList() else throw e
        }

    private suspend fun find(place: String): TripEnd {
        val name = place.trim()
        val known =
            if (name.equals(DirectionsSource.HOME, ignoreCase = true))
                DirectionsSource.HOME to
                    (home() ?: throw DirectionsProblem("It isn’t known where home is"))
            else saved.toList().firstOrNull { it.first.equals(name, ignoreCase = true) }
        if (known == null) return lookUp(name)
        val found = lookUp(known.second)
        return found.copy(
            name = known.first,
            address = listOfNotNull(found.name, found.address).joinToString(),
        )
    }

    /** Looks up a [text] once, and one at a time. */
    private suspend fun lookUp(text: String): TripEnd {
        val place = finding.withLock {
            if (text !in found)
                found[text] =
                    if (coordinates.matches(text)) TripEnd(text, null, text.replace(" ", ""))
                    else station(text) ?: addresses(text).firstOrNull()
            found[text]
        }
        return place ?: throw DirectionsProblem("“$text” wasn’t found in London")
    }

    /** The station with this name, which can leave out that it is in London. */
    private fun station(text: String): TripEnd? {
        val name = stopName(text)
        return stations(text).firstOrNull { station ->
            listOf(name, "London $name").any { it.equals(station.name, ignoreCase = true) }
        }
    }

    /** The stations around London with [text] in their name. */
    private fun stations(text: String): List<TripEnd> {
        if (postcode.containsMatchIn(text)) return emptyList()
        val name = stopName(text)
        val url =
            api.toHttpUrl()
                .newBuilder()
                .addPathSegments("StopPoint/Search")
                .query("query" to name, "modes" to STATION_MODES)
                .build()
        return parseObject(http.get(url, "Directions")).objects("matches").mapNotNull { match ->
            val station = stopName(match.str("name").orEmpty())
            val near = match.within("lat", LATITUDES) && match.within("lon", LONGITUDES)
            if (!near || !station.contains(name, ignoreCase = true)) null
            else match.str("icsId")?.let { TripEnd(station, null, it) }
        }
    }

    /** The places at an address. The postcode in it, if any, says best where that is. */
    private suspend fun addresses(text: String): List<TripEnd> {
        val postcode = postcode.find(text)?.value
        val name = text.substringBefore(',').trim()
        if (postcode != null)
            onMap(postcode).firstOrNull()?.let {
                return listOf(
                    if (postcode == name) it else it.copy(name = name, address = postcode),
                )
            }
        return onMap(text)
    }

    private suspend fun onMap(text: String): List<TripEnd> {
        // Nominatim allows one search a second.
        delay(lastSearch + 1_000 - System.currentTimeMillis())
        lastSearch = System.currentTimeMillis()
        val url =
            search
                .toHttpUrl()
                .newBuilder()
                .addPathSegment("search")
                .query(
                    "q" to text,
                    "format" to "jsonv2",
                    "limit" to "$MOST_ADDRESSES",
                    "viewbox" to LONDON,
                    "bounded" to "1",
                )
                .build()
        val answer = http.get(url, "The search for places", "User-Agent" to "home-dashboard")
        return json
            .parseToJsonElement(answer)
            .jsonArray
            .map { it.jsonObject }
            .map { match ->
                // The number of a house is a part of its own.
                val address =
                    match.str("display_name").orEmpty().replace(houseNumber, "$1 ").split(", ")
                TripEnd(
                    match.str("name")?.ifEmpty { null } ?: text,
                    address.drop(1).take(2).joinToString().ifEmpty { null },
                    "${match.str("lat")},${match.str("lon")}",
                )
            }
    }

    companion object {
        const val EVERY_MS = 2 * 60_000L
        const val RETRY_MS = 60_000L
        private const val MOST_STATIONS = 3
        private const val MOST_ADDRESSES = 5

        /** The corners of Greater London, as west, north, east and south. */
        private const val LONDON = "-0.56,51.72,0.34,51.26"

        /** Where stations are used from London, which reaches its airports and Reading. */
        private val LATITUDES = 51.1..51.95
        private val LONGITUDES = -1.0..0.4
        private const val STATION_MODES = "tube,overground,elizabeth-line,dlr,tram,national-rail"

        /** The ways to travel besides National Rail. */
        private const val OWN_MODES =
            "tube,overground,elizabeth-line,dlr,tram,bus,river-bus,cable-car,walking"

        private val zone = ZoneId.of("Europe/London")
        private val coordinates = Regex("""-?\d+(\.\d+)?, *-?\d+(\.\d+)?""")
        private val houseNumber = Regex("""(?<=, )(\d+[A-Za-z]?), """)
        private val postcode =
            Regex("""\b[A-Z]{1,2}\d[A-Z\d]? *\d[A-Z]{2}\b""", RegexOption.IGNORE_CASE)
        private val stationWords =
            Regex(
                """( \(London\))?( (Underground|Tube|Rail|Train|DLR))?( Station| Tram Stop)$""",
                RegexOption.IGNORE_CASE,
            )

        private fun JsonObject.within(key: String, range: ClosedRange<Double>) =
            num(key)?.let { it in range } == true

        private fun stopName(name: String) = name.replace(stationWords, "")

        /** Null for the ways to travel that are never asked for, such as a taxi. */
        private fun transport(mode: String?): Transport? =
            when (mode) {
                "walking" -> Transport.WALK
                "tube" -> Transport.TUBE
                "overground" -> Transport.OVERGROUND
                "elizabeth-line" -> Transport.ELIZABETH
                "dlr" -> Transport.DLR
                "tram" -> Transport.TRAM
                "national-rail",
                "international-rail" -> Transport.TRAIN
                "bus",
                "coach",
                "replacement-bus" -> Transport.BUS
                "river-bus",
                "river-tour" -> Transport.BOAT
                "cable-car" -> Transport.CABLE_CAR
                else -> null
            }

        /** Reads the journeys between places called [from] and [to]. */
        fun parse(text: String, from: String, to: String): List<Journey> =
            parseObject(text).objects("journeys").mapNotNull { o ->
                val all = o.objects("legs")
                val legs = all.mapNotNull(::leg)
                if (legs.isEmpty() || legs.size < all.size) return@mapNotNull null
                // A walk starts and ends at an address, which has no name.
                val named = legs.mapIndexed { i, leg ->
                    if (leg.transport != Transport.WALK) leg
                    else
                        leg.copy(
                            from = if (i == 0) from else leg.from,
                            to = if (i == legs.lastIndex) to else leg.to,
                        )
                }
                Journey(named, o.obj("fare")?.num("totalCost")?.toInt())
            }

        private fun leg(o: JsonObject): Leg? {
            val mode = o.obj("mode")?.str("id")
            val transport = transport(mode) ?: return null
            val route = o.objects("routeOptions").firstOrNull()
            fun stop(key: String) = stopName(o.obj(key)?.str("commonName").orEmpty())
            fun time(key: String): Instant? =
                o.str(key)?.let { LocalDateTime.parse(it).atZone(zone).toInstant() }
            return Leg(
                transport = transport,
                line = if (transport == Transport.WALK) null else line(route, mode),
                from = stop("departurePoint"),
                to = stop("arrivalPoint"),
                start = time("departureTime") ?: return null,
                end = time("arrivalTime") ?: return null,
                towards =
                    route?.strings("directions")?.firstOrNull()?.let(::stopName)?.ifEmpty { null },
                stop = o.obj("departurePoint")?.str("stopLetter")?.ifEmpty { null },
                stops = o.obj("path")?.objects("stopPoints")?.size ?: 0,
                notices = notices(o),
            )
        }

        private fun line(route: JsonObject?, mode: String?): Line {
            val id = route?.obj("lineIdentifier")?.str("id").orEmpty()
            val name = route?.str("name").orEmpty().removeSuffix(" line")
            return Line(
                id,
                when (mode) {
                    "tram" -> "Tram"
                    "replacement-bus" -> "$name replacement"
                    else -> name
                },
            )
        }

        /** What is wrong with a line. Notices about stops are mostly about lifts and entrances. */
        private fun notices(leg: JsonObject): List<String> =
            leg.objects("disruptions")
                .filter {
                    it.str("category") in setOf("RealTime", "PlannedWork") &&
                        it.str("type") != "stopInfo"
                }
                .mapNotNull { it.str("description")?.trim()?.ifEmpty { null } }
                .distinct()
    }
}
