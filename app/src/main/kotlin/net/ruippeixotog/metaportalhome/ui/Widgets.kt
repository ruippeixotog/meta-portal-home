package net.ruippeixotog.metaportalhome.ui

import android.graphics.BitmapFactory
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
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
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import kotlin.math.ceil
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
        val title = engine.config.sources.getValue(source).title
        val centered = Type.label.copy(textAlign = TextAlign.Center)
        FirstFit(
            listOf(
                {
                    Column(
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Words("Sign in", Type.title)
                        Words(title, centered, soft, lines = 2)
                        error
                            ?.takeIf { it.first == source }
                            ?.let {
                                Words(it.second, centered, LocalPalette.current.bad, lines = 3)
                            }
                    }
                },
                { Words("Sign in to $title", centered, lines = 3) },
            ),
            Modifier.align(Alignment.Center),
        )
    }
}

private val DateType = type(26.sp, 500)

@Composable
fun ClockWidget(modifier: Modifier) {
    val now by rememberNow()
    BoxWithConstraints(modifier.padding(start = 8.dp), Alignment.CenterStart) {
        val dated = maxHeight > 72.dp
        val room = maxHeight - if (dated) linesHeight(DateType) else 0.dp
        // The digits' line is 1.2 times their size.
        val size =
            minOf(maxWidth.value * 0.31f, maxHeight.value * 0.62f, (room.value - 2) / 1.2f).sp
        Column {
            Words(now.toInstant().clock(), type(size, 500, 1f).copy(letterSpacing = (-3).sp))
            if (dated)
                FirstFit(
                    listOf("EEEE, d MMMM", "EEE, d MMMM", "EEE d MMM", "EEE d").map { format ->
                        {
                            Words(
                                now.toInstant().show(format),
                                DateType,
                                ink.copy(alpha = 0.82f),
                                Modifier.padding(start = 4.dp),
                            )
                        }
                    },
                )
        }
    }
}

/** The ways to show the weather now, from the largest. */
private enum class NowSize(
    val art: Dp,
    val degrees: Int,
    val beside: Boolean = false,
    val label: Boolean = true,
) {
    WIDE(104.dp, 72, beside = true),
    COMPACT(72.dp, 54, beside = true),
    STACKED(72.dp, 54),
    SMALL(52.dp, 42),
    BARE(52.dp, 42, label = false),
    TINY(36.dp, 32, label = false),
    ROW(40.dp, 32, beside = true, label = false),
}

@Composable
private fun WeatherWidget(w: WidgetConfig.Weather, modifier: Modifier) {
    val open = LocalOpen.current
    val report = weather(w.source)
    val hours = report?.hours.orEmpty()
    val days = report?.days.orEmpty()
    Card(modifier, { open(Detail.Weather(w.source, w.name ?: "Weather")) }, 24.dp) {
        BoxWithConstraints(Modifier.fillMaxSize()) {
            val hourCount = (((maxWidth - 54.dp) / 78.dp).roundToInt() + 1).coerceIn(1, 8)
            val dayCount = ((maxWidth + 8.dp) / 112.dp).toInt().coerceIn(1, 6)
            // More of the forecast matters more than a large view of the weather now.
            val forecasts =
                listOf(true to true, true to false, false to true, false to false).filter {
                    (hourly, daily) ->
                    (!hourly || hours.isNotEmpty()) && (!daily || days.size > 1)
                }
            FirstFit(
                forecasts.flatMap { (hourly, daily) ->
                    NowSize.entries.map { size ->
                        {
                            Column(Modifier.fillMaxSize(), Arrangement.SpaceBetween) {
                                WeatherNow(report, size)
                                if (hourly) WeatherHours(hours, hourCount)
                                if (daily) WeatherDays(days, dayCount)
                            }
                        }
                    }
                },
            )
        }
    }
}

@Composable
private fun WeatherNow(report: WeatherReport?, size: NowSize) {
    val now = report?.now
    val today = report?.days?.firstOrNull()
    val range: @Composable () -> Unit = {
        today?.let { Words("${degrees(it.high)}  ${degrees(it.low)}", Type.body, soft) }
    }
    Column(Modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            if (now != null) WeatherArt(now.sky, size.art, night = now.night)
            Spacer(Modifier.width(size.art * 0.19f))
            Words(
                now?.let { degrees(it.temperature) } ?: "—",
                Type.display.copy(
                    fontSize = size.degrees.sp,
                    lineHeight = (size.degrees + 2).sp,
                ),
            )
            if (size.beside)
                Column(
                    Modifier.weight(1f).padding(start = 12.dp),
                    Arrangement.spacedBy(3.dp),
                    Alignment.End,
                ) {
                    if (size.label) Words(now?.sky?.label ?: "", Type.title)
                    range()
                }
        }
        if (!size.beside)
            Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                if (size.label)
                    Words(
                        now?.sky?.label ?: "",
                        Type.title,
                        modifier = Modifier.padding(end = 8.dp),
                    )
                range()
            }
    }
}

@Composable
private fun WeatherHours(hours: List<WeatherReport.Hour>, count: Int) =
    Row(Modifier.fillMaxWidth().padding(top = 12.dp), Arrangement.SpaceBetween) {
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

@Composable
private fun WeatherDays(days: List<WeatherReport.Day>, count: Int) =
    Row(Modifier.fillMaxWidth().padding(top = 12.dp), Arrangement.spacedBy(8.dp)) {
        days.drop(1).take(count).forEach { d ->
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

/** The name of a tile, and how it is under that. */
@Composable
private fun TileWords(
    name: String,
    detail: String? = null,
    ink: Color = LocalPalette.current.ink,
    soft: Color = LocalPalette.current.soft,
) = Column {
    Words(name, Type.title, ink, least = 14.sp)
    if (detail != null) Words(detail, Type.body, soft, least = 14.sp)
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
        Tile(place.edgePadding(20.dp), 56.dp, badge = { Spacer(Modifier.size(it)) }) {
            TileWords(
                name,
                if (!on) "Off" else if (dimmable) "${(level * 100).roundToInt()}%" else "On",
                title,
                detail,
            )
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
            Tile(
                Modifier.edgePadding(20.dp),
                56.dp,
                badge = {
                    Badge(
                        Icons.Rounded.Lightbulb,
                        "Switch $name",
                        false,
                        p.amber,
                        it,
                        if (on) strong else null,
                    ) {
                        engine.light(w.source, w.entity, !on)
                    }
                },
            )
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
        Tile(
            badge = { Badge(icon(w.icon, Icons.Rounded.Power), name, on, p.amber, it) },
            control = {
                Toggle(on, "Switch $name") {
                    engine.call(w.source, w.entity, if (it) "turn_on" else "turn_off")
                }
            },
        ) {
            TileWords(
                name,
                (if (on) "On" else "Off") +
                    (power
                        ?.takeIf { it.available }
                        ?.reading()
                        ?.let { " · ${it.first} ${it.second}" } ?: ""),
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

/** How large a reading is, with the least width that suits it. */
private enum class ReadingSize(
    val value: TextStyle,
    val unit: TextStyle,
    val label: TextStyle,
    val width: Dp = 0.dp,
    /** The name goes on the value's line, before it. */
    val line: Boolean = false,
) {
    LARGE(Type.number, Type.title, Type.label, 150.dp),
    MEDIUM(type(28.sp, 500, 1.05f), Type.body, Type.label, 112.dp),
    SMALL(type(22.sp, 500, 1.05f), type(15.sp, 500), type(14.sp, 500)),
    LINE(type(17.sp, 500, 1.05f), type(13.sp, 500, 1.05f), type(14.sp, 500, 1.05f), line = true),
}

/** The least height of a reading's chart. */
private val leastChart = 22.dp

/** Readings of one size in a grid, whose rows are at least [least] high. */
private class ReadingGrid(val size: ReadingSize, val across: Int, val least: Dp)

@Composable
private fun SensorsWidget(w: WidgetConfig.Sensors, modifier: Modifier) {
    val items =
        w.items.map { ref ->
            val e = entity(w.source, ref.entity)
            Triple(ref, e, ref.name ?: e?.name.orEmpty())
        }
    Card(modifier, padding = 0.dp) {
        BoxWithConstraints(Modifier.fillMaxSize()) {
            val top = edge(20.dp)
            val side = top + 2.dp
            val grids =
                ReadingSize.entries.map { size ->
                    val readings = items.map { (_, e) -> e?.reading() ?: ("—" to "") }
                    val value =
                        textWidth(readings.map { it.first }, size.value) +
                            textWidth(readings.map { " ${it.second}" }, size.unit)
                    // A name can shrink a little.
                    val name = textWidth(items.map { it.third }, size.label) * 0.9f
                    val words = if (size.line) name + value + 6.dp else maxOf(name, value)
                    val across = ((maxWidth - side) / maxOf(size.width, words + side)).toInt()
                    ReadingGrid(
                        size,
                        across.coerceIn(1, items.size.coerceIn(1, 4)),
                        if (size.line) linesHeight(size.value) + 2.dp
                        else linesHeight(size.value, size.label) + 10.dp,
                    )
                }
            fun rows(grid: ReadingGrid) = ceil(items.size / grid.across.toFloat()).toInt()
            // The title gives way where it would push readings out of view.
            val under = maxHeight - top - linesHeight(Type.title)
            val titled = grids.last().let { it.least * rows(it) + 4.dp <= under }
            val room = if (titled) under else maxHeight
            // What stays free under the last row. A chart has its own padding.
            fun spare(grid: ReadingGrid) = if (grid.size.line) 4.dp else 10.dp
            fun charts(grid: ReadingGrid) =
                !grid.size.line && (grid.least + leastChart + top) * rows(grid) <= room
            // A chart matters more than the largest numbers, but not more than readable ones.
            val grid =
                grids.take(2).firstOrNull { charts(it) }
                    ?: grids.firstOrNull { it.least * rows(it) + spare(it) <= room }
                    ?: grids.last()
            val free = if (charts(grid)) room else room - spare(grid)
            val height = maxOf(free / rows(grid).coerceAtLeast(1), grid.least)
            Column(Modifier.fillMaxSize()) {
                if (titled)
                    Words(
                        w.title,
                        Type.title,
                        modifier = Modifier.padding(start = side, top = top, end = side),
                    )
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    items.chunked(grid.across).forEach { row ->
                        Row(Modifier.height(height).fillMaxWidth()) {
                            row.forEach { (ref, e, name) ->
                                Reading(
                                    w.source,
                                    ref.entity,
                                    e,
                                    name,
                                    grid.size,
                                    side,
                                    // The chart takes what the words leave, if that is enough.
                                    minOf(
                                            (height - top) * 0.3f,
                                            height - grid.least - top,
                                        )
                                        .takeIf { it >= leastChart },
                                    Modifier.weight(1f).fillMaxHeight(),
                                )
                            }
                            repeat(grid.across - row.size) { Spacer(Modifier.weight(1f)) }
                        }
                    }
                }
            }
        }
    }
}

/** One reading, over the last day's history when there is a [chart] height. */
@Composable
private fun Reading(
    source: String,
    entity: String,
    e: Entity?,
    name: String,
    size: ReadingSize,
    side: Dp,
    chart: Dp?,
    modifier: Modifier,
) {
    val open = LocalOpen.current
    val (value, unit) = e?.reading() ?: ("—" to "")
    val number: @Composable () -> Unit = {
        Row {
            Words(value, size.value, modifier = Modifier.alignByBaseline())
            if (unit.isNotEmpty()) Words(" $unit", size.unit, soft, Modifier.alignByBaseline())
        }
    }
    Box(modifier.press { open(Detail.Reading(source, entity, name)) }) {
        if (size.line)
            return@Box Row(
                Modifier.fillMaxSize().padding(horizontal = side),
                Arrangement.spacedBy(6.dp),
                Alignment.CenterVertically,
            ) {
                Words(name, size.label, soft, Modifier.weight(1f), least = 11.sp)
                number()
            }
        if (e?.number != null && chart != null)
            rememberHistory(source, entity, 24)?.let {
                LineChart(
                    it,
                    readingColor(e),
                    Modifier.align(Alignment.BottomCenter)
                        .padding(start = side, end = side, bottom = side - 2.dp)
                        .fillMaxWidth()
                        .height(chart),
                    calm = true,
                )
            }
        Column(Modifier.padding(start = side, top = 6.dp)) {
            number()
            Words(name, size.label, soft, least = 12.sp)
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
    val state = e?.let { hvacName(it.attributes.str("hvac_action") ?: it.state) } ?: ""
    val current = e?.attributes?.num("current_temperature")?.let { "Now ${amount(it)}°" }
    val goal = target?.let { amount(it) + "°" } ?: "—"
    val cooler: @Composable (Dp) -> Unit = {
        Badge(Icons.Rounded.Remove, "Cooler", false, p.amber, it) { change(-1) }
    }
    val warmer: @Composable (Dp) -> Unit = {
        Badge(Icons.Rounded.Add, "Warmer", false, p.amber, it) { change(1) }
    }
    Card(modifier, { open(Detail.Climate(w.source, w.entity, name)) }) {
        BoxWithConstraints(Modifier.fillMaxSize()) {
            val words = linesHeight(Type.title, Type.body)
            // On a narrow tile the buttons leave room for the temperature between them.
            val button = minOf(52.dp, (maxWidth - 46.dp) / 2)
            // The dial goes above the buttons or between them, wherever it is larger.
            val above = minOf(maxWidth, (maxHeight - words - button) / DIAL_HEIGHT)
            val between = minOf(maxWidth - (button + 8.dp) * 2, (maxHeight - words) / DIAL_HEIGHT)
            val dial = maxOf(above, between)
            val beside = maxHeight - words - 4.dp
            val tall = maxHeight
            val wide = maxWidth
            // One row has room for the name beside the buttons only when it is wide.
            val named = wide >= 220.dp
            when {
                dial >= 104.dp -> {
                    Column {
                        Words(name, Type.title, least = 16.sp)
                        Words(state, Type.body, soft)
                    }
                    Box(
                        Modifier.fillMaxSize()
                            .padding(top = words, bottom = if (above >= between) button else 0.dp),
                        Alignment.Center,
                    ) {
                        Dial(dial, if (e?.state == "off") 0f else at, color, goal, current)
                    }
                    Row(
                        Modifier.fillMaxWidth().align(Alignment.BottomCenter),
                        Arrangement.SpaceBetween,
                    ) {
                        cooler(button)
                        warmer(button)
                    }
                }
                beside >= 36.dp -> {
                    val both = listOfNotNull(state, current).joinToString(" · ")
                    val fits = textWidth(listOf(both), Type.body.copy(fontSize = 14.sp)) <= wide
                    TileWords(name, if (fits) both else current)
                    Goal(
                        goal,
                        minOf(button, beside),
                        Modifier.align(Alignment.BottomCenter),
                        (beside.value * 0.6f).coerceIn(42f, 52f),
                        cooler,
                        warmer,
                    )
                }
                else ->
                    Row(Modifier.fillMaxSize(), verticalAlignment = Alignment.CenterVertically) {
                        if (named) Box(Modifier.weight(1f)) { TileWords(name, current ?: state) }
                        Goal(
                            goal,
                            minOf(button, tall, if (named) (wide / 2 - 46.dp) / 2 else button),
                            Modifier.weight(1f),
                            42f,
                            cooler,
                            warmer,
                        )
                    }
            }
        }
    }
}

/** The target temperature between its two buttons. */
@Composable
private fun Goal(
    goal: String,
    button: Dp,
    modifier: Modifier,
    size: Float,
    cooler: @Composable (Dp) -> Unit,
    warmer: @Composable (Dp) -> Unit,
) =
    Row(modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        cooler(button)
        Words(
            goal,
            type(size.sp, 400, 1f).copy(textAlign = TextAlign.Center),
            modifier = Modifier.weight(1f).padding(horizontal = 4.dp),
            least = 18.sp,
        )
        warmer(button)
    }

/** The height of a dial's open circle, as a share of its width. */
private const val DIAL_HEIGHT = 0.82f

/** A dial filled up to [at], from 0 to 1, around the target temperature. */
@Composable
private fun Dial(width: Dp, at: Float, color: Color, goal: String, current: String?) {
    val track = LocalPalette.current.track
    val line = minOf(14.dp, width * 0.09f)
    Box(Modifier.size(width, width * DIAL_HEIGHT), Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            val stroke = Stroke(line.toPx(), cap = StrokeCap.Round)
            val inset = 12.dp.toPx()
            val side = size.width - 2 * inset
            val from = Offset(inset, inset)
            drawArc(track, 145f, 250f, false, from, Size(side, side), style = stroke)
            if (at > 0f)
                drawArc(color, 145f, 250f * at, false, from, Size(side, side), style = stroke)
        }
        Column(
            Modifier.offset(y = width * (1 - DIAL_HEIGHT) / 2),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            val size = minOf(52f, width.value * 0.27f)
            Words(goal, Type.display.copy(fontSize = size.sp, lineHeight = (size + 2).sp))
            if (current != null)
                Words(current, type(minOf(16f, width.value * 0.1f).coerceAtLeast(12f).sp), soft)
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
        Tile(
            icon = if (art != null) 72.dp else 56.dp,
            badge = {
                if (art != null)
                    Image(
                        art,
                        null,
                        Modifier.size(it).clip(RoundedCornerShape(it * 0.22f)),
                        contentScale = ContentScale.Crop,
                    )
                else Badge(icon("tv", Icons.Rounded.Tv), name, active, p.blue, it)
            },
            control = {
                val size = minOf(it, 56.dp)
                if (active)
                    Badge(
                        if (e?.state == "playing") Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                        "Play or pause",
                        false,
                        p.blue,
                        size,
                    ) {
                        engine.call(w.source, w.entity, "media_play_pause")
                    }
                else
                    Badge(Icons.Rounded.PowerSettingsNew, "Turn on $name", false, p.blue, size) {
                        engine.call(w.source, w.entity, "turn_on")
                    }
            },
        ) {
            TileWords(
                if (active) title ?: name else name,
                if (active) e.attributes.str("media_artist") ?: if (title != null) name else "On"
                else "Off",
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
        Tile(
            badge = {
                Badge(
                    if (done) Icons.Rounded.Check else icon(w.icon, Icons.Rounded.AutoAwesome),
                    name,
                    done,
                    p.good,
                    it,
                )
            },
        ) {
            TileWords(name)
        }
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

/** The times under the bars, every four hours or as often as they fit. */
@Composable
fun RateHours(rates: List<Rate>) =
    Layout(
        {
            rates.chunked(8).forEach { part ->
                Words(part.first().start.clock(), type(14.sp, 500), soft)
            }
        },
        Modifier.fillMaxWidth().height(28.dp),
    ) { labels, constraints ->
        val times = labels.map { it.measure(Constraints()) }
        val width = if (constraints.hasBoundedWidth) constraints.maxWidth else 0
        val height = if (constraints.hasBoundedHeight) constraints.maxHeight else 0
        layout(width, height) {
            if (times.isEmpty()) return@layout
            val slot = width * 8f / rates.size
            val every = ceil((times.maxOf { it.width } + 6.dp.toPx()) / slot).toInt()
            times.forEachIndexed { i, time ->
                val x = (i * slot).roundToInt()
                if (i % every == 0 && x + time.width <= width) time.place(x, height - time.height)
            }
        }
    }

/** The ways to show the price now and the cheapest hours, from the largest. */
private enum class PriceSize(
    val value: TextStyle,
    val unit: TextStyle = Type.title,
    val low: TextStyle = Type.body,
    val beside: Boolean = false,
    val average: Boolean = false,
    /** Everything on one line, without the title. */
    val row: Boolean = false,
) {
    LARGE(Type.display, beside = true, average = true),
    COMPACT(Type.number, beside = true),
    STACKED(Type.number),
    ROW(type(28.sp, 500, 1.05f), Type.body, type(13.sp, 500), row = true),
    SMALL(type(28.sp, 500, 1.05f), Type.body, type(13.sp, 500)),
}

@Composable
private fun RatesWidget(w: WidgetConfig.EnergyRates, modifier: Modifier) {
    val open = LocalOpen.current
    val rates = rememberRates(w)
    Card(modifier, { open(Detail.Rates(w)) }, 24.dp) {
        FirstFit(
            listOf(true to true, true to false, false to false).flatMap { (bars, hours) ->
                PriceSize.entries
                    .filter { !it.row || !bars }
                    .map { size ->
                        {
                            Column(Modifier.fillMaxSize()) {
                                RateNow(w.title, rates, size)
                                if (bars) {
                                    Spacer(Modifier.height(if (size.average) 20.dp else 10.dp))
                                    RateBars(
                                        rates,
                                        null,
                                        Modifier.weight(1f)
                                            .heightIn(
                                                min = if (hours || size.average) 40.dp else 28.dp,
                                            )
                                            .fillMaxWidth(),
                                    )
                                }
                                if (hours) RateHours(rates)
                            }
                        }
                    }
            },
        )
    }
}

@Composable
private fun RateNow(title: String, rates: List<Rate>, size: PriceSize) {
    val good = LocalPalette.current.good
    val cheapest = cheapest(rates)
    val times = cheapest?.let { (start) -> "${start.clock()}–${start.plusSeconds(7200).clock()}" }
    val price: @Composable () -> Unit = {
        Row {
            Words(
                rates.firstOrNull()?.let { amount(it.pence) } ?: "—",
                size.value,
                modifier = Modifier.alignByBaseline(),
            )
            Words(
                "p now",
                size.unit,
                soft,
                Modifier.alignByBaseline().padding(start = 4.dp),
            )
        }
    }
    val low: @Composable () -> Unit = {
        if (times != null)
            Row {
                Words("Low ", size.low, soft)
                Words(times, size.low, good)
            }
    }
    if (size.row)
        return Row(
            Modifier.fillMaxSize(),
            Arrangement.spacedBy(12.dp),
            Alignment.CenterVertically,
        ) {
            price()
            low()
        }
    Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.Top) {
        Column {
            Words(title, Type.title)
            price()
            if (!size.beside) low()
        }
        if (times != null && size.beside)
            Column(Modifier.padding(start = 12.dp), horizontalAlignment = Alignment.End) {
                Words("Cheapest", Type.label, soft)
                Words(times, Type.title, good)
                if (size.average) Words("${amount(cheapest.second)}p average", Type.label, soft)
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
        Words(e.title, type(17.sp, 500), soft, Modifier.padding(start = 12.dp), least = 14.sp)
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
        Words(e.title, type(15.sp, 500), soft, Modifier.padding(start = 8.dp), least = 13.sp)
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
                least = 13.sp,
            )
        }
    }
}

/** The least width of a day in which most words of a title fit on a line. */
private val dayWidth = 124.dp
private val dayGap = 6.dp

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
        BoxWithConstraints(Modifier.fillMaxSize()) {
            val seventh = (maxWidth - dayGap * 6) / 7
            val scrolls = seventh < dayWidth
            // When the days scroll, the last one in view is cut in half to show that there are
            // more.
            val inView = ((maxWidth + dayGap) / (dayWidth + dayGap) - 0.5f).toInt() + 0.5f
            val width = (maxWidth - dayGap * inView.toInt()) / inView
            Row(
                if (scrolls) Modifier.fillMaxHeight().horizontalScroll(rememberScrollState())
                else Modifier.fillMaxSize(),
                Arrangement.spacedBy(dayGap),
            ) {
                for (i in 0L..6L) Box(
                    (if (scrolls) Modifier.width(width) else Modifier.weight(1f)).fillMaxHeight(),
                ) {
                    WeekDay(today.plusDays(i), i == 0L, events.orEmpty(), now)
                    if (i == if (scrolls) 0L else 6L)
                        ChooseCalendars(w, Modifier.align(Alignment.TopEnd).padding(4.dp))
                }
            }
        }
    }
}

@Composable
private fun WeekDay(day: LocalDate, today: Boolean, events: List<CalendarEvent>, now: Instant) {
    val open = LocalOpen.current
    val p = LocalPalette.current
    val start = day.atStartOfDay(zone).toInstant()
    Column(
        Modifier.fillMaxSize()
            .clip(RoundedCornerShape(20.dp))
            .background(if (today) p.raised else Color.Transparent)
            .padding(8.dp),
    ) {
        Words(
            if (today) "Today" else start.show("EEE"),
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
            items(events.filter { it.on(day, zone) }) { e ->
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
                        if (e.start < start) "Until ${e.end.clock()}" else e.start.clock(),
                        type(15.sp, 600),
                        soft,
                    )
                    Words(e.title, type(17.sp, 600, 1.18f), lines = 3)
                }
            }
        }
    }
}

private val QuoteType = type(19.sp, 600)
private val ChangeType = type(16.sp, 600)
private val quoteGap = 14.dp

@Composable
private fun StocksWidget(w: WidgetConfig.Stocks, modifier: Modifier) {
    val open = LocalOpen.current
    val p = LocalPalette.current
    val quotes by LocalEngine.current.source<StockBoard>(w.source).quotes.collectAsState()
    val names = w.symbols.map { it.name ?: quotes[it.symbol]?.name ?: it.symbol }
    val prices =
        w.symbols.map { s -> quotes[s.symbol]?.let { money(it.price, it.currency) } ?: "—" }
    val changes = w.symbols.map { s -> quotes[s.symbol]?.let { percent(it.percent) } ?: "" }
    Card(modifier, padding = 0.dp) {
        BoxWithConstraints(Modifier.fillMaxSize()) {
            val top = edge(20.dp)
            val heading = linesHeight(Type.title) + 8.dp
            val share = (maxHeight - top * 2 - heading) / w.symbols.size.coerceAtLeast(1)
            val small = maxHeight < 230.dp && share < 56.dp
            val row =
                if (small)
                    ((maxHeight - 20.dp) / w.symbols.size.coerceAtLeast(1)).coerceIn(48.dp, 82.dp)
                else share.coerceIn(56.dp, 82.dp)
            val priceWidth = maxOf(84.dp, textWidth(prices, QuoteType))
            val nameWidth = textWidth(names, QuoteType)
            // The space in a row for the name and the chart. A name can shrink to give the chart
            // room, and without room for either the price goes under the name.
            val room = maxWidth - 44.dp - priceWidth - quoteGap
            val stacked = room < minOf(nameWidth * 0.8f, 90.dp)
            // How much a price and its change shrink to share a line.
            val line = textWidth(prices, Type.body) + textWidth(changes, ChangeType)
            val shrink = if (stacked) minOf(1f, (maxWidth - 52.dp) / line) else 1f
            val chart =
                listOf(1f, 0.85f)
                    .map { room - quoteGap - nameWidth * it }
                    .firstOrNull { it >= 32.dp }
                    ?.coerceAtMost(if (maxWidth > 340.dp) 96.dp else 62.dp)
                    ?.takeIf { !stacked }
            LazyColumn(
                Modifier.fillMaxSize(),
                contentPadding =
                    PaddingValues(horizontal = 12.dp, vertical = if (small) 10.dp else top),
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
                itemsIndexed(w.symbols) { i, ref ->
                    val q = quotes[ref.symbol]
                    val color = if ((q?.change ?: 0.0) >= 0) p.good else p.bad
                    val change: @Composable () -> Unit = {
                        if (q != null)
                            Words(
                                changes[i],
                                ChangeType.copy(fontSize = ChangeType.fontSize * shrink),
                                color,
                            )
                    }
                    Row(
                        Modifier.fillMaxWidth()
                            .press { open(Detail.Stock(w.source, ref)) }
                            .padding(horizontal = 10.dp)
                            .height(row),
                        Arrangement.spacedBy(quoteGap),
                        Alignment.CenterVertically,
                    ) {
                        if (stacked)
                            Column {
                                Words(names[i], QuoteType, least = 14.sp)
                                Row(
                                    Modifier.fillMaxWidth(),
                                    Arrangement.spacedBy(6.dp),
                                    Alignment.CenterVertically,
                                ) {
                                    Words(
                                        prices[i],
                                        Type.body.copy(fontSize = Type.body.fontSize * shrink),
                                        modifier = Modifier.weight(1f),
                                    )
                                    change()
                                }
                            }
                        else {
                            Column(Modifier.weight(1f)) {
                                Words(names[i], QuoteType, least = 15.sp)
                                if (!small) Words(ref.symbol, Type.label, soft)
                            }
                            if (q != null && chart != null)
                                LineChart(
                                    q.points,
                                    color,
                                    Modifier.size(chart, 36.dp),
                                    q.reference,
                                    2.dp,
                                    false,
                                    until = q.until,
                                )
                            Column(
                                Modifier.width(priceWidth),
                                horizontalAlignment = Alignment.End,
                            ) {
                                Words(prices[i], QuoteType)
                                change()
                            }
                        }
                    }
                }
            }
        }
    }
}
