package net.ruippeixotog.metaportalhome.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter
import java.time.Instant
import kotlin.math.abs
import kotlin.math.roundToInt
import net.ruippeixotog.metaportalhome.Ears
import net.ruippeixotog.metaportalhome.Layout
import net.ruippeixotog.metaportalhome.Settings
import net.ruippeixotog.metaportalhome.core.*

@Composable
fun DetailBody(
    detail: Detail,
    settings: Settings,
    layout: Layout,
    background: Background,
    sun: Sun,
) =
    when (detail) {
        is Detail.Light -> LightDetail(detail)
        is Detail.Reading -> ReadingDetail(detail)
        is Detail.Switch -> SwitchDetail(detail)
        is Detail.Climate -> ClimateDetail(detail)
        is Detail.Media -> MediaDetail(detail)
        is Detail.Weather -> WeatherDetail(detail)
        is Detail.Rates -> RatesDetail(detail)
        is Detail.Event -> EventDetail(detail.event)
        is Detail.Stock -> StockDetail(detail)
        is Detail.SignInCode -> SignInCodeDetail(detail.code)
        is Detail.Calendars -> CalendarsDetail(detail, settings)
        is Detail.SignInForm -> SignInFormDetail(detail.name)
        is Detail.SignInPage -> SignInPageDetail(detail.page)
        Detail.GeminiKey -> GeminiKeyDetail()
        Detail.Settings -> SettingsDetail(settings, layout, background, sun)
    }

@Composable
internal fun Heading(name: String, note: String? = null, end: @Composable () -> Unit = {}) =
    Row(
        Modifier.fillMaxWidth().padding(end = 64.dp, bottom = 22.dp),
        Arrangement.SpaceBetween,
        Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Words(name, type(30.sp, 600), lines = 2)
            if (note != null) Words(note, Type.body, soft, lines = 2)
        }
        end()
    }

@Composable
private fun LightDetail(d: Detail.Light) {
    val engine = LocalEngine.current
    val p = LocalPalette.current
    val e = entity(d.source, d.entity) ?: return
    val held = rememberHeld(e.brightness)
    val level = held.value ?: e.brightness
    fun set(vararg data: Pair<String, Any>) = engine.call(d.source, d.entity, "turn_on", *data)
    Column(Modifier.width(600.dp)) {
        Heading(
            d.name,
            if (level == 0f) "Off" else if (e.dimmable) "${(level * 100).roundToInt()}%" else "On",
        ) {
            Toggle(e.isOn, "Switch ${d.name}") { engine.light(d.source, d.entity, it) }
        }
        if (e.dimmable) {
            val glow = e.glow(p.amber)
            Words("Brightness", Type.label, soft, Modifier.padding(bottom = 8.dp))
            Slider(
                e.brightness,
                "Brightness",
                Brush.horizontalGradient(listOf(glow.copy(alpha = 0.55f), glow)),
                onDrag = {
                    held.drag(it)
                    engine.dim(d.source, d.entity, it)
                },
            ) {
                held.drag(it)
                held.release()
                engine.dim(d.source, d.entity, it)
            }
        }
        if (e.warmth) {
            val low = e.attributes.num("min_color_temp_kelvin") ?: 2000.0
            val high = e.attributes.num("max_color_temp_kelvin") ?: 6500.0
            val now = e.attributes.num("color_temp_kelvin") ?: ((low + high) / 2)
            Words("Warmth", Type.label, soft, Modifier.padding(top = 22.dp, bottom = 8.dp))
            Slider(
                ((high - now) / (high - low)).toFloat().coerceIn(0f, 1f),
                "Warmth",
                Brush.horizontalGradient(
                    listOf(kelvin(high), kelvin((low + high) / 2), kelvin(low)),
                ),
                filled = false,
            ) {
                set("color_temp_kelvin" to (high - it * (high - low)).roundToInt())
            }
        }
        if (e.colourful) {
            Words("Colour", Type.label, soft, Modifier.padding(top = 22.dp, bottom = 10.dp))
            Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) {
                for (hue in listOf(0, 24, 45, 100, 165, 205, 235, 275, 320)) Box(
                    Modifier.press(depth = 0.88f) { set("hs_color" to listOf(hue, 85)) }
                        .size(54.dp)
                        .clip(CircleShape)
                        .background(Color.hsv(hue.toFloat(), 0.7f, 0.98f)),
                )
            }
        }
    }
}

@Composable
private fun RangePills(options: List<Pair<String, Long>>, chosen: Long, onChoose: (Long) -> Unit) =
    Row(Modifier.padding(top = 18.dp), Arrangement.spacedBy(10.dp)) {
        options.forEach { (label, value) -> Pill(label, value == chosen) { onChoose(value) } }
    }

@Composable
private fun ReadingDetail(d: Detail.Reading) {
    val e = entity(d.source, d.entity)
    var hours by remember { mutableLongStateOf(24L) }
    var scrub by remember { mutableStateOf<Point?>(null) }
    Column(Modifier.width(820.dp)) {
        val (value, unit) = e?.reading() ?: ("—" to "")
        Heading(
            d.name,
            scrub?.time?.show("EEE d MMM, HH:mm") ?: e?.let { "Changed ${since(it.changed)}" },
        )
        Row {
            Words(
                scrub?.let { amount(it.value) } ?: value,
                Type.display,
                modifier = Modifier.alignByBaseline(),
            )
            Words(" $unit", type(28.sp), soft, Modifier.alignByBaseline())
        }
        if (e?.number != null) {
            val points = rememberHistory(d.source, d.entity, hours)
            Box(Modifier.fillMaxWidth().height(278.dp).padding(top = 20.dp)) {
                points?.let {
                    TimeChart(it, readingColor(e), 230.dp, band = true) { q -> scrub = q }
                }
            }
            Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.Bottom) {
                RangePills(listOf("24 h" to 24L, "3 days" to 72L, "Week" to 168L), hours) {
                    hours = it
                }
                val known = points.orEmpty().filter { !it.isBreak }
                if (known.isNotEmpty())
                    Words(
                        "Low ${amount(known.minOf { it.low })}   High ${amount(known.maxOf { it.high })}",
                        Type.body,
                        soft,
                        Modifier.padding(bottom = 12.dp),
                    )
            }
        }
    }
}

@Composable
private fun SwitchDetail(d: Detail.Switch) {
    val engine = LocalEngine.current
    val w = d.widget
    val e = entity(d.source, w.entity)
    val name = w.name ?: e?.name.orEmpty()
    val power = w.power?.let { entity(d.source, it) }
    var scrub by remember { mutableStateOf<Point?>(null) }
    Column(Modifier.width(if (power != null) 760.dp else 520.dp)) {
        Heading(name, e?.let { "${if (it.isOn) "On" else "Off"} · changed ${since(it.changed)}" }) {
            Toggle(e?.isOn == true, "Switch $name") {
                engine.call(d.source, w.entity, if (it) "turn_on" else "turn_off")
            }
        }
        if (power != null) {
            val (value, unit) = power.reading()
            Row {
                Words(
                    scrub?.let { amount(it.value) } ?: value,
                    Type.display,
                    modifier = Modifier.alignByBaseline(),
                )
                Words(" $unit", type(28.sp), soft, Modifier.alignByBaseline())
            }
            Words(
                scrub?.let {
                    "${it.time.clock()}, between ${amount(it.low)} and ${amount(it.high)} $unit"
                } ?: "Last 24 hours, 5-minute averages",
                Type.body,
                soft,
            )
            Box(Modifier.fillMaxWidth().height(244.dp).padding(top = 16.dp)) {
                rememberHistory(d.source, power.id, 24)?.let {
                    TimeChart(it, LocalPalette.current.good, 200.dp, band = true) { q -> scrub = q }
                }
            }
        }
    }
}

@Composable
private fun ClimateDetail(d: Detail.Climate) {
    val engine = LocalEngine.current
    val p = LocalPalette.current
    val e = entity(d.source, d.entity) ?: return
    val (target, change) = rememberTarget(d.source, e)
    Column(Modifier.width(620.dp)) {
        Heading(d.name, e.attributes.num("current_temperature")?.let { "Now ${amount(it)}°" })
        Row(
            Modifier.fillMaxWidth().padding(vertical = 12.dp),
            Arrangement.SpaceBetween,
            Alignment.CenterVertically,
        ) {
            Badge(Icons.Rounded.Remove, "Cooler", false, p.amber, 84.dp) { change(-1) }
            Words(
                target?.let { amount(it) + "°" } ?: "—",
                type(96.sp, 400, 1f),
                climateColor(e).takeIf { e.state != "off" } ?: ink,
            )
            Badge(Icons.Rounded.Add, "Warmer", false, p.amber, 84.dp) { change(1) }
        }
        Choices("Mode", e.attributes.strings("hvac_modes"), e.state) {
            engine.call(d.source, d.entity, "set_hvac_mode", "hvac_mode" to it)
        }
        Choices("Fan", e.attributes.strings("fan_modes"), e.attributes.str("fan_mode")) {
            engine.call(d.source, d.entity, "set_fan_mode", "fan_mode" to it)
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Choices(
    label: String,
    options: List<String>,
    chosen: String?,
    onChoose: (String) -> Unit,
) {
    if (options.isEmpty()) return
    Words(label, Type.label, soft, Modifier.padding(top = 20.dp, bottom = 8.dp))
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        options.forEach { Pill(hvacName(it), it == chosen) { onChoose(it) } }
    }
}

@Composable
private fun MediaDetail(d: Detail.Media) {
    val engine = LocalEngine.current
    val p = LocalPalette.current
    val e = entity(d.source, d.entity) ?: return
    fun send(service: String, vararg data: Pair<String, Any>) =
        engine.call(d.source, d.entity, service, *data)
    val art = rememberPicture(d.source, e.attributes.str("entity_picture"))
    val features = e.attributes.num("supported_features")?.toLong() ?: 0
    fun can(bit: Int) = features and bit.toLong() != 0L
    Column(Modifier.width(620.dp)) {
        Heading(d.name, if (e.isOn) hvacName(e.state) else "Off") {
            if (can(128) || can(256))
                Toggle(e.isOn, "Switch ${d.name}") { send(if (it) "turn_on" else "turn_off") }
        }
        if (e.isOn) {
            Row(
                Modifier.fillMaxWidth().padding(bottom = 26.dp),
                Arrangement.spacedBy(22.dp),
                Alignment.CenterVertically,
            ) {
                if (art != null)
                    Image(
                        art,
                        null,
                        Modifier.size(150.dp).clip(RoundedCornerShape(22.dp)),
                        contentScale = ContentScale.Crop,
                    )
                Column(Modifier.weight(1f)) {
                    Words(
                        e.attributes.str("media_title")
                            ?: e.attributes.str("app_name")
                            ?: "Nothing playing",
                        type(26.sp, 600),
                        lines = 2,
                    )
                    e.attributes.str("media_artist")?.let { Words(it, Type.body, soft) }
                }
            }
            Row(
                Modifier.fillMaxWidth(),
                Arrangement.spacedBy(20.dp, Alignment.CenterHorizontally),
                Alignment.CenterVertically,
            ) {
                if (can(16))
                    Badge(Icons.Rounded.SkipPrevious, "Previous", false, p.blue, 68.dp) {
                        send("media_previous_track")
                    }
                Badge(
                    if (e.state == "playing") Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                    "Play or pause",
                    true,
                    p.blue,
                    84.dp,
                ) {
                    send("media_play_pause")
                }
                if (can(32))
                    Badge(Icons.Rounded.SkipNext, "Next", false, p.blue, 68.dp) {
                        send("media_next_track")
                    }
            }
            e.attributes.num("volume_level")?.let { volume ->
                Words("Volume", Type.label, soft, Modifier.padding(top = 26.dp, bottom = 8.dp))
                Slider(volume.toFloat(), "Volume", SolidColor(p.blue)) {
                    send("volume_set", "volume_level" to it)
                }
            }
        }
    }
}

@Composable
private fun WeatherDetail(d: Detail.Weather) {
    val p = LocalPalette.current
    val report = weather(d.source) ?: return
    val now = report.now
    val hours = report.hours
    val days = report.days
    var scrub by remember { mutableStateOf<Point?>(null) }
    val at = scrub?.let { s -> hours.minByOrNull { abs(it.time.epochSecond - s.time.epochSecond) } }
    Column(Modifier.width(980.dp)) {
        Heading(
            d.name,
            listOfNotNull(
                    now.feelsLike?.let { "Feels like ${degrees(it)}" },
                    now.humidity?.let { "Humidity ${amount(it)}%" },
                    now.wind?.let { "Wind ${amount(it)} km/h" },
                )
                .joinToString("  ·  "),
        )
        Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(40.dp)) {
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    WeatherArt(at?.sky ?: now.sky, 88.dp, night = at?.night ?: now.night)
                    Words(
                        degrees(at?.temperature ?: now.temperature),
                        Type.display,
                        modifier = Modifier.padding(horizontal = 18.dp),
                    )
                    Column {
                        Words((at?.sky ?: now.sky).label, Type.title)
                        Words(
                            at?.let {
                                "${it.time.clock()}${it.rainChance?.let { r -> " · $r% rain" }.orEmpty()}"
                            } ?: "Now",
                            Type.body,
                            soft,
                        )
                    }
                }
                if (hours.size > 1) {
                    LineChart(
                        hours.map { Point(it.time, it.temperature) },
                        p.amber,
                        Modifier.padding(top = 26.dp).fillMaxWidth().height(170.dp),
                        stroke = 3.dp,
                    ) {
                        scrub = it
                    }
                    Row(Modifier.fillMaxWidth().padding(top = 8.dp), Arrangement.SpaceBetween) {
                        hours
                            .filterIndexed { i, _ -> i % 6 == 0 }
                            .plus(hours.last())
                            .distinct()
                            .forEach { Words(it.time.clock(), type(14.sp), soft) }
                    }
                }
            }
            if (days.isNotEmpty())
                Column(Modifier.weight(1f)) {
                    val low = days.minOf { it.low }
                    val span = (days.maxOf { it.high } - low).coerceAtLeast(1.0)
                    days.forEachIndexed { i, day ->
                        Row(
                            Modifier.fillMaxWidth().height(52.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Words(
                                if (i == 0) "Today" else day.date.weekday(),
                                Type.body,
                                modifier = Modifier.width(66.dp),
                            )
                            WeatherArt(day.sky, 38.dp)
                            Words(
                                day.rainChance?.takeIf { it >= 10 }?.let { "$it%" } ?: "",
                                type(15.sp, 600),
                                p.blue,
                                Modifier.width(58.dp).padding(start = 10.dp),
                            )
                            Words(degrees(day.low), Type.body, soft, Modifier.width(42.dp))
                            BoxWithConstraints(
                                Modifier.weight(1f)
                                    .height(8.dp)
                                    .clip(CircleShape)
                                    .background(p.track),
                            ) {
                                val from = (((day.low) - low) / span).toFloat()
                                val to = ((day.high - low) / span).toFloat()
                                Box(
                                    Modifier.padding(start = maxWidth * from)
                                        .width((maxWidth * (to - from)).coerceAtLeast(8.dp))
                                        .fillMaxHeight()
                                        .clip(CircleShape)
                                        .background(
                                            Brush.horizontalGradient(listOf(p.blue, p.amber)),
                                        ),
                                )
                            }
                            Words(
                                degrees(day.high),
                                Type.body,
                                modifier = Modifier.padding(start = 12.dp).width(40.dp),
                            )
                        }
                    }
                }
        }
        Words("Weather data by Open-Meteo.com", type(14.sp), soft, Modifier.padding(top = 18.dp))
    }
}

@Composable
private fun RatesDetail(d: Detail.Rates) {
    val p = LocalPalette.current
    val rates = rememberRates(d.widget)
    var chosen by remember { mutableStateOf<Rate?>(null) }
    val current by rememberUpdatedState(rates)
    val r = chosen ?: rates.firstOrNull()
    Column(Modifier.width(1000.dp)) {
        Heading(
            d.widget.title,
            r?.let {
                "${if (chosen == null) "Now" else it.start.show("EEEE")}, ${it.start.clock()}–${it.end.clock()}"
            },
        )
        Row {
            Words(
                r?.let { String.format(java.util.Locale.UK, "%.2f", it.pence) } ?: "—",
                Type.display,
                r?.let { x -> rateColor(x.pence, rates.map { it.pence }.sorted(), p) } ?: ink,
                Modifier.alignByBaseline(),
            )
            Words(" p/kWh", type(24.sp), soft, Modifier.alignByBaseline())
        }
        RateBars(
            rates,
            chosen,
            Modifier.padding(top = 20.dp).fillMaxWidth().height(270.dp).pointerInput(Unit) {
                awaitEachGesture {
                    fun pick(x: Float) {
                        if (current.isNotEmpty())
                            chosen =
                                current[
                                    (x / size.width * current.size)
                                        .toInt()
                                        .coerceIn(0, current.size - 1)]
                    }
                    val down = awaitFirstDown().also { it.consume() }
                    pick(down.position.x)
                    while (true) {
                        val change =
                            awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
                        change.consume()
                        if (!change.pressed) break
                        pick(change.position.x)
                    }
                }
            },
        )
        RateHours(rates)
        cheapest(rates)?.let { (start, price) ->
            Words(
                "Cheapest two hours: ${start.show("EEE HH:mm")}–${start.plusSeconds(7200).clock()}, ${amount(price)}p average",
                Type.body,
                soft,
                Modifier.padding(top = 16.dp),
            )
        }
    }
}

@Composable
private fun EventDetail(e: CalendarEvent) {
    Column(Modifier.width(680.dp).verticalScroll(rememberScrollState())) {
        Heading(
            e.title,
            if (e.allDay) {
                val last = e.end.minusSeconds(3600)
                if (e.start.show("d M") == last.show("d M"))
                    "${e.start.show("EEEE, d MMMM")}, all day"
                else "${e.start.show("EEE d MMM")} – ${last.show("EEE d MMM")}"
            } else "${e.start.show("EEEE, d MMMM")}, ${e.start.clock()} – ${e.end.clock()}",
        )
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(14.dp).clip(CircleShape).background(Color(e.color)))
            Words(e.calendar, Type.body, modifier = Modifier.padding(start = 12.dp))
        }
        Spacer(Modifier.height(16.dp))
        e.location?.let { Fact("Where", it) }
        e.meeting?.let { Fact("Call", "Google Meet") }
        if (e.guests.isNotEmpty())
            Fact(
                "Guests",
                e.guests.take(8).joinToString(", ") +
                    if (e.guests.size > 8) " and ${e.guests.size - 8} more" else "",
            )
        e.description?.let {
            Words(it, Type.body.copy(lineHeight = 26.sp), soft, Modifier.padding(top = 16.dp), 40)
        }
    }
}

@Composable
private fun StockDetail(d: Detail.Stock) {
    val p = LocalPalette.current
    val board = LocalEngine.current.stocks.getValue(d.source)
    val live by board.quotes.collectAsState()
    var range by remember { mutableStateOf(StockRange.DAY) }
    var scrub by remember { mutableStateOf<Point?>(null) }
    var failed by remember { mutableStateOf(false) }
    val loaded = remember { mutableStateMapOf<StockRange, Quote>() }
    LaunchedEffect(range) {
        failed = false
        try {
            loaded[range] = board.quote(d.ref.symbol, range)
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (_: Exception) {
            failed = true
        }
    }
    val q = loaded[range] ?: live[d.ref.symbol].takeIf { range == StockRange.DAY }
    val any = q ?: loaded.values.firstOrNull() ?: live[d.ref.symbol]
    val price = scrub?.value ?: any?.price
    val change = if (q != null && price != null) price - q.reference else null
    val color = if ((q?.change ?: 0.0) >= 0) p.good else p.bad
    Column(Modifier.width(900.dp)) {
        Heading(
            d.ref.name ?: any?.name ?: d.ref.symbol,
            listOfNotNull(
                    d.ref.symbol,
                    any?.exchange,
                    if (any?.open == false) "Market closed" else null,
                )
                .joinToString("  ·  "),
        )
        Row {
            Words(
                price?.let { money(it, any!!.currency) } ?: "—",
                Type.display,
                modifier = Modifier.alignByBaseline(),
            )
            if (change != null)
                Words(
                    "${if (change >= 0) "+" else "−"}${amount2(abs(change))}  (${percent(change / q!!.reference * 100)})",
                    type(22.sp, 600),
                    if (change >= 0) p.good else p.bad,
                    Modifier.alignByBaseline().padding(start = 18.dp),
                )
        }
        Words(
            scrub
                ?.time
                ?.show(
                    if (range == StockRange.DAY || range == StockRange.WEEK) "EEE d MMM, HH:mm"
                    else "d MMMM yyyy",
                ) ?: " ",
            Type.body,
            soft,
        )
        Box(Modifier.fillMaxWidth().height(250.dp).padding(top = 14.dp), Alignment.Center) {
            if (q != null)
                TimeChart(
                    q.points,
                    color,
                    208.dp,
                    Modifier,
                    q.reference,
                    folded = range == StockRange.WEEK,
                    until = q.until,
                ) {
                    scrub = it
                }
            else if (failed) Words("Prices aren’t available right now", Type.body, soft)
        }
        Row(Modifier.padding(top = 18.dp, bottom = 14.dp), Arrangement.spacedBy(10.dp)) {
            StockRange.entries.forEach { r ->
                Pill(r.label, r == range) {
                    scrub = null
                    range = r
                }
            }
        }
        if (any != null)
            Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(48.dp)) {
                fun span(low: Double?, high: Double?) =
                    if (low == null || high == null) "—"
                    else "${money(low, any.currency)} – ${money(high, any.currency)}"
                Box(Modifier.weight(1f)) { Fact("Day range", span(any.dayLow, any.dayHigh)) }
                Box(Modifier.weight(1f)) { Fact("52 weeks", span(any.yearLow, any.yearHigh)) }
            }
    }
}

private fun amount2(n: Double) = String.format(java.util.Locale.UK, "%,.2f", n)

/** Which calendars one widget shows. */
@Composable
private fun CalendarsDetail(d: Detail.Calendars, settings: Settings) {
    val calendars by
        LocalEngine.current.calendars.getValue(d.widget.source).calendars.collectAsState()
    val picks by settings.calendars.collectAsState()
    val choice = CalendarChoice(d.widget.calendars, picks[d.key].orEmpty())
    Column(Modifier.width(620.dp)) {
        Heading("Calendars", "Shown in this widget, on this device")
        Column(Modifier.heightIn(max = 520.dp).verticalScroll(rememberScrollState())) {
            calendars.forEach { c ->
                val shown = choice.shows(c)
                Row(
                    Modifier.fillMaxWidth().heightIn(min = 64.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(Modifier.size(14.dp).clip(CircleShape).background(Color(c.color)))
                    Words(
                        c.name,
                        Type.title,
                        if (shown) ink else soft,
                        Modifier.weight(1f).padding(horizontal = 16.dp),
                    )
                    Toggle(shown, "Show ${c.name}") { settings.showCalendar(d.key, c.id, it) }
                }
            }
        }
    }
}

@Composable
private fun SignInCodeDetail(code: DeviceCode) {
    val address = code.url.removePrefix("https://").removePrefix("www.")
    val cells =
        remember(code) {
            QRCodeWriter()
                .encode(code.url, BarcodeFormat.QR_CODE, 0, 0, mapOf(EncodeHintType.MARGIN to 0))
        }
    Column(Modifier.width(720.dp)) {
        Heading(
            "Sign in to Google",
            "On your phone, scan this or go to $address, then enter the code",
        )
        Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(44.dp), Alignment.CenterVertically) {
            Canvas(
                Modifier.size(230.dp)
                    .clip(RoundedCornerShape(24.dp))
                    .background(Color.White)
                    .padding(22.dp),
            ) {
                val cell = size.width / cells.width
                for (y in 0 until cells.height) for (x in 0 until cells.width) if (cells[x, y])
                    drawRect(
                        Color(0xFF15191B),
                        Offset(x * cell, y * cell),
                        Size(cell + 0.5f, cell + 0.5f),
                    )
            }
            Column(Modifier.weight(1f)) {
                Words(code.code, type(46.sp, 600))
                Words(
                    "This closes by itself once you’ve signed in",
                    Type.body,
                    soft,
                    Modifier.padding(top = 10.dp),
                    2,
                )
            }
        }
    }
}

@Composable
private fun SettingsDetail(settings: Settings, layout: Layout, background: Background, sun: Sun) {
    val engine = LocalEngine.current
    val signIn = LocalSignIn.current
    val p = LocalPalette.current
    val scale by settings.scale.collectAsState()
    val url by settings.layoutUrl.collectAsState()
    val error by layout.error.collectAsState()
    val loginError by engine.loginError.collectAsState()
    val focus = LocalFocusManager.current
    Column(Modifier.width(760.dp).verticalScroll(rememberScrollState())) {
        Heading("Settings")
        engine.config.sources.keys.forEach { key ->
            // Sources without a sign-in have nothing to set.
            val status = (engine.status(key) ?: return@forEach).collectAsState().value
            Row(
                Modifier.fillMaxWidth().heightIn(min = 68.dp),
                Arrangement.SpaceBetween,
                Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Words(engine.name(key), Type.title)
                    Words(
                        loginError?.takeIf { it.first == key }?.second
                            ?: if (engine.config.demo) "Sample data"
                            else
                                when (status) {
                                    Status.ONLINE -> "Connected"
                                    Status.CONNECTING -> "Connecting"
                                    Status.OFFLINE -> "Can’t be reached, trying again"
                                    Status.SIGN_IN -> "Not signed in"
                                },
                        Type.label,
                        soft,
                    )
                }
                if (!engine.config.demo)
                    Pill(
                        if (status == Status.SIGN_IN) "Sign in" else "Sign out",
                        status == Status.SIGN_IN,
                    ) {
                        if (status == Status.SIGN_IN) signIn(key) else engine.signOut(key)
                    }
            }
        }
        val home = LocalHome.current
        val isHome by home.active.collectAsState()
        val blocked by home.blocked.collectAsState()
        Row(
            Modifier.fillMaxWidth().heightIn(min = 68.dp),
            Arrangement.SpaceBetween,
            Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Words("Home app", Type.title)
                Words(
                    if (blocked && !isHome)
                        "Android was told not to ask again. The guide shows how to turn this on over USB"
                    else "Opens when the Portal starts, and in place of its home screen",
                    Type.label,
                    soft,
                )
            }
            Toggle(isHome, "Home app", home::set)
        }
        AssistantSettings(settings)
        Words("Size", Type.title, modifier = Modifier.padding(top = 18.dp, bottom = 10.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            listOf("Small" to 0.9f, "Standard" to 1f, "Large" to 1.12f, "Larger" to 1.25f)
                .forEach { (name, value) ->
                    Pill(name, abs(scale - value) < 0.01f) { settings.setScale(value) }
                }
        }
        Words("Background", Type.title, modifier = Modifier.padding(top = 26.dp, bottom = 10.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Background.entries.forEach { view ->
                val picture = picture(view, sun, 320)
                Column(
                    Modifier.width(150.dp).press(depth = 0.95f) { settings.setBackground(view) },
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Box(
                        Modifier.fillMaxWidth()
                            .aspectRatio(1.6f)
                            .clip(RoundedCornerShape(16.dp))
                            .background(if (view == background) p.amber else p.raised)
                            .padding(3.dp)
                            .clip(RoundedCornerShape(13.dp))
                            .background(p.background),
                    ) {
                        picture?.let {
                            Image(
                                it,
                                null,
                                Modifier.fillMaxSize(),
                                contentScale = ContentScale.Crop,
                            )
                        }
                    }
                    Words(
                        view.scene.name,
                        Type.label,
                        if (view == background) ink else soft,
                        Modifier.padding(top = 6.dp),
                    )
                }
            }
        }
        val fixedSun by settings.fixedSun.collectAsState()
        Words("Time of day", Type.title, modifier = Modifier.padding(top = 22.dp))
        val place = LocalPlace.current
        val sunText =
            remember(place) {
                val at = place?.let { p ->
                    listOf(true, false).map { Sun.next(it, Instant.now(), p)?.clock() }
                }
                if (at == null || null in at) "Auto is light from 08:00 to 18:00"
                else "Auto follows the sun: up at ${at[0]}, down at ${at[1]}"
            }
        Words(sunText, Type.label, soft, Modifier.padding(bottom = 10.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf(
                    "Auto" to null,
                    "Sunrise" to Sun(1.0, true),
                    "Day" to Sun(40.0, false),
                    "Golden" to Sun(5.0, false),
                    "Sunset" to Sun(1.0, false),
                    "Dusk" to Sun(-4.0, false),
                    "Night" to Sun(-30.0, false),
                )
                .forEach { (name, value) ->
                    Pill(name, fixedSun == value) { settings.setFixedSun(value) }
                }
        }
        Words("Layout address", Type.title, modifier = Modifier.padding(top = 26.dp))
        Words(
            "Leave empty to use the file sent over USB",
            Type.label,
            soft,
            Modifier.padding(bottom = 10.dp),
        )
        var text by remember { mutableStateOf(url) }
        Field(text, { text = it }, KeyboardType.Uri) {
            settings.setLayoutUrl(text)
            focus.clearFocus()
        }
        error?.let { Words(it, Type.body, p.bad, Modifier.padding(top = 12.dp), 4) }
    }
}

/** A line of text to type, finished with the keyboard's Done. */
@Composable
private fun Field(
    text: String,
    onChange: (String) -> Unit,
    type: KeyboardType,
    modifier: Modifier = Modifier,
    onDone: () -> Unit,
) {
    val p = LocalPalette.current
    BasicTextField(
        text,
        onChange,
        modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(p.raised).padding(20.dp),
        textStyle = Type.body.copy(color = p.ink),
        singleLine = true,
        cursorBrush = SolidColor(p.amber),
        keyboardOptions =
            KeyboardOptions(
                autoCorrectEnabled = false,
                keyboardType = type,
                imeAction = ImeAction.Done,
            ),
        keyboardActions = KeyboardActions(onDone = { onDone() }),
    )
}

@Composable
private fun AssistantSettings(settings: Settings) {
    val assistant = LocalAssistant.current
    val engine = LocalEngine.current
    val entered by assistant.key.value.collectAsState()
    val wake by settings.wake.collectAsState()
    val allowed by assistant.hearing.allowed.collectAsState()
    val ears by assistant.hearing.ears.collectAsState()
    val unknown by assistant.hearing.unknown.collectAsState()
    val phrases = engine.config.assistant.wakePhrases
    val houseFull by engine.houseFull.collectAsState()
    val fromLayout = engine.config.assistant.geminiKey.isNotEmpty()
    val open = LocalOpen.current
    Row(
        Modifier.fillMaxWidth().heightIn(min = 68.dp),
        Arrangement.SpaceBetween,
        Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f).padding(end = 20.dp)) {
            Words("Voice assistant", Type.title)
            Words(
                when {
                    entered == null && !fromLayout -> "Needs a Gemini key"
                    houseFull == false ->
                        "Works with this dashboard’s devices. See the guide to add more"
                    else -> "Ready. Press the microphone next to the gear to talk"
                },
                Type.label,
                soft,
                lines = 2,
            )
        }
        Pill(if (entered == null) "Enter key" else "Remove key", entered == null && !fromLayout) {
            if (entered == null) open(Detail.GeminiKey) else assistant.key.set("")
        }
    }
    if (entered != null || fromLayout)
        Row(
            Modifier.fillMaxWidth().heightIn(min = 68.dp),
            Arrangement.SpaceBetween,
            Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f).padding(end = 20.dp)) {
                Words(phrases.joinToString(" or ") { "“$it”" }, Type.title, lines = 2)
                Words(
                    when {
                        wake && !allowed ->
                            "The microphone isn’t allowed. Turn this off and on to ask again"
                        wake && ears == Ears.PREPARING -> "Getting ready"
                        wake && unknown.isNotEmpty() ->
                            "The speech model doesn’t know ${unknown.joinToString(" or ") { "“$it”" }}. Change the phrase in the layout"
                        wake && ears == Ears.FAILED -> "The microphone can’t be used right now"
                        else ->
                            "Say ${if (phrases.size > 1) "one" else "it"} to start talking, whenever the dashboard is showing"
                    },
                    Type.label,
                    soft,
                    lines = 2,
                )
            }
            Toggle(wake, "Listen for the wake phrase") {
                settings.setWake(it)
                if (it && !allowed) assistant.askPermission()
            }
        }
}

@Composable
private fun GeminiKeyDetail() {
    val assistant = LocalAssistant.current
    val open = LocalOpen.current
    var text by remember { mutableStateOf("") }
    Column(Modifier.width(720.dp)) {
        Heading(
            "Set up the voice assistant",
            "On your phone or computer, create a free key at aistudio.google.com/apikey, then type it here",
        )
        Field(text, { text = it }, KeyboardType.Password) {
            if (text.isNotBlank()) {
                assistant.key.set(text)
                open(Detail.Settings)
            }
        }
        Words(
            "Once you start talking to it, your voice and what it looks up go to Google. Nothing is sent before that",
            Type.label,
            soft,
            Modifier.padding(top = 14.dp),
            2,
        )
    }
}
