package net.ruippeixotog.metaportalhome.ui.widgets

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.ceil
import net.ruippeixotog.metaportalhome.core.*
import net.ruippeixotog.metaportalhome.core.sources.*
import net.ruippeixotog.metaportalhome.ui.*

@Composable
internal fun readingColor(e: Entity?): Color =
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
internal fun SensorsWidget(w: WidgetConfig.Sensors, modifier: Modifier) {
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
internal fun ReadingDetail(d: Detail.Reading) {
    val e = entity(d.source, d.entity)
    var hours by remember { mutableLongStateOf(24L) }
    var scrub by remember { mutableStateOf<Point?>(null) }
    Column(Modifier.width(820.dp)) {
        val (value, unit) = e?.reading() ?: ("—" to "")
        Heading(
            d.name,
            scrub?.time?.show("EEE d MMM, HH:mm") ?: e?.let { "Changed ${since(it.changed)}" },
        )
        BigReading(scrub?.let { amount(it.value) } ?: value, unit)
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
internal fun BigReading(value: String, unit: String) = Row {
    Words(value, Type.display, modifier = Modifier.alignByBaseline())
    Words(" $unit", type(28.sp), soft, Modifier.alignByBaseline())
}

@Composable
private fun RangePills(options: List<Pair<String, Long>>, chosen: Long, onChoose: (Long) -> Unit) =
    Row(Modifier.padding(top = 18.dp), Arrangement.spacedBy(10.dp)) {
        options.forEach { (label, value) ->
            Pill(label, chosen = value == chosen) { onChoose(value) }
        }
    }
