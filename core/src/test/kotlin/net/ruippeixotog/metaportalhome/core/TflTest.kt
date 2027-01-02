package net.ruippeixotog.metaportalhome.core

import java.time.Instant
import java.util.Collections
import java.util.concurrent.TimeUnit
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import net.ruippeixotog.metaportalhome.core.sources.DirectionsProblem
import net.ruippeixotog.metaportalhome.core.sources.DirectionsSource.Companion.HOME
import net.ruippeixotog.metaportalhome.core.sources.Journey
import net.ruippeixotog.metaportalhome.core.sources.Leg
import net.ruippeixotog.metaportalhome.core.sources.Line
import net.ruippeixotog.metaportalhome.core.sources.Tfl
import net.ruippeixotog.metaportalhome.core.sources.Transport
import net.ruippeixotog.metaportalhome.core.sources.TripEnd
import net.ruippeixotog.metaportalhome.core.sources.TripTime
import net.ruippeixotog.metaportalhome.core.sources.bestFirst
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest

private fun leg(
    mode: String,
    from: String,
    to: String,
    start: String,
    end: String,
    more: String = "",
) =
    """{"mode":{"id":"$mode"},"departurePoint":{"commonName":"$from","stopLetter":"J"},"arrivalPoint":{"commonName":"$to"},
    "departureTime":"2026-07-01T$start:00","arrivalTime":"2026-07-01T$end:00"$more}"""

private fun route(id: String, name: String, towards: String) =
    ""","routeOptions":[{"name":"$name","directions":["$towards"],"lineIdentifier":{"id":"$id"}}]"""

private const val STRATFORD = "Stratford Underground Station"
private const val BANK = "Bank Underground Station"

private val central =
    route("central", "Central", "Edgware Road (Circle Line) Underground Station") +
        ""","path":{"stopPoints":[{},{},{}]},"disruptions":[
        {"category":"RealTime","type":"lineInfo","description":"Central line: Severe delays"},
        {"category":"RealTime","type":"stopInfo","description":"Bank: No step free access"},
        {"category":"Information","type":"lineInfo","description":"Carry water"}]"""

/** Leaves at 13:05 and arrives at 13:25. */
private val tube =
    """{"fare":{"totalCost":310},"legs":[
    ${leg("walking", "21 STATION STREET, LONDON", STRATFORD, "13:05", "13:11")},
    ${leg("tube", STRATFORD, BANK, "13:11", "13:22", central)},
    ${leg("walking", BANK, "1 POULTRY, LONDON", "13:22", "13:25")}]}"""

/** Leaves at 13:01 and arrives at 13:30. */
private val bus =
    """{"legs":[${leg("bus", "High Street", "Stratford (London) Rail Station", "13:01", "13:30", route("25", "25", "City"))}]}"""

/** Leaves at 13:03 and arrives at 13:40. */
private val overground =
    """{"legs":[${leg("overground", "Stratford", "Camden Road", "13:03", "13:40", route("mildmay", "Mildmay", "Richmond"))}]}"""

private val taxi = """{"legs":[${leg("taxi", "High Street", "City", "13:00", "13:05")}]}"""

class TflTest {
    private val server = MockWebServer()
    private val asked = Collections.synchronizedList(ArrayList<String>())
    private var delay = 0L

    @BeforeTest
    fun start() {
        server.dispatcher =
            object : Dispatcher() {
                override fun dispatch(request: RecordedRequest): MockResponse {
                    val url = request.requestUrl!!
                    asked += request.path!!
                    val words = url.queryParameter("query") ?: url.queryParameter("q")
                    return answer(url.encodedPath, words, url.queryParameter("journeyPreference"))
                }
            }
        server.start()
    }

    @AfterTest fun stop() = server.shutdown()

    private fun answer(path: String, words: String?, preference: String?): MockResponse {
        if (path.endsWith("/51.5,-0.16")) return MockResponse().setResponseCode(404)
        return MockResponse()
            .setHeadersDelay(delay, TimeUnit.MILLISECONDS)
            .setBody(
                when {
                    preference == "LeastInterchange" -> """{"journeys":[$bus,$overground]}"""
                    "Journey" in path -> """{"journeys":[$bus,$tube,$taxi]}"""
                    "StopPoint" in path ->
                        """{"matches":[{"name":"Hyde Park (Leeds) Rail Station","icsId":"4","lat":53.8,"lon":-1.5},{"name":"Hyde Park Corner Underground Station","icsId":"1","lat":51.5,"lon":-0.15},{"name":"London Bank","icsId":"3","lat":51.51,"lon":-0.09}]}"""
                    words == "Hyde Park" ->
                        """[{"lat":"51.5","lon":"-0.16","name":"Hyde Park","display_name":"Hyde Park, 12, Park Lane, Mayfair, City of Westminster, Greater London"}]"""
                    words == "EC2Y 8DS" ->
                        """[{"lat":"51.52","lon":"-0.09","name":"EC2Y 8DS","display_name":"EC2Y 8DS, City of London"}]"""
                    else -> "[]"
                },
            )
    }

    private fun tfl(
        home: String? = "51.54, -0.01",
        http: OkHttpClient = OkHttpClient(),
        saved: Map<String, String> = mapOf("Work" to "bank station"),
        followed: Set<String> = emptySet(),
        now: String = "2026-07-01T12:00:00Z",
    ): Tfl {
        val url = server.url("/").toString()
        return Tfl(
            http,
            { home },
            saved,
            followed,
            api = url,
            search = url,
            now = { Instant.parse(now) },
        )
    }

    @Test
    fun `journeys are read with their lines, places and notices`() {
        val journey = Tfl.parse("""{"journeys":[$tube]}""", "Home", "Work").single()
        val (walk, ride, last) = journey.legs
        assertEquals("Home" to "Stratford", walk.from to walk.to)
        assertNull(walk.line)
        assertEquals("central" to "Central", ride.line?.run { id to name })
        assertEquals(Transport.TUBE, ride.transport)
        assertEquals("Edgware Road (Circle Line)", ride.towards)
        assertEquals("J", ride.stop)
        assertEquals(3, ride.stops)
        assertEquals(listOf("Central line: Severe delays"), ride.notices)
        assertEquals("Bank" to "Work", last.from to last.to)
        // London is an hour ahead of UTC in July.
        assertEquals(Instant.parse("2026-07-01T12:05:00Z"), journey.start)
        assertEquals(20L to 310, journey.minutes to journey.pence)
        val other = Tfl.parse("""{"journeys":[$bus]}""", "Home", "Work").single().legs.single()
        assertEquals("High Street" to "Stratford", other.from to other.to)
    }

    @Test
    fun `saved places are known by name, and looked up once`() = runBlocking {
        val tfl = tfl()
        val found = tfl.directions("work")
        tfl.directions("Work")
        assertEquals("Home" to "Work", found.from.name to found.to.name)
        assertEquals("London Bank", found.to.address)
        assertEquals(1, asked.count { "StopPoint" in it })
        assertEquals(2, asked.count { it == "/Journey/JourneyResults/51.54,-0.01/to/3" })
        // The one that arrives first is the best, and a taxi isn't public transport.
        assertEquals(listOf(20L, 29L, 37L), found.journeys.map { it.minutes })
    }

    @Test
    fun `leaving now, only journeys that can still be caught are given`() = runBlocking {
        val tfl = tfl(now = "2026-07-01T12:03:59Z")
        assertEquals(listOf(20L, 37L), tfl.directions("Work").journeys.map { it.minutes })
        val time = TripTime(Instant.parse("2026-07-01T12:00:00Z"), arriving = false)
        assertEquals(3, tfl.directions("Work", time = time).journeys.size)
        val late = tfl(now = "2026-07-01T12:06:00Z")
        assertFailsWith<DirectionsProblem> { late.directions("Work") }
        Unit
    }

    @Test
    fun `other places are found by postcode or name`() = runBlocking {
        val tfl = tfl()
        val hall = tfl.directions("Concert Hall, Silk St, London EC2Y 8DS, UK").to
        assertEquals("Concert Hall" to "EC2Y 8DS", hall.name to hall.address)
        assertEquals("51.52,-0.09", hall.code)
        assertFalse(asked.any { "StopPoint" in it })
        // The park is not the station whose name starts with the same words.
        val park = assertFailsWith<DirectionsProblem> { tfl.directions("Hyde Park") }
        assertEquals("No way was found from Home to Hyde Park", park.message)
        val nowhere = assertFailsWith<DirectionsProblem> { tfl.directions("Room 2") }
        assertEquals("“Room 2” wasn’t found in London", nowhere.message)
        assertFailsWith<DirectionsProblem> { tfl(home = null).directions("Work") }
        Unit
    }

    @Test
    fun `a search finds stations, then other places, which directions take by code`() =
        runBlocking {
            val tfl = tfl()
            val (station, park) = tfl.search("Hyde Park")
            assertEquals(TripEnd("Hyde Park Corner", null, "1"), station)
            assertEquals("Hyde Park" to "12 Park Lane, Mayfair", park.name to park.address)
            assertEquals(2, tfl.search("Hyde Park").size)
            assertEquals(2, asked.size)
            assertEquals(station, tfl.directions(station.code).to)
            assertEquals(park, tfl.directions(HOME, park.code).from)
            assertEquals(emptyList(), tfl.search("Room 2"))
            val postcode = tfl.search("EC2Y 8DS").single()
            assertEquals("EC2Y 8DS" to "City of London", postcode.name to postcode.address)
        }

    @Test
    fun `to be there by a time, the last to leave in time is best`() = runBlocking {
        suspend fun leaving(by: String): List<Instant> {
            val time = TripTime(Instant.parse("2026-07-01T${by}Z"), arriving = true)
            return tfl().directions("Work", time = time).journeys.map { it.start }
        }
        val first = Instant.parse("2026-07-01T12:01:00Z")
        val last = Instant.parse("2026-07-01T12:05:00Z")
        val late = Instant.parse("2026-07-01T12:03:00Z")
        assertEquals(listOf(last, first, late), leaving(by = "12:31:00"))
        assertContains(asked.last(), "date=20260701&time=1331&timeIs=Arriving")
    }

    @Test
    fun `each change is worth ten minutes`() {
        val noon = Instant.parse("2026-07-01T12:00:00Z")
        fun at(minute: Long) = noon.plusSeconds(minute * 60)
        fun journey(start: Long, end: Long, changes: Int): Journey {
            val ride = Leg(Transport.TUBE, Line("central", "Central"), "", "", at(start), at(end))
            val walk = ride.copy(transport = Transport.WALK, line = null)
            return Journey(listOf(walk) + List(changes + 1) { ride } + walk)
        }
        fun best(vararg journeys: Journey, time: TripTime? = null) =
            journeys.toList().bestFirst(time).first()
        val direct = journey(20, 60, changes = 0)
        assertEquals(0 to 2, direct.changes to journey(0, 9, changes = 2).changes)

        assertEquals(direct, best(journey(20, 51, changes = 1), direct))
        val sooner = journey(20, 50, changes = 1)
        assertEquals(sooner, best(direct, sooner))
        assertEquals(direct, best(journey(20, 41, changes = 2), direct))

        val by = TripTime(at(60), arriving = true)
        assertEquals(direct, best(journey(29, 60, changes = 1), direct, time = by))
        val later = journey(30, 60, changes = 1)
        assertEquals(later, best(direct, later, time = by))
        assertEquals(later, best(journey(40, 61, changes = 0), later, time = by))
    }

    @Test
    fun `only the places that are shown are followed`() = runBlocking {
        val tfl =
            tfl(saved = mapOf("Work" to "bank", "Gym" to "51.5, -0.2"), followed = setOf("Gym"))
        val following = launch { tfl.run() }
        withTimeout(5_000) { tfl.ways.first { it.isNotEmpty() } }
        following.cancel()
        assertEquals(setOf("Gym"), tfl.ways.value.keys)
        assertEquals(2, asked.count { "Journey" in it })
    }

    @Test
    fun `a slow answer is waited for`() = runBlocking {
        delay = 300
        val hasty = OkHttpClient.Builder().readTimeout(100, TimeUnit.MILLISECONDS).build()
        assertEquals(3, tfl(http = hasty).directions("51.52, -0.09").journeys.size)
    }

    @Test
    fun `the ways with the fewest changes are added to the fastest ones`() = runBlocking {
        val journeys = tfl().directions("Work").journeys
        // Both answers have the bus.
        assertEquals(
            listOf(Transport.TUBE, Transport.BUS, Transport.OVERGROUND),
            journeys.map { journey -> journey.legs.first { it.line != null }.transport },
        )
        assertEquals("Mildmay", journeys.last().legs.single().line?.name)
    }

    @Test
    fun `the layout says where home and the other places are`() {
        fun layout(source: String, widget: String = "") =
            """
            sources:
              t: {type: tfl$source}
            pages: [{title: Home, widgets: [{type: directions, source: t, at: [0, 0], size: [3, 3]$widget}]}]
            """
                .trimIndent()
        val places = ", home: E15 1AZ, places: {Work: Bank, Gym: Angel}"
        fun shown(widget: String) =
            ConfigParser.parse(layout(places, widget))
                .widgetsOf<WidgetConfig.Directions>("t")
                .single()
                .shown(listOf("Work", "Gym"))
        assertEquals(listOf("Work", "Gym"), shown(""))
        assertEquals(listOf("Gym"), shown(", places: [Gym]"))
        val unknown = assertFailsWith<ConfigException> { shown(", places: [Pub]") }
        assertContains(unknown.message!!, "no place called 'Pub'")
        for ((source, problem) in
            listOf(
                ", places: {Work: Bank}" to "t.home: is needed",
                ", home: ' ', places: {Work: Bank}" to "t.home: is empty",
                ", home: E15 1AZ, places: {Work: ''}" to "t.places: each needs",
                ", home: E15 1AZ" to "needs places",
            )) {
            val found = assertFailsWith<ConfigException> { ConfigParser.parse(layout(source)) }
            assertContains(found.message!!, problem)
        }
    }
}
