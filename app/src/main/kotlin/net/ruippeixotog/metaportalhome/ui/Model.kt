package net.ruippeixotog.metaportalhome.ui

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.DirectionsWalk
import androidx.compose.material.icons.rounded.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Currency
import java.util.Locale
import kotlin.math.abs
import kotlin.math.ln
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonPrimitive
import net.ruippeixotog.metaportalhome.CalendarPicks
import net.ruippeixotog.metaportalhome.Engine
import net.ruippeixotog.metaportalhome.HomeApp
import net.ruippeixotog.metaportalhome.LoginPage
import net.ruippeixotog.metaportalhome.LoginScan
import net.ruippeixotog.metaportalhome.Settings
import net.ruippeixotog.metaportalhome.Sight
import net.ruippeixotog.metaportalhome.core.DeviceCode
import net.ruippeixotog.metaportalhome.core.Place
import net.ruippeixotog.metaportalhome.core.Point
import net.ruippeixotog.metaportalhome.core.StockRef
import net.ruippeixotog.metaportalhome.core.WidgetConfig
import net.ruippeixotog.metaportalhome.core.arr
import net.ruippeixotog.metaportalhome.core.num
import net.ruippeixotog.metaportalhome.core.sources.CalendarChoice
import net.ruippeixotog.metaportalhome.core.sources.CalendarEvent
import net.ruippeixotog.metaportalhome.core.sources.CalendarSource
import net.ruippeixotog.metaportalhome.core.sources.Entity
import net.ruippeixotog.metaportalhome.core.sources.HomeSource
import net.ruippeixotog.metaportalhome.core.sources.Status
import net.ruippeixotog.metaportalhome.core.sources.TripTime
import net.ruippeixotog.metaportalhome.core.sources.WeatherReport
import net.ruippeixotog.metaportalhome.core.sources.WeatherSource
import net.ruippeixotog.metaportalhome.core.str
import net.ruippeixotog.metaportalhome.core.strings
import net.ruippeixotog.metaportalhome.core.text
import net.ruippeixotog.metaportalhome.ui.settings.SettingsSection

/** What is open over the dashboard. */
sealed interface Detail {
    /** What closing this goes back to. */
    val parent: Detail?
        get() = null

    data class Light(val source: String, val entity: String, val name: String) : Detail

    data class Reading(val source: String, val entity: String, val name: String) : Detail

    data class Switch(val source: String, val widget: WidgetConfig.Switch) : Detail

    data class Climate(val source: String, val entity: String, val name: String) : Detail

    data class Media(val source: String, val entity: String, val name: String) : Detail

    data class Vacuum(val widget: WidgetConfig.Vacuum) : Detail

    data class Music(val source: String) : Detail

    data class Videos(val source: String) : Detail

    /** A search for something to watch, with what was found for [text] once it is typed. */
    data class VideoSearch(
        val source: String,
        val text: String = "",
        override val parent: Detail? = null,
    ) : Detail

    data class Weather(val source: String, val name: String) : Detail

    data class Rates(val widget: WidgetConfig.EnergyRates) : Detail

    data class Event(val event: CalendarEvent) : Detail

    /**
     * The way from home to a place called [name], which its source finds as [to], and back. They
     * are for now, unless it says when to [arrive] or [leave]. [parent] is where it was asked for.
     */
    data class Directions(
        val source: String,
        val to: String,
        val name: String,
        val arrive: TripTime? = null,
        val leave: TripTime? = null,
        override val parent: Detail? = null,
    ) : Detail

    /** A search for a place to go, with what was found for [text] once it is typed. */
    data class PlaceSearch(val source: String, val text: String = "") : Detail

    data class Stock(val source: String, val ref: StockRef) : Detail

    data class Calendars(val key: String, val widget: WidgetConfig.Calendar) : Detail

    /** A sign-in under way, which stops when this is closed. */
    sealed interface SignIn : Detail

    data class SignInCode(val code: DeviceCode) : SignIn

    data class SignInScan(val scan: LoginScan) : SignIn

    data class SignInForm(val name: String) : SignIn

    data class SignInPage(val page: LoginPage) : SignIn

    data object GeminiKey : Detail

    data object Voices : Detail {
        override val parent
            get() = Settings(SettingsSection.ASSISTANT)
    }

    data class Settings(val section: SettingsSection = SettingsSection.APPEARANCE) : Detail
}

val LocalEngine = staticCompositionLocalOf<Engine> { error("No engine") }
val LocalHome = staticCompositionLocalOf<HomeApp> { error("No home app") }
val LocalSight = staticCompositionLocalOf<Sight> { error("No sight") }
val LocalPlace = staticCompositionLocalOf<Place?> { null }
val LocalOpen = staticCompositionLocalOf<(Detail?) -> Unit> { {} }
val LocalSignIn = staticCompositionLocalOf<(String) -> Unit> { {} }
val LocalSettings = staticCompositionLocalOf<Settings> { error("No settings") }

/** The events a calendar widget shows, or null until they are first read. */
@Composable
fun calendarEvents(widget: WidgetConfig.Calendar): List<CalendarEvent>? =
    calendarEvents(widget.source) { listOf(calendarChoice(widget, it)) }

/** The events of a calendar source that some widget shows, or null until they are first read. */
@Composable
fun shownEvents(source: String): List<CalendarEvent>? =
    calendarEvents(source) { calendarChoices(source, it) }

@Composable
private fun calendarEvents(
    source: String,
    choose: Engine.(CalendarPicks) -> List<CalendarChoice>,
): List<CalendarEvent>? {
    val engine = LocalEngine.current
    val calendar = engine.source<CalendarSource>(source)
    val events by calendar.events.collectAsState()
    val calendars by calendar.calendars.collectAsState()
    val picks by LocalSettings.current.calendars.collectAsState()
    val choices = engine.choose(picks)
    return remember(events, calendars, choices) {
        events?.let { all -> choices.flatMap { it.filter(all, calendars) } }
    }
}

@Composable
fun weather(source: String): WeatherReport? =
    LocalEngine.current.source<WeatherSource>(source).report.collectAsState().value

@Composable fun home(source: String): HomeSource = LocalEngine.current.source(source)

@Composable
fun entity(source: String, id: String?): Entity? {
    val states by home(source).states.collectAsState()
    return states[id]
}

@Composable
internal fun rememberHistory(source: String, entity: String, hours: Long): List<Point>? {
    val home = home(source)
    val status by home.status.collectAsState()
    return produceState<List<Point>?>(null, home, entity, hours, status) {
            if (status == Status.ONLINE)
                while (true) {
                    value =
                        runCatching { home.history(entity, hours) }
                            .getOrElse {
                                if (it is CancellationException) throw it
                                value
                            }
                    delay(300_000)
                }
        }
        .value
}

fun Engine.call(source: String, entity: String, service: String, vararg data: Pair<String, Any>) =
    act {
        source<HomeSource>(source)
            .call(
                entity.substringBefore('.'),
                service,
                entity,
                data.associate { (k, v) ->
                    k to
                        when (v) {
                            is Number -> JsonPrimitive(v)
                            is List<*> ->
                                JsonArray(
                                    v.map { JsonPrimitive(it as Number) },
                                )
                            else -> JsonPrimitive(v.toString())
                        }
                },
            )
    }

/**
 * Sets a light's brightness from 0 to 1, where 0 is off. Can be called for every movement of a
 * drag.
 */
fun Engine.dim(source: String, entity: String, level: Float) =
    actLive("$source/$entity") {
        val percent = (level * 100).roundToInt()
        val home = source<HomeSource>(source)
        if (percent < 2) home.call("light", "turn_off", entity)
        else
            home.call("light", "turn_on", entity, mapOf("brightness_pct" to JsonPrimitive(percent)))
    }

/** Turns a device on or off, after any change of brightness still on its way. */
fun Engine.power(source: String, entity: String, on: Boolean) =
    actLive("$source/$entity") {
        source<HomeSource>(source)
            .call(entity.substringBefore('.'), if (on) "turn_on" else "turn_off", entity)
    }

/**
 * A light's brightness from 0 to 1, where 0 is off.
 *
 * Home Assistant counts brightness up to 255, but many bulbs, such as Zigbee ones, only go up to
 * 254. Some of them report 254 when set to 100%, so whatever rounds to 100% is full.
 */
val Entity.brightness: Float
    get() {
        if (state != "on") return 0f
        val level = ((attributes.num("brightness") ?: 255.0) / 255).toFloat()
        return if (level >= 0.995f) 1f else level
    }

/** What a light can do, which is nothing while it can't be reached. */
private val Entity.modes
    get() = if (reachable) attributes.strings("supported_color_modes") else emptyList()
val Entity.dimmable
    get() = modes.any { it != "onoff" }
val Entity.warmth
    get() = "color_temp" in modes
val Entity.colourful
    get() = modes.any { it in setOf("hs", "xy", "rgb", "rgbw", "rgbww") }

fun kelvin(k: Double): Color {
    val t = k / 100
    val r = if (t <= 66) 255.0 else 329.7 * (t - 60).pow(-0.1332)
    val g = if (t <= 66) 99.47 * ln(t) - 161.12 else 288.12 * (t - 60).pow(-0.0755)
    val b = if (t >= 66) 255.0 else if (t <= 19) 0.0 else 138.52 * ln(t - 10) - 305.04
    fun part(v: Double) = (v / 255).coerceIn(0.0, 1.0).toFloat()
    return Color(part(r), part(g), part(b))
}

/** The colour the bulb gives, or [other] when it only dims. */
fun Entity.glow(other: Color): Color {
    val hs = attributes.arr("hs_color").mapNotNull { it.text()?.toFloatOrNull() }
    val k = attributes.num("color_temp_kelvin")
    return when {
        attributes.str("color_mode") == "color_temp" && k != null -> kelvin(k)
        hs.size == 2 && colourful ->
            Color.hsv(hs[0].coerceIn(0f, 360f), (hs[1] / 100).coerceIn(0f, 1f), 1f)
        else -> other
    }
}

/** How a device is, in words. [known] describes it when Home Assistant knows its state. */
fun Entity?.status(known: (Entity) -> String = { if (it.isOn) "On" else "Off" }): String =
    when {
        this == null -> "—"
        !reachable -> "Unavailable"
        !available -> "Unknown"
        else -> known(this)
    }

/** A sensor's state as a value and its unit. */
fun Entity.reading(): Pair<String, String> {
    if (!available) return "—" to ""
    if (domain == "binary_sensor") {
        val on = state == "on"
        return when (attributes.str("device_class")) {
            "door",
            "window",
            "opening",
            "garage_door" -> if (on) "Open" else "Closed"
            "motion",
            "occupancy",
            "presence" -> if (on) "Motion" else "Clear"
            "moisture" -> if (on) "Wet" else "Dry"
            "connectivity" -> if (on) "Online" else "Offline"
            "lock" -> if (on) "Unlocked" else "Locked"
            "smoke",
            "gas",
            "problem",
            "safety" -> if (on) "Alert" else "OK"
            else -> if (on) "On" else "Off"
        } to ""
    }
    val n = number ?: return state.replaceFirstChar { it.uppercase() } to ""
    return amount(n) to attributes.str("unit_of_measurement").orEmpty()
}

fun amount(n: Double): String =
    when {
        abs(n) >= 1000 -> "%,.0f".format(Locale.UK, n)
        abs(n) >= 100 || n == Math.rint(n) -> "%.0f".format(Locale.UK, n)
        else -> "%.1f".format(Locale.UK, n)
    }

fun degrees(n: Double) = "${Math.round(n)}°"

fun money(n: Double, currency: String): String {
    val symbol = runCatching {
        Currency.getInstance(currency).getSymbol(Locale.UK)
    }
        .getOrDefault(currency)
        .removePrefix("US")
    return symbol + "%,.2f".format(Locale.UK, n)
}

fun percent(n: Double) = (if (n >= 0) "+" else "−") + "%.2f%%".format(Locale.UK, abs(n))

private val clock = DateTimeFormatter.ofPattern("HH:mm")

fun Instant.clock(): String = clock.format(atZone(ZoneId.systemDefault()))

fun LocalDate.weekday(): String = DateTimeFormatter.ofPattern("EEE", Locale.UK).format(this)

fun Instant.show(pattern: String): String =
    DateTimeFormatter.ofPattern(pattern, Locale.UK).format(atZone(ZoneId.systemDefault()))

fun since(from: Instant): String {
    val m = Duration.between(from, Instant.now()).toMinutes()
    return when {
        m < 1 -> "just now"
        m < 60 -> "$m min ago"
        m < 48 * 60 -> "${m / 60} h ago"
        else -> "${m / 1440} days ago"
    }
}

fun icon(name: String?, otherwise: ImageVector): ImageVector =
    when (name) {
        "desk" -> Icons.Rounded.Desk
        "computer" -> Icons.Rounded.Computer
        "heater" -> Icons.Rounded.LocalFireDepartment
        "water" -> Icons.Rounded.WaterDrop
        "movie" -> Icons.Rounded.Movie
        "night" -> Icons.Rounded.Bedtime
        "morning" -> Icons.Rounded.WbSunny
        "fan" -> Icons.Rounded.Air
        "coffee" -> Icons.Rounded.Coffee
        "tree" -> Icons.Rounded.Park
        "tv" -> Icons.Rounded.Tv
        "plug" -> Icons.Rounded.Power
        "vacuum" -> Icons.Rounded.CleaningServices
        "home" -> Icons.Rounded.Home
        "away" -> Icons.AutoMirrored.Rounded.DirectionsWalk
        else -> otherwise
    }
