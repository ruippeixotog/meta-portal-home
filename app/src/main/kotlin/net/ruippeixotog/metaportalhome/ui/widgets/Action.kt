package net.ruippeixotog.metaportalhome.ui.widgets

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import kotlinx.coroutines.delay
import net.ruippeixotog.metaportalhome.core.*
import net.ruippeixotog.metaportalhome.ui.*

@Composable
internal fun ActionWidget(w: WidgetConfig.Action, modifier: Modifier) {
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
