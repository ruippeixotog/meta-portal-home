package net.ruippeixotog.metaportalhome.ui.widgets

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.time.Instant
import kotlin.math.abs
import kotlin.math.roundToInt
import net.ruippeixotog.metaportalhome.core.*
import net.ruippeixotog.metaportalhome.core.sources.*
import net.ruippeixotog.metaportalhome.ui.*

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
internal fun WeatherWidget(w: WidgetConfig.Weather, modifier: Modifier) {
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

@Composable
internal fun WeatherDetail(d: Detail.Weather) {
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
