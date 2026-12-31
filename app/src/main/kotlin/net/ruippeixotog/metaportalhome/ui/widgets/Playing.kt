package net.ruippeixotog.metaportalhome.ui.widgets

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.Icon
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import net.ruippeixotog.metaportalhome.core.sources.Position
import net.ruippeixotog.metaportalhome.core.sources.VolumeScale
import net.ruippeixotog.metaportalhome.ui.*

/*
 * What the widgets that play something share.
 */

/** Why the last request to a source failed, by the source's key. */
private val problems = MutableStateFlow<Map<String, String>>(emptyMap())

/** Keeps the [problem] of the last request to a source, or null when it went well. */
internal fun report(source: String, problem: String?) = problems.update {
    if (problem == null) it - source else it + (source to problem)
}

/** What went wrong with the last request to a source, for a few seconds. */
@Composable
internal fun problem(source: String): String? {
    val all by problems.collectAsState()
    val problem = all[source]
    LaunchedEffect(problem) {
        if (problem != null) {
            delay(6_000)
            report(source, null)
        }
    }
    return problem
}

@Composable
internal fun PlayButton(playing: Boolean, size: Dp, onClick: () -> Unit) =
    IconButton(
        if (playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
        if (playing) "Pause" else "Play",
        size = size,
        look = Look.STRONG,
        onClick = onClick,
    )

/** One of the devices to play on, with a [note] when there is something to say about it. */
@Composable
internal fun DeviceRow(
    icon: ImageVector,
    name: String,
    chosen: Boolean,
    tint: Color,
    note: String? = null,
    onClick: () -> Unit,
) {
    val p = LocalPalette.current
    Row(
        Modifier.fillMaxWidth().press(onClick = onClick).heightIn(min = 56.dp),
        Arrangement.spacedBy(14.dp),
        Alignment.CenterVertically,
    ) {
        Icon(icon, null, Modifier.size(24.dp), if (chosen) tint else p.soft)
        Words(name, Type.title, if (chosen) tint else p.ink, Modifier.weight(1f))
        if (note != null) Words(note, Type.label, p.soft)
        if (chosen) Icon(Icons.Rounded.Check, "Chosen", Modifier.size(24.dp), tint)
    }
}

/**
 * The volume of a device, in percent, or nothing when it can't be changed. The buttons move it by
 * one level of its [scale]. [control] names it among the engine's controls.
 */
@Composable
internal fun Volume(
    control: String,
    volume: Int?,
    tint: Color,
    scale: VolumeScale = VolumeScale(),
    set: suspend (Int) -> Unit,
) {
    val engine = LocalEngine.current
    val (shown, ask) = rememberAsked(volume) { engine.actLive(control) { set(it) } }
    if (shown == null) return
    Stepper(
        "Volume",
        shown / 100f,
        tint,
        Step(Icons.Rounded.Remove, "Quieter") { ask { scale.step(it, -1) } },
        Step(Icons.Rounded.Add, "Louder") { ask { scale.step(it, 1) } },
        steps = scale.max,
    ) { share ->
        ask { (share * 100).roundToInt() }
    }
}

/**
 * How far something is, with a way to move through it. The buttons move it by 10 seconds. [control]
 * names it among the engine's controls.
 */
@Composable
internal fun Seek(
    control: String,
    position: Position,
    playing: Boolean,
    tint: Color,
    seek: suspend (Long) -> Unit,
) {
    val engine = LocalEngine.current
    val (asked, ask) = rememberAsked(position) { engine.actLive(control) { seek(it.time) } }
    val shown = asked ?: position
    val time = timeOf(shown, playing)
    var dragged by remember { mutableStateOf<Float?>(null) }
    fun skip(by: Long) = ask { it.movedTo(it.now(playing) + by) }
    val label = dragged?.let { (it * shown.length).toLong() } ?: time
    Stepper(
        "${playTime(label)} of ${playTime(shown.length)}",
        time.toFloat() / shown.length,
        tint,
        Step(Icons.Rounded.Replay10, "Back 10 seconds") { skip(-10_000) },
        Step(Icons.Rounded.Forward10, "Forward 10 seconds") { skip(10_000) },
        onDrag = { dragged = it },
    ) { share ->
        dragged = null
        ask { it.movedTo((share * it.length).toLong()) }
    }
}

private class Step(val icon: ImageVector, val label: String, val onClick: () -> Unit)

/** A slider under its [label], between a button for a step back and one for a step forward. */
@Composable
private fun Stepper(
    label: String,
    value: Float,
    tint: Color,
    back: Step,
    forward: Step,
    steps: Int? = null,
    onDrag: (Float) -> Unit = {},
    onDone: (Float) -> Unit,
) {
    Words(label, Type.label, soft, Modifier.padding(top = 20.dp, bottom = 8.dp))
    Row(
        horizontalArrangement = Arrangement.spacedBy(14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconButton(back.icon, back.label, size = 56.dp, look = Look.RAISED, onClick = back.onClick)
        Slider(
            value,
            label,
            Brush.horizontalGradient(listOf(tint.copy(alpha = 0.55f), tint)),
            Modifier.weight(1f),
            steps = steps,
            onDrag = onDrag,
            onDone = onDone,
        )
        IconButton(
            forward.icon,
            forward.label,
            size = 56.dp,
            look = Look.RAISED,
            onClick = forward.onClick,
        )
    }
}

/** How far a [position] is, kept up to date. */
@Composable
private fun timeOf(position: Position, playing: Boolean): Long =
    key(position, playing) {
        produceState(position.now(playing)) {
                while (playing) {
                    delay(1_000)
                    value = position.now(true)
                }
            }
            .value
    }

/** A thin bar for how far something is. */
@Composable
internal fun Progress(position: Position, playing: Boolean, modifier: Modifier = Modifier) {
    val p = LocalPalette.current
    val time = timeOf(position, playing)
    Box(modifier.fillMaxWidth().height(6.dp).clip(CircleShape).background(p.track)) {
        val share = if (position.length == 0L) 0f else time.toFloat() / position.length
        Box(Modifier.fillMaxWidth(share).fillMaxHeight().background(p.ink))
    }
}

/** A time in something that plays, such as 4:05 or 1:04:05. */
private fun playTime(ms: Long): String {
    val seconds = ms / 1000
    val hours = seconds / 3600
    val rest = "%02d:%02d".format(seconds / 60 % 60, seconds % 60)
    return if (hours > 0) "$hours:$rest" else rest.removePrefix("0")
}
