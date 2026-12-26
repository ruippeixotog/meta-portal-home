package net.ruippeixotog.metaportalhome.ui.widgets

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.util.Locale
import kotlin.math.ceil
import kotlin.math.roundToInt
import net.ruippeixotog.metaportalhome.core.*
import net.ruippeixotog.metaportalhome.core.sources.*
import net.ruippeixotog.metaportalhome.ui.*

internal fun rateColor(pence: Double, limits: PriceLimits, p: Palette): Color =
    when (limits.levelOf(pence)) {
        PriceLevel.NEGATIVE -> p.purple
        PriceLevel.LOW -> p.good
        PriceLevel.MEDIUM -> p.amber
        PriceLevel.HIGH -> p.bad
    }

@Composable
internal fun rememberRates(w: WidgetConfig.EnergyRates): List<Rate> {
    val source = LocalEngine.current.sources[w.source]
    val rates =
        if (source is EnergySource) source.rates.collectAsState().value
        else {
            val today = entity(w.source, w.today)
            val tomorrow = entity(w.source, w.tomorrow)
            remember(today, tomorrow) { listOfNotNull(today, tomorrow).flatMap { it.rates() } }
        }
    val now by rememberNow()
    return remember(rates, now) { rates.ahead(now.toInstant()) }
}

@Composable
internal fun RateBars(rates: List<Rate>, limits: PriceLimits, chosen: Rate?, modifier: Modifier) {
    val p = LocalPalette.current
    Canvas(modifier) {
        if (rates.isEmpty()) return@Canvas
        val top = rates.maxOf { it.pence }.coerceAtLeast(1.0)
        val slot = size.width / rates.size
        val bar = slot * 0.68f
        rates.forEachIndexed { i, r ->
            val h = (size.height * (r.pence / top).toFloat()).coerceAtLeast(bar)
            val color = rateColor(r.pence, limits, p)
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
internal fun RateHours(rates: List<Rate>) =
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
internal fun RatesWidget(w: WidgetConfig.EnergyRates, modifier: Modifier) {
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
                                        w.limits,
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
internal fun RatesDetail(d: Detail.Rates) {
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
                r?.let { String.format(Locale.UK, "%.2f", it.pence) } ?: "—",
                Type.display,
                r?.let { x -> rateColor(x.pence, d.widget.limits, p) } ?: ink,
                Modifier.alignByBaseline(),
            )
            Words(" p/kWh", type(24.sp), soft, Modifier.alignByBaseline())
        }
        RateBars(
            rates,
            d.widget.limits,
            chosen,
            Modifier.padding(top = 20.dp).fillMaxWidth().height(270.dp).pointerInput(Unit) {
                followFinger({ x ->
                    if (current.isNotEmpty()) {
                        val i = (x / size.width * current.size).toInt()
                        chosen = current[i.coerceIn(0, current.size - 1)]
                    }
                })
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
