package net.ruippeixotog.metaportalhome.core

import java.io.File
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import net.ruippeixotog.metaportalhome.core.sources.CalendarChoice
import net.ruippeixotog.metaportalhome.core.sources.CalendarEvent
import net.ruippeixotog.metaportalhome.core.sources.CalendarInfo
import net.ruippeixotog.metaportalhome.core.sources.Entity
import net.ruippeixotog.metaportalhome.core.sources.GoogleCalendar
import net.ruippeixotog.metaportalhome.core.sources.HomeAssistant
import net.ruippeixotog.metaportalhome.core.sources.OpenMeteo
import net.ruippeixotog.metaportalhome.core.sources.Room
import net.ruippeixotog.metaportalhome.core.sources.Sky
import net.ruippeixotog.metaportalhome.core.sources.Status
import net.ruippeixotog.metaportalhome.core.sources.StockRange
import net.ruippeixotog.metaportalhome.core.sources.WeatherReport
import net.ruippeixotog.metaportalhome.core.sources.YahooStocks
import net.ruippeixotog.metaportalhome.core.sources.nextToday
import net.ruippeixotog.metaportalhome.core.sources.together
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest

class MemoryStore : TokenStore {
    val tokens = HashMap<String, Token>()

    override fun get(key: String) = tokens[key]

    override fun put(key: String, token: Token?) {
        if (token == null) tokens.remove(key) else tokens[key] = token
    }
}

class ConfigTest {
    private fun page(widgets: String) =
        "sources:\n  home: {type: homeassistant, url: 'http://192.168.1.10:8123'}\npages:\n  - title: Home\n    widgets:\n$widgets"

    private fun message(text: String) =
        assertFailsWith<ConfigException> { ConfigParser.parse(text) }.message!!

    @Test
    fun `the sample dashboards are valid`() {
        val files = File("../config").listFiles { f -> f.extension == "yaml" }!!
        assertTrue(files.isNotEmpty())
        files.forEach { ConfigParser.parse(it.readText()) }
    }

    @Test
    fun `mistakes are named`() {
        val clock = "      - {type: clock, at: [0, 0], size: [4, 2]}\n"
        ConfigParser.parse(page(clock))
        assertTrue(
            "overlaps widget 1" in
                message(page(clock + "      - {type: clock, at: [3, 1], size: [2, 2]}\n")),
        )
        assertTrue(
            "goes past" in message(page("      - {type: clock, at: [10, 0], size: [4, 2]}\n")),
        )
        assertTrue(
            "no source called 'nope'" in
                message(
                    page(
                        "      - {type: light, source: nope, entity: light.a, at: [0, 0], size: [2, 2]}\n",
                    ),
                ),
        )
        assertTrue(
            "wrong type" in
                message(
                    page(
                        "      - {type: stocks, source: home, symbols: [{symbol: A}], at: [0, 0], size: [2, 2]}\n",
                    ),
                ),
        )
        assertTrue(
            message(page("      - {type: clock, at: [0, 0], size: [4, 2], colour: red}\n"))
                .startsWith("Line "),
        )
        assertTrue(
            "'switch.twice' is not a vacuum" in
                message(
                    page(clock).replace("url:", "clean_twice: {switch.twice: vacuum.a}, url:"),
                ),
        )
        fun youtube(settings: String, home: String = "") =
            "sources: {${home}y: {type: youtube$settings}}\npages: [{title: Home, widgets: []}]"
        val home = "h: {type: homeassistant, url: 'http://home:8123'}, "
        ConfigParser.parse(youtube(", api_key: k"))
        ConfigParser.parse(youtube(", api_key: k, screens: [media_player.tv]", home))
        assertContains(message(youtube("")), "sources.y.api_key: is needed")
        assertContains(
            message(youtube(", api_key: k, screens: [light.a]", home)),
            "'light.a' is not a media player",
        )
        assertContains(
            message(youtube(", api_key: k, screens: [media_player.tv]")),
            "need a Home Assistant",
        )
        fun limited(volumes: String) =
            youtube(", api_key: k, screens: [media_player.tv], max_volume: {$volumes}", home)
        ConfigParser.parse(limited("media_player.tv: 20"))
        assertContains(message(limited("media_player.tv: 0")), "must be from 1 to 100")
        assertContains(
            message(limited("media_player.other: 20")),
            "'media_player.other' is not one of the screens",
        )
        message("not a dashboard")
        message("")
    }

    @Test
    fun `the idle clock picks a source by itself only when no other fits`() {
        fun layout(idle: String) =
            """
            idle: $idle
            sources:
              c: {type: google_calendar, name: C}
              w: {type: open_meteo, latitude: 1, longitude: 2}
              s: {type: spotify, name: S}
              b: {type: google_calendar, name: B}
            pages: [{title: Home, widgets: []}]
            """
                .trimIndent()

        val default = ConfigParser.parse(layout("{}"))
        assertEquals(listOf("w"), default.idleWeather)
        assertEquals(emptyList(), default.idleNextEvent)
        assertEquals(listOf("s"), default.idleNowPlaying)

        val some = ConfigParser.parse(layout("{weather: [], next_event: [b, c], now_playing: []}"))
        assertEquals(emptyList(), some.idleWeather)
        assertEquals(listOf("b", "c"), some.idleNextEvent)
        assertEquals(emptyList(), some.idleNowPlaying)

        assertContains(message(layout("{weather: [x]}")), "idle.weather: there is no source")
        assertContains(message(layout("{next_event: [s]}")), "idle.next_event: source 's'")
        assertContains(message(layout("{now_playing: [c]}")), "idle.now_playing: source 'c'")
    }

    private fun limits(yaml: String): PriceLimits {
        val rates = "type: energy_rates, source: home, today: event.a, at: [0, 0], size: [4, 2]"
        val config = ConfigParser.parse(page("      - {$rates$yaml}\n"))
        return (config.pages[0].widgets[0] as WidgetConfig.EnergyRates).limits
    }

    @Test
    fun `electricity prices have levels`() {
        fun levels(limits: PriceLimits, vararg pence: Double) = pence.map(limits::levelOf)
        assertEquals(
            listOf(PriceLevel.NEGATIVE, PriceLevel.NEGATIVE, PriceLevel.LOW, PriceLevel.LOW),
            levels(limits(""), -2.96, 0.0, 0.01, 20.0),
        )
        assertEquals(
            listOf(PriceLevel.MEDIUM, PriceLevel.MEDIUM, PriceLevel.HIGH),
            levels(limits(""), 20.01, 30.0, 30.01),
        )
        assertEquals(PriceLimits(10.0, 30.0), limits(", limits: {medium: 10}"))
        for (wrong in
            listOf("{medium: 40}", "{medium: -1}", "{high: .nan}", "{high: .inf}")) assertTrue(
            "limits must be" in
                assertFailsWith<ConfigException> { limits(", limits: $wrong") }.message!!,
        )
    }
}

class GuideTest {
    @Test
    fun `the layouts in the guide and the sample are valid`() {
        val guide = java.io.File("../docs/guide.md").readText()
        val layouts =
            Regex("```yaml\n(.*?)```", RegexOption.DOT_MATCHES_ALL)
                .findAll(guide)
                .map { it.groupValues[1] }
                .filter { "pages:" in it }
                .toList()
        assertTrue(layouts.isNotEmpty())
        (layouts + java.io.File("../config/demo.yaml").readText()).forEach {
            ConfigParser.parse(it)
        }
    }
}

class ParsingTest {
    private val zone = ZoneId.of("Europe/London")
    private val calendar =
        json
            .parseToJsonElement("""{"id":"c","summary":"Work","backgroundColor":"#7bd148"}""")
            .jsonObject

    private fun event(text: String) =
        GoogleCalendar.parseEvent(json.parseToJsonElement(text).jsonObject, calendar, zone)

    @Test
    fun `an event until midnight is not on the next day`() {
        val evening =
            event(
                """{"id":"1","start":{"dateTime":"2026-07-01T20:00:00+01:00"},"end":{"dateTime":"2026-07-02T00:00:00+01:00"}}""",
            )!!
        assertTrue(evening.on(LocalDate.of(2026, 7, 1), zone))
        assertFalse(evening.on(LocalDate.of(2026, 7, 2), zone))
    }

    @Test
    fun `the next event is the first still to start today`() {
        fun at(id: String, start: String, end: String) =
            event("""{"id":"$id","start":{"dateTime":"$start"},"end":{"dateTime":"$end"}}""")!!
        val under = at("under way", "2026-07-01T09:00:00+01:00", "2026-07-01T11:00:00+01:00")
        val late = at("late", "2026-07-01T20:00:00+01:00", "2026-07-01T21:00:00+01:00")
        val soon = at("soon", "2026-07-01T12:00:00+01:00", "2026-07-01T13:00:00+01:00")
        val tomorrow = at("tomorrow", "2026-07-02T08:00:00+01:00", "2026-07-02T09:00:00+01:00")
        val allDay =
            event("""{"id":"day","start":{"date":"2026-07-01"},"end":{"date":"2026-07-02"}}""")!!
        val now = LocalDate.of(2026, 7, 1).atTime(10, 0).atZone(zone)
        assertEquals(soon, listOf(allDay, under, late, soon, tomorrow).nextToday(now))
        assertNull(listOf(allDay, under, tomorrow).nextToday(now))
    }

    @Test
    fun `a device that is off can be reached`() {
        val (off, unknown, unavailable) =
            listOf("off", "unknown", "unavailable").map { Entity("switch.heater", it) }
        assertTrue(off.reachable && off.available)
        assertTrue(unknown.reachable && !unknown.available)
        assertFalse(unavailable.reachable || unavailable.available || unavailable.isOn)
    }

    @Test
    fun `calendar events`() {
        val timed =
            event(
                """{"id":"1","summary":"A","start":{"dateTime":"2026-07-01T09:00:00+01:00"},"end":{"dateTime":"2026-07-01T10:00:00+01:00"},"description":"a<br>b"}""",
            )!!
        assertEquals("2026-07-01T08:00:00Z", timed.start.toString())
        assertEquals(0xFF7BD148, timed.color)
        assertEquals("a\nb", timed.description)
        val days =
            event("""{"id":"2","start":{"date":"2026-07-01"},"end":{"date":"2026-07-03"}}""")!!
        assertTrue(
            days.allDay &&
                days.on(LocalDate.of(2026, 7, 2), zone) &&
                !days.on(LocalDate.of(2026, 7, 3), zone),
        )
        assertNull(
            event(
                """{"id":"3","start":{"date":"2026-07-01"},"end":{"date":"2026-07-02"},"attendees":[{"self":true,"responseStatus":"declined"}]}""",
            ),
        )
    }

    @Test
    fun `prices in pence become pounds, and gaps are skipped`() {
        val text =
            """{"chart":{"result":[{"meta":{"currency":"GBp","symbol":"X.L","regularMarketPrice":250.0,"chartPreviousClose":200.0},
            "timestamp":[1,2,3],"indicators":{"quote":[{"close":[210.0,null,250.0]}]}}]}}"""
        val day = YahooStocks.parse(text, StockRange.DAY)
        assertEquals("GBP", day.currency)
        assertEquals(2.5, day.price)
        assertEquals(25.0, day.percent, 1e-9)
        assertEquals(2, day.points.size)
        assertEquals(2.1, YahooStocks.parse(text, StockRange.YEAR).reference, 1e-9)
    }
}

class SunTest {
    private val place = Place(41.15, -8.61)

    @Test
    fun `sets and rises when the almanac says`() {
        // Porto, in UTC.
        fun near(time: String, rising: Boolean) =
            Sun.at(java.time.Instant.parse(time), place).let {
                assertEquals(-0.83, it.height, 0.6)
                assertEquals(rising, it.rising)
            }
        near("2026-12-21T17:10:00Z", false)
        near("2026-12-21T07:57:00Z", true)
        near("2026-06-21T20:10:00Z", false)
    }

    @Test
    fun `finds the next sunrise and sunset`() {
        val now = java.time.Instant.parse("2026-12-21T23:10:00Z")
        fun off(up: Boolean, time: String) =
            java.time.Duration.between(java.time.Instant.parse(time), Sun.next(up, now, place))
                .abs()
                .toMinutes()
        assertTrue(off(true, "2026-12-22T07:57:00Z") <= 4)
        assertTrue(off(false, "2026-12-22T17:10:00Z") <= 4)
    }

    @Test
    fun `turns dark in the evening and light in the morning`() {
        fun dark(time: String) = Sun.at(java.time.Instant.parse(time), place).dark
        assertTrue(dark("2026-12-21T17:05:00Z"))
        assertTrue(!dark("2026-12-21T16:00:00Z"))
        assertTrue(dark("2026-12-21T07:30:00Z"))
        assertTrue(!dark("2026-12-21T08:10:00Z"))
        assertTrue(!dark("2026-06-21T19:00:00Z"))
    }
}

class HistoryTest {
    private fun at(minutes: Long) = java.time.Instant.EPOCH.plusSeconds(minutes * 60)

    @Test
    fun `a value holds until the next change, and no value is a break`() {
        val points =
            average(
                listOf(at(-5) to 100.0, at(5) to 0.0, at(30) to 80.0, at(40) to null),
                at(0),
                at(50),
                5,
            )
        assertEquals(listOf(50.0, 0.0, 0.0, 80.0), points.take(4).map { it.value })
        assertEquals(0.0 to 100.0, points[0].low to points[0].high)
        assertTrue(points[4].isBreak)
    }

    @Test
    fun `closed hours break a week of prices, and not a year`() {
        val text =
            """{"chart":{"result":[{"meta":{"currency":"USD","symbol":"X","regularMarketPrice":3.0},
            "timestamp":[0,1800,90000,91800],"indicators":{"quote":[{"close":[1.0,2.0,3.0,3.0]}]}}]}}"""
        assertEquals(
            listOf(false, false, true, false, false),
            YahooStocks.parse(text, StockRange.WEEK).points.map { it.isBreak },
        )
        assertEquals(4, YahooStocks.parse(text, StockRange.YEAR).points.size)
    }

    @Test
    fun `a calendar follows Google unless chosen on the device`() {
        val calendar =
            json.parseToJsonElement("""{"id":"a","summary":"A","selected":true}""").jsonObject
        assertTrue(GoogleCalendar.info(calendar, emptyMap()).shown)
        assertTrue(!GoogleCalendar.info(calendar, mapOf("a" to false)).shown)
    }

    @Test
    fun `each widget chooses its calendars`() {
        val calendars = listOf(CalendarInfo("a", "A", 0, true), CalendarInfo("b", "B", 0, false))
        fun shown(choice: CalendarChoice) = calendars.filter(choice::shows).map { it.id }
        assertEquals(listOf("a"), shown(CalendarChoice()))
        assertEquals(listOf("b"), shown(CalendarChoice(names = listOf("B"))))
        assertEquals(
            listOf("a", "b"),
            shown(CalendarChoice(names = listOf("B"), picks = mapOf("a" to true))),
        )

        // One meeting, in both calendars.
        val meeting =
            CalendarEvent(
                "1",
                "Meeting",
                Instant.EPOCH,
                Instant.EPOCH.plusSeconds(3600),
                false,
                "",
                "",
                0,
            )
        val events =
            listOf(
                meeting.copy(calendarId = "a", calendar = "A", color = 1),
                meeting.copy(calendarId = "b", calendar = "B", color = 2),
            )
        val both = CalendarChoice(picks = mapOf("b" to true)).filter(events, calendars).single()
        assertEquals(listOf("A", "B"), both.calendars.map { it.name })
        assertEquals(listOf(1L, 2L), both.colors)
        assertEquals(both, together(listOf(both, events[1])))
        assertEquals(listOf(1L), CalendarChoice().filter(events, calendars).single().colors)
        assertEquals(
            listOf("a"),
            CalendarChoice(picks = mapOf("b" to true)).filter(events, calendars).map {
                it.calendarId
            },
        )
        assertEquals(
            listOf("b"),
            CalendarChoice(picks = mapOf("a" to false, "b" to true)).filter(events, calendars).map {
                it.calendarId
            },
        )
    }

    @Test
    fun `calendar widgets have keys of their own`() {
        fun page(title: String) =
            PageConfig(
                title,
                widgets =
                    listOf(
                        WidgetConfig.Calendar(listOf(0, 0), listOf(1, 1), "c"),
                        WidgetConfig.Calendar(listOf(1, 0), listOf(1, 1), "c", CalendarView.WEEK),
                    ),
            )
        val config = DashboardConfig(pages = listOf(page("One"), page("Two")))
        assertEquals(
            listOf("c/today/0", "c/week/0", "c/today/1", "c/week/1"),
            config.pages
                .flatMap { it.widgets }
                .map { config.calendarKey(it as WidgetConfig.Calendar) },
        )
    }
}

class WeatherTest {
    @Test
    fun `reads a forecast in the place's own days`() = runBlocking {
        val server = MockWebServer()
        // Midnight on 22 December 2026, two hours ahead of UTC.
        server.enqueue(
            MockResponse()
                .setBody(
                    """{"utc_offset_seconds":7200,
            "current":{"temperature_2m":6.8,"apparent_temperature":2.9,"relative_humidity_2m":78,"wind_speed_10m":15.8,"weather_code":0,"is_day":0},
            "hourly":{"time":[1797890400,1797894000],"temperature_2m":[7.0,null],"precipitation_probability":[null,3],"weather_code":[2,3],"is_day":[1,0]},
            "daily":{"time":[1797890400],"temperature_2m_max":[8.3],"temperature_2m_min":[4.8],"precipitation_probability_max":[82],"weather_code":[61]}}""",
                ),
        )
        server.start()
        val report = OpenMeteo(OkHttpClient(), Place(51.5, -0.1), server.url("/").toString()).read()
        val url = server.takeRequest().requestUrl!!
        server.shutdown()
        assertEquals(
            listOf("51.5", "-0.1"),
            listOf(url.queryParameter("latitude"), url.queryParameter("longitude")),
        )
        assertEquals(
            WeatherReport(
                WeatherReport.Now(Sky.CLEAR, true, 6.8, 2.9, 78.0, 15.8),
                listOf(
                    WeatherReport.Hour(
                        Instant.ofEpochSecond(1797890400),
                        Sky.PARTLY_CLOUDY,
                        false,
                        7.0,
                        null,
                    ),
                ),
                listOf(WeatherReport.Day(LocalDate.of(2026, 12, 22), Sky.RAIN, 8.3, 4.8, 82)),
            ),
            report,
        )
    }
}

class BirthdayTest {
    private fun read(
        vararg chosen: Map<String, Boolean>,
    ): Pair<List<CalendarEvent>, List<CalendarInfo>> = runBlocking {
        val day = LocalDate.now()
        val server = MockWebServer()
        server.dispatcher =
            object : Dispatcher() {
                override fun dispatch(request: RecordedRequest) =
                    MockResponse()
                        .setBody(
                            if ("calendarList" in request.path!!)
                                """{"items":[{"id":"me","summary":"Me","primary":true,"selected":true}]}"""
                            else
                                """{"items":[{"id":"1","summary":"Ana","eventType":"birthday","start":{"date":"$day"},"end":{"date":"${day.plusDays(1)}"}},
                    {"id":"2","summary":"Trip","eventType":"default","start":{"date":"$day"},"end":{"date":"${day.plusDays(1)}"}}]}""",
                        )
            }
        server.start()
        val store = MemoryStore().apply { put("k", Token("r", "a", Long.MAX_VALUE)) }
        val http = OkHttpClient()
        val source =
            GoogleCalendar(
                http,
                Session(http, OAuthService("x", "x", "x"), "k", store),
                api = server.url("/v3").toString(),
                choices =
                    kotlinx.coroutines.flow.MutableStateFlow(
                        chosen.map { CalendarChoice(picks = it) },
                    ),
            )
        (source.read() to source.calendars.value).also { server.shutdown() }
    }

    @Test
    fun `birthdays are a calendar of their own`() {
        val (events, calendars) = read(emptyMap())
        assertEquals(
            mapOf("Ana" to "Birthdays", "Trip" to "Me"),
            events.associate { it.title to it.calendar },
        )
        assertEquals(listOf("Birthdays", "Me"), calendars.map { it.name })
        assertEquals(listOf("Trip"), read(mapOf("birthdays" to false)).first.map { it.title })
        assertEquals(
            listOf("Ana"),
            read(mapOf("me" to false, "birthdays" to true)).first.map { it.title },
        )
        assertEquals(
            setOf("Ana", "Trip"),
            read(mapOf("me" to false), mapOf("birthdays" to false)).first.map { it.title }.toSet(),
        )
    }
}

class SignInTest {
    @Test
    fun `signs in through the browser, then refreshes, then asks again when refused`() =
        runBlocking {
            val server = MockWebServer()
            server.enqueue(
                MockResponse()
                    .setBody("""{"access_token":"a1","refresh_token":"r1","expires_in":1}"""),
            )
            server.enqueue(MockResponse().setBody("""{"access_token":"a2","expires_in":1800}"""))
            server.start()
            val http = OkHttpClient()
            val service =
                OAuthService(
                    server.url("/authorize").toString(),
                    server.url("/token").toString(),
                    "me",
                    "secret",
                    "read",
                )
            val token =
                OAuthLogin(http, service, 48199).run { url ->
                    val state = Regex("state=([^&]+)").find(url)!!.groupValues[1]
                    launch(Dispatchers.IO) {
                        fun visit(path: String) =
                            http
                                .newCall(
                                    Request.Builder().url("http://127.0.0.1:48199$path").build(),
                                )
                                .execute()
                                .use { it.code }
                        assertEquals(404, visit("/favicon.ico"))
                        assertEquals(404, visit("/callback?code=forged&state=wrong"))
                        assertEquals(200, visit("/callback?code=good&state=$state"))
                    }
                }
            val exchange = server.takeRequest().body.readUtf8()
            assertTrue("code=good" in exchange && "code_verifier=" in exchange)
            assertEquals("r1", token.refresh)

            val store = MemoryStore().apply { put("k", token) }
            val session = Session(http, service, "k", store)
            assertEquals("a2", session.access())
            assertEquals("r1", store.get("k")!!.refresh)
            assertEquals("a2", session.access())
            store.put("k", token)
            server.enqueue(MockResponse().setResponseCode(400).setBody("{}"))
            assertFailsWith<AuthException> { session.access() }
            assertNull(store.get("k"))
            server.shutdown()
        }
}

class DeviceLoginTest {
    private fun login(vararg answers: Pair<Int, String>): Pair<Result<Token>, List<DeviceCode>> =
        runBlocking {
            val server = MockWebServer()
            answers.forEach { (code, body) ->
                server.enqueue(MockResponse().setResponseCode(code).setBody(body))
            }
            server.start()
            val shown = ArrayList<DeviceCode>()
            val service =
                OAuthService(
                    "https://x",
                    server.url("/token").toString(),
                    "me",
                    "secret",
                    "read",
                    deviceUrl = server.url("/device").toString(),
                )
            val result = runCatching { DeviceLogin(OkHttpClient(), service).run { shown += it } }
            server.shutdown()
            result to shown
        }

    private val start =
        200 to
            """{"device_code":"d","user_code":"ABCD-EFGH","verification_url":"https://www.google.com/device","interval":0,"expires_in":60}"""

    @Test
    fun `waits for the user, then gives the token`() {
        val (token, shown) =
            login(
                start,
                428 to """{"error":"authorization_pending"}""",
                200 to """{"access_token":"a","refresh_token":"r","expires_in":3600}""",
            )
        assertEquals("r", token.getOrThrow().refresh)
        assertEquals(listOf(DeviceCode("ABCD-EFGH", "https://www.google.com/device")), shown)
    }

    @Test
    fun `tells a browser client, a refused scope and a refusal apart`() {
        assertTrue(
            login(401 to """{"error":"invalid_client"}""").first.exceptionOrNull()
                is NotADeviceClient,
        )
        assertTrue(
            "Desktop" in
                login(400 to """{"error":"invalid_scope"}""").first.exceptionOrNull()!!.message!!,
        )
        assertTrue(
            login(start, 403 to """{"error":"access_denied"}""").first.exceptionOrNull()
                is AuthException,
        )
    }
}

class HomeAssistantLoginTest {
    private val form =
        """{"type":"form","flow_id":"f","step_id":"init","data_schema":[{"type":"string","name":"username"},{"type":"string","name":"password"}],"errors":{}}"""
    private val providers = """{"providers":[{"name":"Local","id":null,"type":"homeassistant"}]}"""

    @Test
    fun `signs in after a wrong password and a two-factor code`() = runBlocking {
        val server = MockWebServer()
        listOf(
                providers,
                form,
                form.replace("{}", """{"base":"invalid_auth"}"""),
                """{"type":"form","flow_id":"f","step_id":"mfa","data_schema":[{"type":"string","name":"code"}],"errors":{}}""",
                """{"type":"create_entry","flow_id":"f","result":"abc"}""",
                """{"access_token":"a","refresh_token":"r","expires_in":1800}""",
            )
            .forEach { server.enqueue(MockResponse().setBody(it)) }
        server.start()
        val steps = ArrayList<LoginStep>()
        val token =
            HomeAssistantLogin(OkHttpClient(), server.url("/").toString()).run { step ->
                steps += step
                step.fields.associateWith { "my $it" }
            }
        assertEquals("r", token.refresh)
        assertEquals(
            listOf(
                LoginStep(listOf("username", "password")),
                LoginStep(listOf("username", "password"), "Wrong username or password"),
                LoginStep(listOf("code")),
            ),
            steps,
        )
        val sent = List(6) { server.takeRequest() }
        assertEquals("/auth/login_flow/f", sent[2].path)
        assertEquals(
            "my password",
            json.parseToJsonElement(sent[2].body.readUtf8()).jsonObject.str("password"),
        )
        assertTrue("code=abc" in sent[5].body.readUtf8())
        server.shutdown()
    }

    @Test
    fun `leaves other kinds of login to the web page`() {
        val server = MockWebServer()
        server.enqueue(
            MockResponse()
                .setBody(
                    """{"providers":[{"name":"Trusted","id":null,"type":"trusted_networks"}]}""",
                ),
        )
        server.start()
        assertFailsWith<NoNativeLogin> {
            runBlocking {
                HomeAssistantLogin(OkHttpClient(), server.url("/").toString()).run { emptyMap() }
            }
        }
        server.shutdown()
    }
}

class HomeAssistantTest {
    @Test
    fun `follows states, calls services and reconnects`() = runBlocking {
        val received = CopyOnWriteArrayList<String>()
        val sockets = CopyOnWriteArrayList<WebSocket>()
        val people = CopyOnWriteArrayList(listOf("person.a"))
        val server = MockWebServer()
        server.dispatcher =
            object : Dispatcher() {
                override fun dispatch(request: RecordedRequest) =
                    MockResponse()
                        .withWebSocketUpgrade(
                            object : WebSocketListener() {
                                override fun onOpen(webSocket: WebSocket, response: Response) {
                                    sockets += webSocket
                                    webSocket.send("""{"type":"auth_required"}""")
                                }

                                override fun onMessage(webSocket: WebSocket, text: String) {
                                    received += text
                                    val o = json.parseToJsonElement(text).jsonObject
                                    val id = o.num("id")?.toInt()
                                    when (o.str("type")) {
                                        "auth" -> webSocket.send("""{"type":"auth_ok"}""")
                                        "get_states" -> {
                                            val all =
                                                (people + "light.b").joinToString {
                                                    """{"entity_id":"$it"}"""
                                                }
                                            webSocket.send(
                                                """{"id":$id,"type":"result","success":true,"result":[$all,{"entity_id":"vacuum.a","state":"docked","attributes":{"friendly_name":"Robot"}},{"entity_id":"vacuum.b","state":"idle"},{"entity_id":"switch.twice","state":"on"}]}""",
                                            )
                                        }
                                        "config/entity_registry/get_entries" ->
                                            webSocket.send(
                                                """{"id":$id,"type":"result","success":true,"result":{"vacuum.a":{"options":{"vacuum":{"area_mapping":{"hall":["3","4"],"gone":["5"]}},"conversation":{"should_expose":true}}},"vacuum.b":{"options":{"conversation":{"should_expose":false}}}}}""",
                                            )
                                        "config/area_registry/list" ->
                                            webSocket.send(
                                                """{"id":$id,"type":"result","success":true,"result":[{"area_id":"hall","name":"Corridor"}]}""",
                                            )
                                        "subscribe_entities" if "person." in text -> {
                                            val states =
                                                o.strings("entity_ids").joinToString {
                                                    """"$it":{"s":"home","a":{},"lc":1.5}"""
                                                }
                                            webSocket.send(
                                                """{"id":$id,"type":"result","success":true,"result":null}""",
                                            )
                                            webSocket.send(
                                                """{"id":$id,"type":"event","event":{"a":{$states}}}""",
                                            )
                                        }
                                        "subscribe_entities" -> {
                                            webSocket.send(
                                                """{"id":$id,"type":"result","success":true,"result":null}""",
                                            )
                                            webSocket.send(
                                                """{"id":$id,"type":"event","event":{"a":{"light.a":{"s":"on","a":{"brightness":10,"effect":"x"},"lc":1.5}}}}""",
                                            )
                                            webSocket.send(
                                                """[{"id":$id,"type":"event","event":{"c":{"light.a":{"+":{"a":{"brightness":200}},"-":{"a":["effect"]}}}}}]""",
                                            )
                                        }
                                        "history/history_during_period" ->
                                            webSocket.send(
                                                """{"id":$id,"type":"result","success":true,"result":{"sensor.t":[{"s":"20.5","lu":1.0},{"s":"unavailable","lu":2.0},{"s":"21","lu":3.0}]}}""",
                                            )
                                        else ->
                                            webSocket.send(
                                                """{"id":$id,"type":"result","success":true,"result":{}}""",
                                            )
                                    }
                                }
                            },
                        )
            }
        server.start()
        val store = MemoryStore().apply { put("h", Token("r", "a", Long.MAX_VALUE)) }
        val http = OkHttpClient()
        val home =
            HomeAssistant(
                http,
                server.url("/").toString(),
                Session(http, OAuthService.homeAssistant("http://x"), "h", store),
                setOf("light.a"),
                mapOf("vacuum.a" to "switch.twice"),
            )
        val job = launch(Dispatchers.Default) { home.run() }
        withContext(Dispatchers.Default) {
            withTimeout(10_000) {
                val light =
                    home.states
                        .first { it["light.a"]?.attributes?.num("brightness") == 200.0 }
                        .getValue("light.a")
                assertNull(light.attributes["effect"])
                assertEquals("on", light.state)
                home.status.first { it == Status.ONLINE }
                home.people.first { it.keys == setOf("person.a") }
                people += "person.b"
                home.findPeople()
                home.people.first { it.keys == setOf("person.a", "person.b") }
                assertEquals(setOf("light.a"), home.states.value.keys)
                val (robot, other) = home.vacuums()
                assertEquals("Robot", robot.entity.name)
                assertEquals(listOf(Room("hall", "Corridor", setOf("3", "4"))), robot.rooms)
                assertEquals("on", robot.twice?.state)
                assertTrue(robot.exposed)
                assertEquals(emptyList(), other.rooms)
                assertNull(other.twice)
                assertFalse(other.exposed)
                people -= "person.a"
                home.call(
                    "light",
                    "turn_on",
                    "light.a",
                    mapOf("brightness_pct" to JsonPrimitive(50)),
                )
                assertTrue(
                    received.any {
                        "call_service" in it && "\"brightness_pct\":50" in it && "light.a" in it
                    },
                )
                assertEquals(21.0, home.history("sensor.t", 24).last().value, 1e-9)
                sockets.first().close(1001, "restart")
                home.status.first { it != Status.ONLINE }
                home.status.first { it == Status.ONLINE }
                assertEquals(2, sockets.size)
                home.people.first { it.keys == setOf("person.b") }
            }
        }
        job.cancel()
    }
}
