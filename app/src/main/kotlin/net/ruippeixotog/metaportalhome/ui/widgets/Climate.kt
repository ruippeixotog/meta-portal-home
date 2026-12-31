package net.ruippeixotog.metaportalhome.ui.widgets

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull
import net.ruippeixotog.metaportalhome.core.*
import net.ruippeixotog.metaportalhome.core.sources.*
import net.ruippeixotog.metaportalhome.ui.*

@Composable
internal fun climateColor(e: Entity?): Color =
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

internal fun hvacName(mode: String) =
    when (mode) {
        "heat_cool" -> "Heat & cool"
        "fan_only" -> "Fan"
        else -> mode.replace('_', ' ').replaceFirstChar { it.uppercase() }
    }

/**
 * The target temperature as asked for on screen, sent once the presses stop. It is shown until the
 * thermostat reports it, or for a few seconds when it never does.
 */
@Composable
internal fun rememberTarget(source: String, e: Entity?): Pair<Double?, (Int) -> Unit> {
    val engine = LocalEngine.current
    val real by rememberUpdatedState(e?.attributes?.num("temperature"))
    var asked by remember { mutableStateOf<Double?>(null) }
    LaunchedEffect(asked) {
        val value = asked ?: return@LaunchedEffect
        delay(700)
        engine.call(source, e!!.id, "set_temperature", "temperature" to value)
        withTimeoutOrNull(5_000) { snapshotFlow { real }.first { it == value } }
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
internal fun ClimateWidget(w: WidgetConfig.Climate, modifier: Modifier) {
    val open = LocalOpen.current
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
        IconButton(Icons.Rounded.Remove, "Cooler", size = it, look = Look.RAISED) { change(-1) }
    }
    val warmer: @Composable (Dp) -> Unit = {
        IconButton(Icons.Rounded.Add, "Warmer", size = it, look = Look.RAISED) { change(1) }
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
internal fun ClimateDetail(d: Detail.Climate) {
    val engine = LocalEngine.current
    val e = entity(d.source, d.entity) ?: return
    val (target, change) = rememberTarget(d.source, e)
    Column(Modifier.width(620.dp)) {
        Heading(d.name, e.attributes.num("current_temperature")?.let { "Now ${amount(it)}°" })
        Row(
            Modifier.fillMaxWidth().padding(vertical = 12.dp),
            Arrangement.SpaceBetween,
            Alignment.CenterVertically,
        ) {
            IconButton(Icons.Rounded.Remove, "Cooler", size = 84.dp, look = Look.RAISED) {
                change(-1)
            }
            Words(
                target?.let { amount(it) + "°" } ?: "—",
                type(96.sp, 400, 1f),
                climateColor(e).takeIf { e.state != "off" } ?: ink,
            )
            IconButton(Icons.Rounded.Add, "Warmer", size = 84.dp, look = Look.RAISED) { change(1) }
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
        options.forEach { Pill(hvacName(it), chosen = it == chosen) { onChoose(it) } }
    }
}
