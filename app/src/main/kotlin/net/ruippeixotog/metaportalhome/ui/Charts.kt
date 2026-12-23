package net.ruippeixotog.metaportalhome.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.time.Instant
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.temporal.ChronoUnit
import kotlin.math.abs
import net.ruippeixotog.metaportalhome.core.Point

/**
 * Where each moment falls across a chart, from 0 to 1. With [folded], every break takes the same
 * narrow width however long it lasted.
 */
class TimeScale(points: List<Point>, until: Instant? = null, private val folded: Boolean = false) {
    /** The unbroken stretches. */
    val runs: List<List<Point>> = buildList {
        var run = ArrayList<Point>()
        for (q in points) if (q.isBreak) {
            if (run.isNotEmpty()) add(run)
            run = ArrayList()
        } else run.add(q)
        if (run.isNotEmpty()) add(run)
    }
    private val from =
        (if (folded) runs.firstOrNull()?.first() else points.firstOrNull())?.time?.toEpochMilli()
            ?: 0
    private val to =
        maxOf(
            (if (folded) runs.lastOrNull()?.last() else points.lastOrNull())?.time?.toEpochMilli()
                ?: 0,
            until?.toEpochMilli() ?: 0,
        )

    private fun length(run: List<Point>) =
        (run.last().time.toEpochMilli() - run.first().time.toEpochMilli()).toFloat()

    private val used = 1 - FOLD * (runs.size - 1)
    private val total = runs.map(::length).sum().coerceAtLeast(1f)
    /** Where each stretch starts and ends when folded. */
    val spans: List<Pair<Float, Float>> =
        if (!folded) emptyList()
        else
            buildList {
                var x = 0f
                for (run in runs) {
                    val w = length(run) / total * used
                    add(x to x + w)
                    x += w + FOLD
                }
            }

    fun at(time: Instant): Float {
        val t = time.toEpochMilli()
        if (!folded) return (t - from).toFloat() / (to - from).coerceAtLeast(1)
        val i = runs.indexOfLast { it.first().time <= time }.coerceAtLeast(0)
        val (a, b) = spans.getOrNull(i) ?: return 0f
        return a +
            (b - a) *
                ((t - runs[i].first().time.toEpochMilli()) / length(runs[i]).coerceAtLeast(1f))
                    .coerceIn(0f, 1f)
    }

    /** Times to name under the chart. */
    fun marks(): List<Pair<Float, String>> {
        if (runs.isEmpty()) return emptyList()
        if (folded)
            return runs.mapIndexed { i, run ->
                spans[i].let { (it.first + it.second) / 2 } to run.first().time.show("EEE")
            }
        val zone = ZoneId.systemDefault()
        val start = Instant.ofEpochMilli(from).atZone(zone)
        val end = Instant.ofEpochMilli(to).atZone(zone)
        val hours = ChronoUnit.HOURS.between(start, end)
        val day = start.truncatedTo(ChronoUnit.DAYS)
        val month = day.withDayOfMonth(1)
        val (first, format, next) =
            when {
                hours <= 12 -> Mark(day, "HH:mm") { it.plusHours(2) }
                hours <= 30 -> Mark(day, "HH:mm") { it.plusHours(4) }
                hours <= 24 * 8 -> Mark(day, "EEE d") { it.plusDays(1) }
                hours <= 24 * 40 -> Mark(day, "d MMM") { it.plusDays(7) }
                hours <= 24 * 400 -> Mark(month, "MMM") { it.plusMonths(2) }
                else -> Mark(month.withMonth(1), "yyyy") { it.plusYears(1) }
            }
        return generateSequence(first, next)
            .takeWhile { it <= end }
            .map { at(it.toInstant()) to it.toInstant().show(format) }
            .filter { it.first in 0.03f..0.97f }
            .toList()
    }

    private data class Mark(
        val first: ZonedDateTime,
        val format: String,
        val next: (ZonedDateTime) -> ZonedDateTime,
    )

    private companion object {
        const val FOLD = 0.028f
    }
}

/**
 * A line over time, left open where there is no data. [calm] keeps small changes looking small,
 * [band] shades between each point's low and high, and [folded] turns breaks into narrow shaded
 * columns. With [onScrub] a finger along it picks a point, and null when it lifts.
 */
@Composable
fun LineChart(
    points: List<Point>,
    color: Color,
    modifier: Modifier = Modifier,
    baseline: Double? = null,
    stroke: Dp = 2.5.dp,
    fill: Boolean = true,
    calm: Boolean = false,
    band: Boolean = false,
    folded: Boolean = false,
    until: Instant? = null,
    grid: Boolean = false,
    onScrub: ((Point?) -> Unit)? = null,
) {
    val p = LocalPalette.current
    val scale = remember(points, folded, until) { TimeScale(points, until, folded) }
    val solid = remember(scale) { scale.runs.flatten() }
    var finger by remember { mutableStateOf<Point?>(null) }
    val scrub by rememberUpdatedState(onScrub)
    val touch =
        if (onScrub == null) Modifier
        else
            Modifier.pointerInput(scale) {
                awaitEachGesture {
                    fun pick(x: Float) {
                        val near =
                            solid.minByOrNull { abs(scale.at(it.time) - x / size.width) } ?: return
                        finger = near
                        scrub?.invoke(near)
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
                    finger = null
                    scrub?.invoke(null)
                }
            }
    Canvas(modifier.then(touch)) {
        if (solid.size < 2) return@Canvas
        val lowest =
            minOf(solid.minOf { if (band) it.low else it.value }, baseline ?: Double.MAX_VALUE)
        val highest =
            maxOf(solid.maxOf { if (band) it.high else it.value }, baseline ?: -Double.MAX_VALUE)
        val least = if (calm) abs((lowest + highest) / 2) * 0.12 else 0.0
        val slack = ((least - (highest - lowest)) / 2).coerceAtLeast(0.0)
        val low = lowest - slack
        val high = highest + slack
        val pad = stroke.toPx() + 2
        fun y(v: Double) =
            if (high == low) size.height / 2
            else (pad + (1 - (v - low) / (high - low)) * (size.height - 2 * pad)).toFloat()
        fun x(q: Point) = scale.at(q.time) * size.width
        if (grid && !folded)
            scale.marks().forEach { (at, _) ->
                drawLine(
                    p.track.copy(alpha = 0.55f),
                    Offset(at * size.width, 0f),
                    Offset(at * size.width, size.height),
                    1.dp.toPx(),
                )
            }
        scale.spans.zipWithNext { a, b ->
            drawRect(
                p.track.copy(alpha = 0.4f),
                Offset(a.second * size.width, 0f),
                Size((b.first - a.second) * size.width, size.height),
            )
        }
        if (baseline != null)
            drawLine(
                p.track,
                Offset(0f, y(baseline)),
                Offset(size.width, y(baseline)),
                1.5.dp.toPx(),
            )
        for (run in scale.runs) {
            if (run.size == 1) {
                drawCircle(color, stroke.toPx(), Offset(x(run[0]), y(run[0].value)))
                continue
            }
            val line =
                Path().apply {
                    run.forEachIndexed { i, q ->
                        if (i == 0) moveTo(x(q), y(q.value)) else lineTo(x(q), y(q.value))
                    }
                }
            if (band)
                drawPath(
                    Path().apply {
                        run.forEachIndexed { i, q ->
                            if (i == 0) moveTo(x(q), y(q.high)) else lineTo(x(q), y(q.high))
                        }
                        run.asReversed().forEach { lineTo(x(it), y(it.low)) }
                        close()
                    },
                    color.copy(alpha = 0.16f),
                )
            if (fill)
                drawPath(
                    Path().apply {
                        addPath(line)
                        lineTo(x(run.last()), size.height)
                        lineTo(x(run.first()), size.height)
                        close()
                    },
                    Brush.verticalGradient(
                        listOf(
                            color.copy(alpha = if (band) 0.12f else 0.26f),
                            color.copy(alpha = 0f),
                        ),
                    ),
                )
            drawPath(
                line,
                color,
                style = Stroke(stroke.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round),
            )
        }
        finger?.let {
            val at = Offset(x(it), y(it.value))
            drawLine(p.soft, Offset(at.x, 0f), Offset(at.x, size.height), 1.5.dp.toPx())
            drawCircle(p.card, 9.dp.toPx(), at)
            drawCircle(color, 6.dp.toPx(), at)
        }
    }
}

/** A chart to read closely, with times under it. */
@Composable
fun TimeChart(
    points: List<Point>,
    color: Color,
    height: Dp,
    modifier: Modifier = Modifier,
    baseline: Double? = null,
    band: Boolean = false,
    folded: Boolean = false,
    until: Instant? = null,
    onScrub: (Point?) -> Unit,
) =
    Column(modifier) {
        LineChart(
            points,
            color,
            Modifier.fillMaxWidth().height(height),
            baseline,
            3.dp,
            band = band,
            folded = folded,
            until = until,
            grid = true,
            onScrub = onScrub,
        )
        val marks = remember(points, folded, until) { TimeScale(points, until, folded).marks() }
        BoxWithConstraints(Modifier.fillMaxWidth().height(28.dp)) {
            marks.forEach { (at, name) ->
                Box(
                    Modifier.offset(x = maxWidth * at - 45.dp).width(90.dp).fillMaxHeight(),
                    Alignment.BottomCenter,
                ) {
                    Words(name, type(14.sp, 500), soft)
                }
            }
        }
    }
