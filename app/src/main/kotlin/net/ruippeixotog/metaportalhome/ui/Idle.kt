package net.ruippeixotog.metaportalhome.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.time.ZoneId
import net.ruippeixotog.metaportalhome.Engine
import net.ruippeixotog.metaportalhome.core.WidgetConfig
import net.ruippeixotog.metaportalhome.core.sources.CalendarSource

/**
 * The clock shown when nobody is using the dashboard. It moves a little each minute to spare the
 * screen. When [private], it leaves out the next event.
 */
@Composable
internal fun Idle(
    engine: Engine,
    night: Boolean,
    private: Boolean = false,
    wake: () -> Unit,
) {
    val now by rememberNow()
    val weather =
        remember(engine) {
            engine.config.widgets.filterIsInstance<WidgetConfig.Weather>().firstOrNull()
        }
    val calendar =
        remember(engine) {
            engine.config.widgets.filterIsInstance<WidgetConfig.Calendar>().firstOrNull()
                ?: engine.sourcesOf<CalendarSource>().keys.firstOrNull()?.let {
                    WidgetConfig.Calendar(listOf(0, 0), listOf(1, 1), it)
                }
        }
    val step = now.minute % 8
    val ink = if (night) Color(0xFF8C6A45) else Color(0xFFF2F0EA)
    val soft = if (night) Color(0xFF5F4A33) else Color(0xFF9DA7A8)
    CompositionLocalProvider(LocalPalette provides Dark) {
        Box(
            Modifier.fillMaxSize().background(Color.Black).quietPress(wake),
            Alignment.Center,
        ) {
            Column(
                Modifier.offset(((step % 4) * 14 - 21).dp, ((step / 2) * 12 - 18).dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Words(
                    now.toInstant().clock(),
                    type(250.sp, 400, 1f).copy(letterSpacing = (-8).sp),
                    ink,
                )
                Words(now.toInstant().show("EEEE, d MMMM"), type(34.sp), soft)
                if (!night)
                    Row(
                        Modifier.padding(top = 44.dp).heightIn(min = 64.dp),
                        Arrangement.spacedBy(44.dp),
                        Alignment.CenterVertically,
                    ) {
                        weather?.let { w ->
                            weather(w.source)?.now?.let { weather ->
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    WeatherArt(weather.sky, 60.dp, night = weather.night)
                                    Words(
                                        degrees(weather.temperature),
                                        type(34.sp),
                                        ink,
                                        Modifier.padding(start = 14.dp),
                                    )
                                }
                            }
                        }
                        val events = calendar?.takeUnless { private }?.let { calendarEvents(it) }
                        events
                            ?.firstOrNull {
                                !it.allDay &&
                                    it.start > now.toInstant() &&
                                    it.on(now.toLocalDate(), ZoneId.systemDefault())
                            }
                            ?.let {
                                Words(
                                    "${it.start.clock()}  ${it.title}",
                                    type(26.sp),
                                    ink,
                                    Modifier.widthIn(max = 560.dp),
                                )
                            }
                    }
            }
        }
    }
}
