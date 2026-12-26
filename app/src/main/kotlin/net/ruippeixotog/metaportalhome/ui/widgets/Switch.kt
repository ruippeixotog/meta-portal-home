package net.ruippeixotog.metaportalhome.ui.widgets

import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import net.ruippeixotog.metaportalhome.core.*
import net.ruippeixotog.metaportalhome.ui.*

@Composable
internal fun SwitchWidget(w: WidgetConfig.Switch, modifier: Modifier) {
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
internal fun SwitchDetail(d: Detail.Switch) {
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
            BigReading(scrub?.let { amount(it.value) } ?: value, unit)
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
