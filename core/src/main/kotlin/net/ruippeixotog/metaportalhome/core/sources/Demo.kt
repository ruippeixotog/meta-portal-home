package net.ruippeixotog.metaportalhome.core.sources

import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.temporal.ChronoUnit
import kotlin.math.PI
import kotlin.math.sin
import kotlin.random.Random
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.add
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import net.ruippeixotog.metaportalhome.core.DashboardConfig
import net.ruippeixotog.metaportalhome.core.Point
import net.ruippeixotog.metaportalhome.core.SourceConfig
import net.ruippeixotog.metaportalhome.core.WidgetConfig
import net.ruippeixotog.metaportalhome.core.text

/** Sample data for every widget in a dashboard, which answers to its controls. */
class DemoHome(config: DashboardConfig, private val zone: ZoneId = ZoneId.systemDefault()) :
    HomeSource {
    private val cleanTwice =
        config.sources.values
            .filterIsInstance<SourceConfig.HomeAssistant>()
            .flatMap { it.cleanTwice.toList() }
            .toMap()

    override val status = MutableStateFlow(Status.ONLINE)
    override val states =
        MutableStateFlow(
            (config.widgets.flatMap { w -> w.entities.mapIndexed { i, id -> sample(w, id, i) } } +
                    cleanTwice.values.map { Entity(it, "off") })
                .associateBy { it.id },
        )
    override val people =
        MutableStateFlow(
            listOf("Alex", "Sam").associate { name ->
                val id = "person.${name.lowercase()}"
                id to Entity(id, "home", buildJsonObject { put("friendly_name", name) })
            },
        )

    override suspend fun findPeople() {}

    override suspend fun vacuums() =
        states.value.values
            .filter { it.domain == "vacuum" }
            .map { Vacuum(it, sampleRooms.map(SampleRoom::room), states.value[cleanTwice[it.id]]) }

    private fun sample(widget: WidgetConfig, id: String, index: Int): Entity =
        when (widget) {
            is WidgetConfig.Light ->
                Entity(
                    id,
                    if (id.hashCode() % 3 == 0) "off" else "on",
                    buildJsonObject {
                        put("brightness", 178)
                        put("color_temp_kelvin", 2900)
                        put("min_color_temp_kelvin", 2000)
                        put("max_color_temp_kelvin", 6500)
                        putJsonArray("supported_color_modes") {
                            add("color_temp")
                            add("xy")
                        }
                        put("color_mode", "color_temp")
                    },
                )
            is WidgetConfig.Switch ->
                if (index == 0) Entity(id, "on")
                else
                    Entity(
                        id,
                        "42",
                        buildJsonObject {
                            put("unit_of_measurement", "W")
                            put("device_class", "power")
                        },
                    )
            is WidgetConfig.Sensors ->
                when {
                    "humid" in id -> Entity(id, "52", unit("%", "humidity"))
                    "temp" in id -> Entity(id, "21.4", unit("°C", "temperature"))
                    "illum" in id -> Entity(id, "120", unit("lx", "illuminance"))
                    id.startsWith("binary_sensor") ->
                        Entity(
                            id,
                            "off",
                            buildJsonObject {
                                put(
                                    "device_class",
                                    if ("motion" in id || "occup" in id) "occupancy" else "door",
                                )
                            },
                        )
                    else -> Entity(id, "318", unit("W", "power"))
                }
            is WidgetConfig.Climate ->
                Entity(
                    id,
                    "heat",
                    buildJsonObject {
                        put("current_temperature", 20.5)
                        put("temperature", 21)
                        put("min_temp", 7)
                        put("max_temp", 30)
                        put("target_temp_step", 0.5)
                        put("hvac_action", "heating")
                        putJsonArray("hvac_modes") {
                            add("off")
                            add("heat")
                            add("cool")
                            add("auto")
                        }
                    },
                )
            is WidgetConfig.Media ->
                Entity(
                    id,
                    "playing",
                    buildJsonObject {
                        put("media_title", "Evening Mix")
                        put("media_artist", "Sample Artist")
                        put("volume_level", 0.4)
                        put("supported_features", 0xFFFF)
                    },
                )
            is WidgetConfig.Vacuum ->
                when (id) {
                    widget.entity ->
                        Entity(id, "docked", buildJsonObject { put("supported_features", 0xFFFF) })
                    widget.map -> Entity(id, "2026", sampleMap)
                    else -> Entity(id, "100", unit("%", "battery"))
                }
            is WidgetConfig.EnergyRates ->
                Entity(
                    id,
                    "2026",
                    buildJsonObject {
                        val day = LocalDate.now(zone).plusDays(index.toLong())
                        putJsonArray("rates") {
                            for (rate in sampleRates(day, zone)) addJsonObject {
                                put("start", rate.start.toString())
                                put("end", rate.end.toString())
                                put("value_inc_vat", rate.pence / 100)
                            }
                        }
                    },
                )
            else -> Entity(id, "unknown")
        }

    private fun unit(unit: String, kind: String) = buildJsonObject {
        put("unit_of_measurement", unit)
        put("device_class", kind)
    }

    override suspend fun call(
        domain: String,
        service: String,
        entity: String,
        data: Map<String, JsonElement>,
    ) {
        delay(120)
        states.update { all ->
            val e = all[entity] ?: return@update all
            val attributes = HashMap(e.attributes)
            data["brightness_pct"]?.let {
                attributes["brightness"] = JsonPrimitive((it.text()!!.toDouble() * 2.55).toInt())
            }
            data["color_temp_kelvin"]?.let {
                attributes["color_temp_kelvin"] = it
                attributes["color_mode"] = JsonPrimitive("color_temp")
                attributes.remove("hs_color")
            }
            data["hs_color"]?.let {
                attributes["hs_color"] = it
                attributes["color_mode"] = JsonPrimitive("hs")
            }
            for (key in listOf("temperature", "volume_level")) data[key]?.let {
                attributes[key] = it
            }
            val state =
                when (service) {
                    "turn_on" -> if (domain == "media_player") "playing" else "on"
                    "turn_off" -> "off"
                    "toggle" -> if (e.isOn) "off" else "on"
                    "media_play_pause" -> if (e.state == "playing") "paused" else "playing"
                    "set_hvac_mode" -> data["hvac_mode"].text() ?: e.state
                    "start",
                    "clean_area" -> "cleaning"
                    "pause" -> "paused"
                    "stop" -> "idle"
                    "return_to_base" -> "docked"
                    else -> e.state
                }
            all +
                (entity to
                    e.copy(
                        state = state,
                        attributes = JsonObject(attributes),
                        changed = Instant.now(),
                    ))
        }
    }

    override suspend fun history(entity: String, hours: Long): List<Point> {
        val now = Instant.now()
        val value = states.value[entity]?.number ?: return emptyList()
        val random = Random(entity.hashCode())
        val steps = 96
        return List(steps + 1) { i ->
            val drift = sin(i / 96.0 * 2 * PI) - sin(2 * PI)
            Point(
                now.minusSeconds(hours * 3600 * (steps - i) / steps),
                value *
                    (1 + 0.07 * drift + if (i == steps) 0.0 else random.nextDouble(-0.006, 0.006)),
            )
        }
    }

    override suspend fun image(path: String): ByteArray? = null
}

/** A rectangular room, by its left, top, right and bottom edges on a map of 100 by 80. */
private class SampleRoom(val name: String, val edges: List<Int>) {
    private val id = name.lowercase().replace(' ', '_')
    val room = Room(id, name, setOf(id))

    fun region() = buildJsonObject {
        val (left, top, right, bottom) = edges
        fun point(x: Int, y: Int) = buildJsonArray {
            add(x)
            add(y)
        }
        put("room_id", id)
        put("name", name)
        put("point", point((left + right) / 2, (top + bottom) / 2))
        putJsonArray("outline") {
            add(point(left, top))
            add(point(right, top))
            add(point(right, bottom))
            add(point(left, bottom))
        }
    }
}

private val sampleRooms =
    listOf(
        SampleRoom("Living room", listOf(2, 2, 58, 46)),
        SampleRoom("Kitchen", listOf(60, 2, 98, 32)),
        SampleRoom("Hallway", listOf(60, 34, 98, 46)),
        SampleRoom("Bedroom", listOf(2, 48, 64, 78)),
        SampleRoom("Bathroom", listOf(66, 48, 98, 78)),
    )

private val sampleMap = buildJsonObject {
    put("width", 100)
    put("height", 80)
    putJsonArray("regions") { sampleRooms.forEach { add(it.region()) } }
}

/** A day of electricity prices that are highest in the evening. */
private fun sampleRates(day: LocalDate, zone: ZoneId): List<Rate> {
    val start = day.atStartOfDay(zone).toInstant()
    return List(48) { i ->
        val evening = if (i in 32..37) 14.0 else 0.0
        Rate(
            start.plusSeconds(i * 1800L),
            start.plusSeconds((i + 1) * 1800L),
            21.5 + 5 * sin((i - 14) / 48.0 * 2 * PI) + evening + sin(i * 2.3),
        )
    }
}

/** Sample prices, without an account. */
class DemoEnergy(zone: ZoneId = ZoneId.systemDefault()) : EnergySource {
    override val rates =
        MutableStateFlow(
            LocalDate.now(zone).let { sampleRates(it, zone) + sampleRates(it.plusDays(1), zone) },
        )
    override val account: EnergyAccount? = null
}

class DemoWeather(zone: ZoneId = ZoneId.systemDefault()) : WeatherSource {
    override val report =
        MutableStateFlow<WeatherReport?>(
            WeatherReport(
                LocalTime.now(zone).let {
                    WeatherReport.Now(Sky.PARTLY_CLOUDY, it.hour !in 7..18, 14.0, 12.0, 71.0, 13.0)
                },
                List(25) { i ->
                    val time = Instant.now().truncatedTo(ChronoUnit.HOURS).plusSeconds(i * 3600L)
                    val hour = time.atZone(zone).hour
                    WeatherReport.Hour(
                        time,
                        listOf(Sky.PARTLY_CLOUDY, Sky.CLOUDY, Sky.RAIN, Sky.CLOUDY, Sky.CLEAR)[
                            (i / 3) % 5],
                        hour !in 7..18,
                        13 + 3 * sin((hour - 8) / 24.0 * 2 * PI),
                        listOf(10, 20, 70, 30, 0)[(i / 3) % 5],
                    )
                },
                List(7) { i ->
                    WeatherReport.Day(
                        LocalDate.now(zone).plusDays(i.toLong()),
                        listOf(
                            Sky.PARTLY_CLOUDY,
                            Sky.RAIN,
                            Sky.CLEAR,
                            Sky.CLOUDY,
                            Sky.HEAVY_RAIN,
                            Sky.CLEAR,
                            Sky.PARTLY_CLOUDY,
                        )[i],
                        listOf(15, 13, 16, 14, 12, 15, 16)[i].toDouble(),
                        listOf(9, 8, 7, 9, 8, 6, 8)[i].toDouble(),
                        listOf(20, 80, 0, 30, 95, 5, 10)[i],
                    )
                },
            ),
        )
}

class DemoCalendar(zone: ZoneId = ZoneId.systemDefault()) : CalendarSource {
    override val status = MutableStateFlow(Status.ONLINE)
    override val calendars =
        MutableStateFlow(
            listOf(
                CalendarInfo("Family", "Family", 0xFF5CC49A, true),
                CalendarInfo("Personal", "Personal", 0xFFF08BA6, true),
                CalendarInfo("Work", "Work", 0xFF6EA8FE, true),
            ),
        )
    override val events =
        MutableStateFlow<List<CalendarEvent>?>(
            run {
                val today = LocalDate.now(zone)
                fun midnight(day: Long) = today.plusDays(day).atStartOfDay(zone).toInstant()
                fun event(
                    day: Long,
                    from: String,
                    to: String,
                    title: String,
                    calendar: String,
                    color: Long,
                    place: String? = null,
                    guests: List<String> = emptyList(),
                ) =
                    CalendarEvent(
                        "$day$title",
                        title,
                        today.plusDays(day).atTime(LocalTime.parse(from)).atZone(zone).toInstant(),
                        today.plusDays(day).atTime(LocalTime.parse(to)).atZone(zone).toInstant(),
                        false,
                        calendar,
                        calendar,
                        color,
                        place,
                        null,
                        guests,
                    )
                val blue = 0xFF6EA8FE
                val green = 0xFF5CC49A
                val pink = 0xFFF08BA6
                // Also in the personal calendar.
                val shared = setOf("Sample holiday", "Weekly catch-up", "Dinner with friends")
                listOf(
                        CalendarEvent(
                            "trip",
                            "Sample holiday",
                            midnight(2),
                            midnight(5),
                            true,
                            "Family",
                            "Family",
                            green,
                        ),
                        CalendarEvent(
                            "day",
                            "Sample birthday",
                            midnight(0),
                            midnight(1),
                            true,
                            "Family",
                            "Family",
                            green,
                        ),
                        event(
                            0,
                            "09:30",
                            "10:00",
                            "Team stand-up",
                            "Work",
                            blue,
                            guests = listOf("Alex", "Sam"),
                        ),
                        event(
                            0,
                            "13:00",
                            "14:00",
                            "Lunch with Alex",
                            "Personal",
                            pink,
                            "Corner Café",
                        ),
                        event(
                            0,
                            "16:00",
                            "17:00",
                            "Design review",
                            "Work",
                            blue,
                            "Room 2",
                            listOf("Alex", "Sam", "Kim"),
                        ),
                        event(0, "19:30", "21:00", "Football", "Personal", pink, "Sports hall"),
                        event(1, "10:00", "11:00", "Dentist", "Personal", pink, "High Street"),
                        event(1, "15:00", "15:30", "Weekly catch-up", "Work", blue),
                        event(3, "20:00", "22:00", "Dinner with friends", "Family", green),
                        event(4, "11:00", "12:00", "Planning", "Work", blue),
                        event(6, "09:00", "10:00", "Gym", "Personal", pink),
                    )
                    .flatMap {
                        val copy =
                            it.copy(calendar = "Personal", calendarId = "Personal", color = pink)
                        if (it.title in shared) listOf(it, copy) else listOf(it)
                    }
            },
        )
}

/** The same sample journeys to anywhere. */
class DemoDirections(override val places: Collection<String>) : DirectionsSource {
    override val ways = MutableStateFlow(emptyMap<String, Directions>())

    override suspend fun run() {
        while (true) {
            ways.value = places.associateWith { directions(it) }
            delay(60_000)
        }
    }

    override suspend fun search(text: String) = listOf(TripEnd(text, "Sample address", text))

    override suspend fun directions(to: String, from: String, time: TripTime?): Directions {
        val now = Instant.now().truncatedTo(ChronoUnit.MINUTES)
        val start = time?.at?.minusSeconds(if (time.arriving) 3_000 else 0) ?: now
        fun walk(minutes: Long, a: String, b: String) =
            minutes to Leg(Transport.WALK, null, a, b, start, start)
        fun ride(
            minutes: Long,
            by: Transport,
            line: Line,
            a: String,
            b: String,
            towards: String,
            stops: Int,
        ) = minutes to Leg(by, line, a, b, start, start, towards, stops = stops)
        fun journey(wait: Long, pence: Int, vararg parts: Pair<Long, Leg>): Journey {
            var at = start.plusSeconds(wait * 60)
            val legs = parts.map { (minutes, leg) ->
                val from = at
                at = at.plusSeconds(minutes * 60)
                leg.copy(start = from, end = at)
            }
            return Journey(legs, pence)
        }
        val central = Line("central", "Central")
        val district = Line("district", "District")
        val elizabeth = Line("elizabeth", "Elizabeth")
        val bus = Line("25", "25")
        return Directions(
            TripEnd(from, null, from),
            TripEnd(to, "Sample address", to),
            listOf(
                journey(
                    3,
                    310,
                    walk(6, from, "Stratford"),
                    ride(3, Transport.TUBE, central, "Stratford", "Mile End", "West Ruislip", 1),
                    ride(11, Transport.TUBE, district, "Mile End", "Tower Hill", "Richmond", 4),
                    walk(8, "Tower Hill", to),
                ),
                journey(
                    5,
                    360,
                    walk(8, from, "Stratford"),
                    ride(
                        10,
                        Transport.ELIZABETH,
                        elizabeth,
                        "Stratford",
                        "Farringdon",
                        "Paddington",
                        3,
                    ),
                    walk(14, "Farringdon", to),
                ),
                journey(
                    4,
                    185,
                    walk(2, from, "High Street"),
                    ride(38, Transport.BUS, bus, "High Street", "City", "Holborn Circus", 27),
                    walk(3, "City", to),
                ),
            ),
        )
    }
}

class DemoStocks : StockSource {
    override suspend fun quote(symbol: String, range: StockRange): Quote {
        val random = Random(symbol.hashCode() * 31 + range.ordinal)
        val seconds =
            longArrayOf(28_800, 5 * 86_400L, 30 * 86_400L, 365 * 86_400L, 5 * 365 * 86_400L)[
                range.ordinal]
        val base = 40 + Random(symbol.hashCode()).nextDouble() * 200
        val walk =
            DoubleArray(81).also { a ->
                for (i in 1..80) a[i] = a[i - 1] + random.nextDouble(-1.0, 1.08)
            }
        val size = 0.0012 * (1 + range.ordinal * 2.5)
        val points = walk.mapIndexed { i, v ->
            Point(
                Instant.now().minusSeconds(seconds * (80 - i) / 80),
                base * (1 + (v - walk.last()) * size),
            )
        }
        return Quote(
            symbol,
            symbol,
            "EUR",
            "Sample data",
            base,
            points.first().value,
            points,
            base * .985,
            base * 1.012,
            base * .74,
            base * 1.09,
        )
    }
}

class DemoMusic : MusicSource {
    private val song = Music("song", "Clair de lune", "Claude Debussy")
    override val speakers =
        MutableStateFlow(listOf(Speaker("1", "Living room", 45), Speaker("2", "Kitchen", 30)))
    override val playlists =
        MutableStateFlow(
            listOf("Dinner", "Morning", "Focus", "Party").map { Music(it, it, "Sample data") },
        )
    override val recent =
        MutableStateFlow(
            listOf("Suite bergamasque", "Dinner", "Nocturnes", "Images", "Preludes", "Morning")
                .map { Music(it, it, "Sample data") },
        )
    override val topArtists =
        MutableStateFlow(
            listOf("Claude Debussy", "Erik Satie", "Maurice Ravel", "Lili Boulanger", "Fauré").map {
                Music(it, it, "")
            },
        )
    override val podcasts =
        MutableStateFlow(
            listOf("The sea at night", "Bread, slowly", "Small railways", "Old maps").map {
                Music(it, it, "Sample podcast")
            },
        )
    override val playback =
        MutableStateFlow<Playback?>(
            Playback(song, true, Position(70_000, 305_000), speakers.value[0], shuffled = false),
        )
    override val speaker: Speaker
        get() = playback.value?.speaker ?: speakers.value[0]

    override suspend fun refreshSpeakers() {}

    override suspend fun search(words: String, kind: MusicKind) =
        listOf(Music(words, words, "Sample data"))

    override suspend fun play(music: Music, on: Speaker?, shuffle: Boolean?) {
        val shuffled = (shuffle ?: true).takeUnless { music in podcasts.value }
        playback.value = Playback(music, true, Position(0, 200_000), on ?: speaker, shuffled)
    }

    private fun show(change: (Playback) -> Playback) = playback.update { old ->
        old?.let {
            change(it.copy(position = it.position.renewed(it.playing)))
        }
    }

    override suspend fun resume(on: Speaker?) = show {
        it.copy(playing = true, speaker = on ?: it.speaker)
    }

    override suspend fun pause() = show { it.copy(playing = false) }

    override suspend fun next() = play(playlists.value.random(), shuffle = playback.value?.shuffled)

    override suspend fun previous() = play(song, shuffle = playback.value?.shuffled)

    override suspend fun setShuffled(on: Boolean) = show { it.copy(shuffled = on) }

    override suspend fun setVolume(percent: Int) = show {
        it.copy(speaker = it.speaker?.copy(volume = percent))
    }

    override suspend fun moveTo(speaker: Speaker) = show { it.copy(speaker = speaker) }

    override suspend fun image(url: String): ByteArray? = null
}

/** The same sample videos for any search. */
class DemoVideos : VideoFinder {
    override suspend fun search(words: String) =
        listOf(
                "Big Buck Bunny" to "Blender",
                "Sintel" to "Blender",
                "Carbonara, step by step" to "Sample kitchen",
                "Ten minutes of stretching" to "Sample studio",
                "How bridges are built, and why some of them move in the wind" to "Sample school",
            )
            .map { (title, by) -> Video(title, title, by) } +
            Video("live", "The harbour, right now", "Sample cameras", live = true)

    override suspend fun image(url: String): ByteArray? = null
}

/** A screen that only pretends to play. */
class DemoScreen(name: String) : VideoScreen {
    override val id = name
    override val state = MutableStateFlow(ScreenState(name, true, volume = 30))

    override suspend fun play(video: Video) = show {
        Showing(video.title, video.by, true, Position(0, 634_000).takeIf { !video.live })
    }

    private fun show(change: (Showing?) -> Showing?) = state.update {
        it.copy(now = change(it.now))
    }

    private fun setPlaying(playing: Boolean) = show {
        it?.copy(playing = playing, position = it.position?.renewed(it.playing))
    }

    override suspend fun resume() = setPlaying(true)

    override suspend fun pause() = setPlaying(false)

    override suspend fun stop() = show { null }

    override suspend fun seek(time: Long) = show {
        it?.copy(position = it.position?.movedTo(time))
    }

    override suspend fun setVolume(percent: Int) = state.update { it.copy(volume = percent) }

    override suspend fun image(art: String): ByteArray? = null
}
