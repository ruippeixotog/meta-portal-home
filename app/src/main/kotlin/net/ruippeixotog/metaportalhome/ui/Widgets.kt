package net.ruippeixotog.metaportalhome.ui

import android.graphics.BitmapFactory
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.ClipOp
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.pointer.PointerInputChange
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import kotlin.math.roundToInt
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import net.ruippeixotog.metaportalhome.core.*
import net.ruippeixotog.metaportalhome.core.sources.*

private val zone
    get() = ZoneId.systemDefault()

@Composable
fun Widget(widget: WidgetConfig, modifier: Modifier) {
    val engine = LocalEngine.current
    val key = widget.source
    val status = key?.let { engine.sources[it]?.status }?.collectAsState()?.value
    if (key != null && status == Status.SIGN_IN) return SignInCard(key, modifier)
    when (widget) {
        is WidgetConfig.Clock -> ClockWidget(modifier)
        is WidgetConfig.Weather -> WeatherWidget(widget, modifier)
        is WidgetConfig.Light -> LightWidget(widget, modifier)
        is WidgetConfig.Switch -> SwitchWidget(widget, modifier)
        is WidgetConfig.Sensors -> SensorsWidget(widget, modifier)
        is WidgetConfig.Climate -> ClimateWidget(widget, modifier)
        is WidgetConfig.Media -> MediaWidget(widget, modifier)
        is WidgetConfig.Action -> ActionWidget(widget, modifier)
        is WidgetConfig.EnergyRates -> RatesWidget(widget, modifier)
        is WidgetConfig.Calendar -> CalendarWidget(widget, modifier)
        is WidgetConfig.Stocks -> StocksWidget(widget, modifier)
        is WidgetConfig.Music -> MusicWidget(widget, modifier)
    }
}

@Composable
private fun SignInCard(source: String, modifier: Modifier) {
    val engine = LocalEngine.current
    val signIn = LocalSignIn.current
    val error by engine.login.error.collectAsState()
    Card(modifier, { signIn(source) }) {
        Column(
            Modifier.align(Alignment.Center),
            Arrangement.spacedBy(6.dp),
            Alignment.CenterHorizontally,
        ) {
            Words("Sign in", Type.title)
            Words(
                engine.config.sources.getValue(source).title,
                Type.label.copy(textAlign = TextAlign.Center),
                soft,
                lines = 2,
            )
            error
                ?.takeIf { it.first == source }
                ?.let {
                    Words(
                        it.second,
                        Type.label.copy(textAlign = TextAlign.Center),
                        LocalPalette.current.bad,
                        lines = 3,
                    )
                }
        }
    }
}

@Composable
fun ClockWidget(modifier: Modifier) {
    val now by rememberNow()
    BoxWithConstraints(modifier.padding(start = 8.dp), Alignment.CenterStart) {
        val size = minOf(maxWidth.value * 0.31f, maxHeight.value * 0.62f).sp
        Column {
            Words(now.toInstant().clock(), type(size, 500, 1f).copy(letterSpacing = (-3).sp))
            Words(
                now.toInstant().show("EEEE, d MMMM"),
                type(26.sp, 500),
                ink.copy(alpha = 0.82f),
                Modifier.padding(start = 4.dp),
            )
        }
    }
}

@Composable
private fun WeatherWidget(w: WidgetConfig.Weather, modifier: Modifier) {
    val open = LocalOpen.current
    val report = weather(w.source)
    val now = report?.now
    val hours = report?.hours.orEmpty()
    val days = report?.days.orEmpty()
    Card(modifier, { open(Detail.Weather(w.source, w.name ?: "Weather")) }, 24.dp) {
        BoxWithConstraints(Modifier.fillMaxSize()) {
            val tall = maxHeight > 260.dp
            val taller = maxHeight > 325.dp
            val count = (maxWidth / 74.dp).toInt().coerceIn(3, 8)
            Column(Modifier.fillMaxSize(), Arrangement.SpaceBetween) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    if (now != null) WeatherArt(now.sky, 104.dp, night = now.night)
                    Spacer(Modifier.width(20.dp))
                    Words(
                        now?.let { degrees(it.temperature) } ?: "—",
                        Type.display.copy(fontSize = 72.sp, lineHeight = 74.sp),
                    )
                    Column(Modifier.weight(1f), Arrangement.spacedBy(3.dp), Alignment.End) {
                        Words(now?.sky?.label ?: "", Type.title)
                        days.firstOrNull()?.let { d ->
                            Words("${degrees(d.high)}  ${degrees(d.low)}", Type.body, soft)
                        }
                    }
                }
                if (tall && hours.isNotEmpty()) {
                    Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) {
                        hours
                            .filter { it.time > Instant.now() }
                            .take(count)
                            .forEach { h ->
                                Column(
                                    Modifier.width(54.dp),
                                    Arrangement.spacedBy(6.dp),
                                    Alignment.CenterHorizontally,
                                ) {
                                    Words(h.time.clock().take(2), Type.label, soft)
                                    WeatherArt(h.sky, 40.dp, night = h.night)
                                    Words(degrees(h.temperature), Type.title)
                                    val chance = h.rainChance ?: 0
                                    Words(
                                        if (chance >= 10) "$chance%" else " ",
                                        type(14.sp, 600),
                                        LocalPalette.current.blue,
                                    )
                                }
                            }
                    }
                }
                if (taller && days.size > 1)
                    Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp)) {
                        days.drop(1).take(4).forEach { d ->
                            Row(
                                Modifier.weight(1f)
                                    .clip(RoundedCornerShape(18.dp))
                                    .background(LocalPalette.current.raised)
                                    .padding(vertical = 10.dp),
                                Arrangement.Center,
                                Alignment.CenterVertically,
                            ) {
                                WeatherArt(d.sky, 38.dp)
                                Column(Modifier.padding(start = 8.dp)) {
                                    Words(d.date.weekday(), type(15.sp, 600))
                                    Words("${degrees(d.high)} ${degrees(d.low)}", type(15.sp), soft)
                                }
                            }
                        }
                    }
            }
        }
    }
}

@Composable
private fun LightWidget(w: WidgetConfig.Light, modifier: Modifier) {
    val engine = LocalEngine.current
    val open = LocalOpen.current
    val p = LocalPalette.current
    val e = entity(w.source, w.entity)
    val name = w.name ?: e?.name ?: ""
    val held = rememberHeld(e?.brightness ?: 0f)
    val level = held.value ?: e?.brightness ?: 0f
    val shown by animateFloatAsState(level, label = "light")
    val on = level > 0f
    val glow by animateColorAsState(e?.glow(p.amber) ?: p.amber, label = "glow")
    val dimmable = e?.dimmable == true
    val current by rememberUpdatedState(e)
    val drag =
        if (!dimmable) Modifier
        else
            Modifier.pointerInput(engine, w.source, w.entity) {
                val start = { _: Offset ->
                    held.drag(held.value ?: current?.brightness ?: 0f)
                }
                val slide = { change: PointerInputChange, share: Float ->
                    change.consume()
                    val before = held.value ?: 0f
                    val after = (before + share).coerceIn(0f, 1f)
                    held.drag(after)
                    if ((after * 100).roundToInt() != (before * 100).roundToInt())
                        engine.dim(w.source, w.entity, after)
                }
                if (size.width > size.height)
                    detectHorizontalDragGestures(start, held::release, held::release) { change, dx
                        ->
                        slide(change, dx / size.width)
                    }
                else
                    detectVerticalDragGestures(start, held::release, held::release) { change, dy ->
                        slide(change, -dy / size.height)
                    }
            }
    val strong = if (p.dark) lerp(glow, p.amber, 0.25f) else lerp(glow, p.amber, 0.45f)
    val words: @Composable (Color, Color, Modifier) -> Unit = { title, detail, place ->
        Box(place.fillMaxSize().padding(20.dp), Alignment.BottomStart) {
            Column {
                Words(name, Type.title, title)
                Words(
                    if (!on) "Off" else if (dimmable) "${(level * 100).roundToInt()}%" else "On",
                    Type.body,
                    detail,
                )
            }
        }
    }
    Card(modifier.then(drag), { open(Detail.Light(w.source, w.entity, name)) }, 0.dp) {
        Box(
            Modifier.fillMaxSize().drawBehind {
                val part = litPart(size, shown)
                if (part.isEmpty) return@drawBehind
                val colors = listOf(strong, lerp(strong, p.amber, 0.35f))
                val wide = size.width > size.height
                drawRect(
                    if (wide) Brush.horizontalGradient(colors.reversed(), 0f, part.right)
                    else Brush.verticalGradient(colors, part.top, size.height),
                    part.topLeft,
                    part.size,
                )
                val inset = 11.dp.toPx()
                val half = 20.dp.toPx()
                if (dimmable && (if (wide) part.width else part.height) > inset * 2) {
                    val at =
                        if (wide) Offset(part.right - inset, size.height / 2)
                        else Offset(size.width / 2, part.top + inset)
                    val along = if (wide) Offset(0f, half) else Offset(half, 0f)
                    drawLine(
                        LitInk.copy(alpha = 0.33f),
                        at - along,
                        at + along,
                        5.dp.toPx(),
                        StrokeCap.Round,
                    )
                }
            },
        ) {
            // Drawn twice, so that each side of the lit part's edge has an ink that reads on it.
            words(p.ink, soft, Modifier.clip({ litPart(it, shown) }, ClipOp.Difference))
            words(
                LitInk,
                LitInk.copy(alpha = 0.75f),
                Modifier.clearAndSetSemantics {}.clip({ litPart(it, shown) }, ClipOp.Intersect),
            )
            Box(Modifier.padding(20.dp)) {
                Badge(
                    Icons.Rounded.Lightbulb,
                    "Switch $name",
                    false,
                    p.amber,
                    56.dp,
                    if (on) strong else null,
                ) {
                    engine.light(w.source, w.entity, !on)
                }
            }
        }
    }
}

private val LitInk = Color(0xFF2A1F0E)

private fun Modifier.clip(part: (Size) -> Rect, op: ClipOp) = drawWithContent {
    val (left, top, right, bottom) = part(size)
    clipRect(left, top, right, bottom, op) { this@drawWithContent.drawContent() }
}

/**
 * The part of a light's tile that shows its [level], along the longest side. Some lights stop just
 * short of full, at 254 of 255, so whatever rounds to 100% fills the tile.
 */
private fun litPart(size: Size, level: Float): Rect {
    val share = if (level >= 0.995f) 1f else level
    return if (size.width > size.height) Rect(0f, 0f, size.width * share, size.height)
    else Rect(0f, size.height * (1 - share), size.width, size.height)
}

@Composable
private fun SwitchWidget(w: WidgetConfig.Switch, modifier: Modifier) {
    val engine = LocalEngine.current
    val open = LocalOpen.current
    val p = LocalPalette.current
    val e = entity(w.source, w.entity)
    val power = entity(w.source, w.power)
    val name = w.name ?: e?.name ?: ""
    val on = e?.isOn == true
    Card(modifier, { open(Detail.Switch(w.source, w)) }) {
        Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
            Badge(icon(w.icon, Icons.Rounded.Power), name, on, p.amber)
            Toggle(on, "Switch $name") {
                engine.call(w.source, w.entity, if (it) "turn_on" else "turn_off")
            }
        }
        Column(Modifier.align(Alignment.BottomStart)) {
            Words(name, Type.title)
            Words(
                (if (on) "On" else "Off") +
                    (power
                        ?.takeIf { it.available }
                        ?.reading()
                        ?.let { " · ${it.first} ${it.second}" } ?: ""),
                Type.body,
                soft,
            )
        }
    }
}

@Composable
fun rememberHistory(source: String, entity: String, hours: Long): List<Point>? {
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

@Composable
fun readingColor(e: Entity?): Color =
    LocalPalette.current.let { p ->
        when (e?.attributes?.str("device_class")) {
            "temperature" -> p.amber
            "humidity",
            "moisture",
            "precipitation" -> p.blue
            "power",
            "energy" -> p.good
            else -> p.soft
        }
    }

@Composable
private fun SensorsWidget(w: WidgetConfig.Sensors, modifier: Modifier) {
    val open = LocalOpen.current
    Card(modifier, padding = 0.dp) {
        Column(Modifier.fillMaxSize()) {
            Words(
                w.title,
                Type.title,
                modifier = Modifier.padding(start = 22.dp, top = 20.dp, end = 22.dp),
            )
            BoxWithConstraints(Modifier.fillMaxSize()) {
                val across = (maxWidth / 150.dp).toInt().coerceIn(1, w.items.size.coerceAtMost(4))
                Column(Modifier.fillMaxSize()) {
                    w.items.chunked(across).forEach { row ->
                        Row(Modifier.weight(1f).fillMaxWidth()) {
                            row.forEach { ref ->
                                val e = entity(w.source, ref.entity)
                                val name = ref.name ?: e?.name.orEmpty()
                                val (value, unit) = e?.reading() ?: ("—" to "")
                                Box(
                                    Modifier.weight(1f).fillMaxHeight().press {
                                        open(Detail.Reading(w.source, ref.entity, name))
                                    },
                                ) {
                                    if (e?.number != null)
                                        BoxWithConstraints(Modifier.fillMaxSize()) {
                                            if (maxHeight > 120.dp)
                                                rememberHistory(w.source, ref.entity, 24)?.let {
                                                    LineChart(
                                                        it,
                                                        readingColor(e),
                                                        Modifier.align(Alignment.BottomCenter)
                                                            .padding(
                                                                start = 22.dp,
                                                                end = 22.dp,
                                                                bottom = 20.dp,
                                                            )
                                                            .fillMaxWidth()
                                                            .fillMaxHeight(0.3f),
                                                        calm = true,
                                                    )
                                                }
                                        }
                                    Column(Modifier.padding(start = 22.dp, top = 6.dp)) {
                                        Row {
                                            Words(
                                                value,
                                                Type.number,
                                                modifier = Modifier.alignByBaseline(),
                                            )
                                            Words(
                                                " $unit",
                                                Type.title,
                                                soft,
                                                Modifier.alignByBaseline(),
                                            )
                                        }
                                        Words(name, Type.label, soft)
                                    }
                                }
                            }
                            repeat(across - row.size) { Spacer(Modifier.weight(1f)) }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun climateColor(e: Entity?): Color =
    LocalPalette.current.let { p ->
        when (e?.attributes?.str("hvac_action") ?: e?.state) {
            "heating",
            "heat" -> p.amber
            "cooling",
            "cool" -> p.blue
            "drying",
            "dry" -> p.good
            else -> p.soft
        }
    }

fun hvacName(mode: String) =
    when (mode) {
        "heat_cool" -> "Heat & cool"
        "fan_only" -> "Fan"
        else -> mode.replace('_', ' ').replaceFirstChar { it.uppercase() }
    }

/** The target temperature as asked for on screen, sent once the presses stop. */
@Composable
fun rememberTarget(source: String, e: Entity?): Pair<Double?, (Int) -> Unit> {
    val engine = LocalEngine.current
    val real = e?.attributes?.num("temperature")
    var asked by remember { mutableStateOf<Double?>(null) }
    LaunchedEffect(real) { asked = null }
    LaunchedEffect(asked) {
        val value = asked ?: return@LaunchedEffect
        delay(700)
        engine.call(source, e!!.id, "set_temperature", "temperature" to value)
        delay(5_000)
        asked = null
    }
    return (asked ?: real) to
        { steps ->
            val from = asked ?: real
            if (from != null && e != null)
                asked =
                    (from + steps * (e.attributes.num("target_temp_step") ?: 0.5)).coerceIn(
                        e.attributes.num("min_temp") ?: 5.0,
                        e.attributes.num("max_temp") ?: 35.0,
                    )
        }
}

@Composable
private fun ClimateWidget(w: WidgetConfig.Climate, modifier: Modifier) {
    val open = LocalOpen.current
    val p = LocalPalette.current
    val e = entity(w.source, w.entity)
    val name = w.name ?: e?.name ?: ""
    val (target, change) = rememberTarget(w.source, e)
    val low = e?.attributes?.num("min_temp") ?: 5.0
    val high = e?.attributes?.num("max_temp") ?: 35.0
    val at by
        animateFloatAsState(
            target?.let { ((it - low) / (high - low)).toFloat().coerceIn(0f, 1f) } ?: 0f,
            label = "target",
        )
    val color = climateColor(e)
    Card(modifier, { open(Detail.Climate(w.source, w.entity, name)) }) {
        Column(Modifier.fillMaxSize()) {
            Words(name, Type.title)
            Words(
                e?.let { hvacName(it.attributes.str("hvac_action") ?: it.state) } ?: "",
                Type.body,
                soft,
            )
            BoxWithConstraints(Modifier.weight(1f).fillMaxWidth(), Alignment.Center) {
                val size = minOf(maxWidth, maxHeight + 20.dp)
                Canvas(Modifier.size(size)) {
                    val stroke = Stroke(14.dp.toPx(), cap = StrokeCap.Round)
                    val inset = 12.dp.toPx()
                    val box = Size(this.size.width - 2 * inset, this.size.height - 2 * inset)
                    drawArc(p.track, 145f, 250f, false, Offset(inset, inset), box, style = stroke)
                    if (e?.state != "off" && at > 0f)
                        drawArc(
                            color,
                            145f,
                            250f * at,
                            false,
                            Offset(inset, inset),
                            box,
                            style = stroke,
                        )
                }
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Words(
                        target?.let { amount(it) + "°" } ?: "—",
                        Type.display.copy(fontSize = 52.sp, lineHeight = 54.sp),
                    )
                    e?.attributes?.num("current_temperature")?.let {
                        Words("Now ${amount(it)}°", Type.label, soft)
                    }
                }
            }
            Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) {
                Badge(Icons.Rounded.Remove, "Cooler", false, p.amber) { change(-1) }
                Badge(Icons.Rounded.Add, "Warmer", false, p.amber) { change(1) }
            }
        }
    }
}

@Composable
fun rememberPicture(source: String, path: String?): ImageBitmap? {
    val home = home(source)
    return produceState<ImageBitmap?>(null, home, path) {
            value = path?.let {
                withContext(Dispatchers.IO) {
                    runCatching {
                        home.image(it)?.let { bytes ->
                            BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.asImageBitmap()
                        }
                    }
                        .getOrNull()
                }
            }
        }
        .value
}

@Composable
private fun MediaWidget(w: WidgetConfig.Media, modifier: Modifier) {
    val engine = LocalEngine.current
    val open = LocalOpen.current
    val p = LocalPalette.current
    val e = entity(w.source, w.entity)
    val name = w.name ?: e?.name ?: ""
    val title = e?.attributes?.str("media_title") ?: e?.attributes?.str("app_name")
    val active = e?.isOn == true
    val art = rememberPicture(w.source, e?.attributes?.str("entity_picture").takeIf { active })
    Card(modifier, { open(Detail.Media(w.source, w.entity, name)) }) {
        Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) {
            if (art != null)
                Image(
                    art,
                    null,
                    Modifier.size(72.dp).clip(RoundedCornerShape(16.dp)),
                    contentScale = ContentScale.Crop,
                )
            else Badge(icon("tv", Icons.Rounded.Tv), name, active, p.blue, 56.dp)
            if (active)
                Badge(
                    if (e?.state == "playing") Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                    "Play or pause",
                    false,
                    p.blue,
                    56.dp,
                ) {
                    engine.call(w.source, w.entity, "media_play_pause")
                }
            else
                Badge(Icons.Rounded.PowerSettingsNew, "Turn on $name", false, p.blue, 56.dp) {
                    engine.call(w.source, w.entity, "turn_on")
                }
        }
        Column(Modifier.align(Alignment.BottomStart)) {
            Words(if (active) title ?: name else name, Type.title)
            Words(
                if (active) e.attributes.str("media_artist") ?: if (title != null) name else "On"
                else "Off",
                Type.body,
                soft,
            )
        }
    }
}

@Composable
private fun ActionWidget(w: WidgetConfig.Action, modifier: Modifier) {
    val engine = LocalEngine.current
    val p = LocalPalette.current
    val e = entity(w.source, w.entity)
    val name = w.name ?: e?.name ?: ""
    var ran by remember { mutableIntStateOf(0) }
    var done by remember { mutableStateOf(false) }
    LaunchedEffect(ran) {
        if (ran > 0) {
            done = true
            delay(1_600)
            done = false
        }
    }
    Card(
        modifier,
        {
            engine.call(
                w.source,
                w.entity,
                if (w.entity.substringBefore('.') in setOf("button", "input_button")) "press"
                else "turn_on",
            )
            ran++
        },
    ) {
        Badge(
            if (done) Icons.Rounded.Check else icon(w.icon, Icons.Rounded.AutoAwesome),
            name,
            done,
            p.good,
        )
        Words(name, Type.title, modifier = Modifier.align(Alignment.BottomStart))
    }
}

fun rateColor(value: Double, sorted: List<Double>, p: Palette): Color =
    when {
        value <= sorted[sorted.size / 4] -> p.good
        value >= sorted[(sorted.size * 0.85).toInt().coerceAtMost(sorted.size - 1)] -> p.bad
        else -> p.amber
    }

@Composable
fun rememberRates(w: WidgetConfig.EnergyRates): List<Rate> {
    val today = entity(w.source, w.today)
    val tomorrow = entity(w.source, w.tomorrow)
    val now by rememberNow()
    return remember(today, tomorrow, now) {
        (today?.rates().orEmpty() + tomorrow?.rates().orEmpty())
            .distinctBy { it.start }
            .sortedBy { it.start }
            .filter { it.end > now.toInstant() }
    }
}

/** The start of the cheapest two hours ahead, and their average price. */
fun cheapest(rates: List<Rate>): Pair<Instant, Double>? =
    rates
        .windowed(4)
        .minByOrNull { w -> w.sumOf { it.pence } }
        ?.let { w -> w.first().start to w.sumOf { it.pence } / 4 }

@Composable
fun RateBars(rates: List<Rate>, chosen: Rate?, modifier: Modifier) {
    val p = LocalPalette.current
    val sorted = remember(rates) { rates.map { it.pence }.sorted() }
    Canvas(modifier) {
        if (rates.isEmpty()) return@Canvas
        val top = sorted.last().coerceAtLeast(1.0)
        val slot = size.width / rates.size
        val bar = slot * 0.68f
        rates.forEachIndexed { i, r ->
            val h = (size.height * (r.pence / top).toFloat()).coerceAtLeast(bar)
            val color = rateColor(r.pence, sorted, p)
            drawRoundRect(
                if (chosen == null || chosen == r) color else color.copy(alpha = 0.35f),
                Offset(i * slot + (slot - bar) / 2, size.height - h),
                Size(bar, h),
                CornerRadius(bar / 2),
            )
        }
    }
}

@Composable
fun RateHours(rates: List<Rate>) =
    Row(Modifier.fillMaxWidth().height(28.dp), verticalAlignment = Alignment.Bottom) {
        rates.chunked(8).forEach { part ->
            Box(Modifier.weight(part.size.toFloat())) {
                if (part.size > 3) Words(part.first().start.clock(), type(14.sp, 500), soft)
            }
        }
    }

@Composable
private fun RatesWidget(w: WidgetConfig.EnergyRates, modifier: Modifier) {
    val open = LocalOpen.current
    val rates = rememberRates(w)
    Card(modifier, { open(Detail.Rates(w)) }, 24.dp) {
        Column(Modifier.fillMaxSize()) {
            Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.Top) {
                Column {
                    Words(w.title, Type.title)
                    Row {
                        Words(
                            rates.firstOrNull()?.let { amount(it.pence) } ?: "—",
                            Type.display,
                            modifier = Modifier.alignByBaseline(),
                        )
                        Words(
                            "p now",
                            Type.title,
                            soft,
                            Modifier.alignByBaseline().padding(start = 4.dp),
                        )
                    }
                }
                cheapest(rates)?.let { (start, price) ->
                    Column(horizontalAlignment = Alignment.End) {
                        Words("Cheapest", Type.label, soft)
                        Words(
                            "${start.clock()}–${start.plusSeconds(7200).clock()}",
                            Type.title,
                            LocalPalette.current.good,
                        )
                        Words("${amount(price)}p average", Type.label, soft)
                    }
                }
            }
            Spacer(Modifier.height(20.dp))
            RateBars(rates, null, Modifier.weight(1f).fillMaxWidth())
            RateHours(rates)
        }
    }
}

@Composable
private fun CalendarWidget(w: WidgetConfig.Calendar, modifier: Modifier) {
    val events = calendarEvents(w)
    val now by rememberNow()
    val today = now.toLocalDate()
    when (w.view) {
        CalendarView.WEEK -> WeekView(w, events, today, now.toInstant(), modifier)
        CalendarView.AGENDA -> ListView(w, events, 7, today, now.toInstant(), modifier)
        CalendarView.TODAY -> ListView(w, events, 2, today, now.toInstant(), modifier)
    }
}

@Composable
private fun ListView(
    w: WidgetConfig.Calendar,
    events: List<CalendarEvent>?,
    days: Int,
    today: LocalDate,
    now: Instant,
    modifier: Modifier,
) {
    Card(modifier, padding = 0.dp) {
        LazyColumn(
            Modifier.fillMaxSize(),
            contentPadding = PaddingValues(20.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            for (i in 0 until days) {
                val day = today.plusDays(i.toLong())
                // An event over several days is listed once, on the first of them shown.
                val list =
                    events.orEmpty().filter {
                        it.on(day, zone) &&
                            it.end > now &&
                            (i == 0 || !it.on(day.minusDays(1), zone))
                    }
                if (i > 0 && list.isEmpty()) continue
                val title =
                    when (i) {
                        0 -> "Today"
                        1 -> "Tomorrow"
                        else -> day.atStartOfDay(zone).toInstant().show("EEEE d")
                    }
                val (whole, timed) = list.partition { it.allDay }
                item {
                    Row(
                        Modifier.fillMaxWidth()
                            .padding(
                                start = 4.dp,
                                top = if (i == 0) 0.dp else 14.dp,
                                bottom = 4.dp,
                            ),
                        Arrangement.SpaceBetween,
                        Alignment.CenterVertically,
                    ) {
                        Words(title, Type.title)
                        if (i == 0) ChooseCalendars(w)
                    }
                }
                if (whole.isNotEmpty()) item { Column { whole.forEach { AllDayRow(it) } } }
                if (i == 0 && events != null && list.isEmpty())
                    item {
                        Words("Nothing else today", Type.body, soft, Modifier.padding(start = 4.dp))
                    }
                items(timed) { EventRow(it, now) }
            }
        }
    }
}

/** Opens the choice of calendars for one widget. */
@Composable
private fun ChooseCalendars(w: WidgetConfig.Calendar, modifier: Modifier = Modifier) {
    val open = LocalOpen.current
    val key = LocalEngine.current.config.calendarKey(w)
    IconButton(Icons.Rounded.Tune, "Choose calendars", modifier, 36.dp, 20.dp) {
        open(Detail.Calendars(key, w))
    }
}

/** An event without a time, as one quiet line. Its dot sits under the bars of the timed events. */
@Composable
private fun AllDayRow(e: CalendarEvent) {
    val open = LocalOpen.current
    Row(
        Modifier.fillMaxWidth()
            .press { open(Detail.Event(e)) }
            .height(34.dp)
            .padding(horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Dot(e.color, 9.dp)
        Words(e.title, type(17.sp, 500), soft, Modifier.padding(start = 12.dp))
    }
}

/** The same in the week's columns, where every event has a box. */
@Composable
private fun AllDay(e: CalendarEvent, modifier: Modifier = Modifier) {
    val open = LocalOpen.current
    Row(
        modifier
            .press(depth = 0.94f) { open(Detail.Event(e)) }
            .clip(CircleShape)
            .background(LocalPalette.current.raised.copy(alpha = 0.75f))
            .height(36.dp)
            .padding(horizontal = 13.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Dot(e.color, 8.dp)
        Words(e.title, type(15.sp, 500), soft, Modifier.padding(start = 8.dp))
    }
}

@Composable
private fun EventRow(e: CalendarEvent, now: Instant) {
    val open = LocalOpen.current
    val p = LocalPalette.current
    val current = e.start <= now
    Row(
        Modifier.fillMaxWidth()
            .press { open(Detail.Event(e)) }
            .clip(RoundedCornerShape(18.dp))
            .background(
                if (current) Color(e.color).copy(alpha = if (p.dark) 0.22f else 0.25f)
                else Color.Transparent,
            )
            .padding(horizontal = 6.dp, vertical = 9.dp)
            .height(IntrinsicSize.Min),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.width(5.dp).fillMaxHeight().clip(CircleShape).background(Color(e.color)))
        Column(Modifier.padding(start = 14.dp)) {
            Words(e.title, type(19.sp, 600))
            Words(
                if (current) "Now, until ${e.end.clock()}"
                else "${e.start.clock()} – ${e.end.clock()}",
                Type.label,
                soft,
            )
        }
    }
}

@Composable
private fun WeekView(
    w: WidgetConfig.Calendar,
    events: List<CalendarEvent>?,
    today: LocalDate,
    now: Instant,
    modifier: Modifier,
) {
    val open = LocalOpen.current
    val p = LocalPalette.current
    Card(modifier, padding = 12.dp) {
        Row(Modifier.fillMaxSize(), Arrangement.spacedBy(6.dp)) {
            for (i in 0L..6L) {
                val day = today.plusDays(i)
                val start = day.atStartOfDay(zone).toInstant()
                Column(
                    Modifier.weight(1f)
                        .fillMaxHeight()
                        .clip(RoundedCornerShape(20.dp))
                        .background(if (i == 0L) p.raised else Color.Transparent)
                        .padding(8.dp),
                ) {
                    Words(
                        if (i == 0L) "Today" else start.show("EEE"),
                        Type.label,
                        soft,
                        Modifier.padding(start = 6.dp, top = 6.dp),
                    )
                    Words(
                        start.show("d"),
                        Type.number,
                        modifier = Modifier.padding(start = 6.dp, bottom = 12.dp),
                    )
                    LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(events.orEmpty().filter { it.on(day, zone) }) { e ->
                            if (e.allDay) return@items AllDay(e, Modifier.fillMaxWidth())
                            val color = Color(e.color)
                            Column(
                                Modifier.fillMaxWidth()
                                    .press { open(Detail.Event(e)) }
                                    .graphicsLayer { alpha = if (e.end < now) 0.45f else 1f }
                                    .clip(RoundedCornerShape(14.dp))
                                    .background(color.copy(alpha = if (p.dark) 0.24f else 0.3f))
                                    .padding(horizontal = 12.dp, vertical = 10.dp),
                            ) {
                                Words(
                                    if (e.start < start) "Until ${e.end.clock()}"
                                    else e.start.clock(),
                                    type(15.sp, 600),
                                    soft,
                                )
                                Words(e.title, type(17.sp, 600, 1.18f), lines = 3)
                            }
                        }
                    }
                }
            }
        }
        ChooseCalendars(w, Modifier.align(Alignment.TopEnd).padding(4.dp))
    }
}

@Composable
private fun StocksWidget(w: WidgetConfig.Stocks, modifier: Modifier) {
    val open = LocalOpen.current
    val p = LocalPalette.current
    val quotes by LocalEngine.current.source<StockBoard>(w.source).quotes.collectAsState()
    Card(modifier, padding = 0.dp) {
        BoxWithConstraints(Modifier.fillMaxSize()) {
            val small = maxHeight < 230.dp
            val chart = if (maxWidth > 340.dp) 96.dp else 62.dp
            val row =
                if (small) ((maxHeight - 20.dp) / w.symbols.size).coerceIn(60.dp, 82.dp) else 82.dp
            LazyColumn(
                Modifier.fillMaxSize(),
                contentPadding =
                    PaddingValues(horizontal = 12.dp, vertical = if (small) 10.dp else 20.dp),
                verticalArrangement = if (small) Arrangement.Center else Arrangement.Top,
            ) {
                if (!small)
                    item {
                        Words(
                            w.title,
                            Type.title,
                            modifier = Modifier.padding(start = 10.dp, bottom = 8.dp),
                        )
                    }
                items(w.symbols) { ref ->
                    val q = quotes[ref.symbol]
                    val color = if ((q?.change ?: 0.0) >= 0) p.good else p.bad
                    Row(
                        Modifier.fillMaxWidth()
                            .press { open(Detail.Stock(w.source, ref)) }
                            .padding(horizontal = 10.dp)
                            .height(row),
                        Arrangement.spacedBy(14.dp),
                        Alignment.CenterVertically,
                    ) {
                        Column(Modifier.weight(1f)) {
                            Words(ref.name ?: q?.name ?: ref.symbol, type(19.sp, 600))
                            if (!small) Words(ref.symbol, Type.label, soft)
                        }
                        if (q != null)
                            LineChart(
                                q.points,
                                color,
                                Modifier.size(chart, 36.dp),
                                q.reference,
                                2.dp,
                                false,
                                until = q.until,
                            )
                        Column(Modifier.widthIn(min = 84.dp), horizontalAlignment = Alignment.End) {
                            Words(q?.let { money(it.price, it.currency) } ?: "—", type(19.sp, 600))
                            if (q != null) Words(percent(q.percent), type(16.sp, 600), color)
                        }
                    }
                }
            }
        }
    }
}
