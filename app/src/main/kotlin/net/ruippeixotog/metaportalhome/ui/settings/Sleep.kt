package net.ruippeixotog.metaportalhome.ui.settings

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.BiasAlignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import java.util.Locale
import kotlin.math.roundToInt
import net.ruippeixotog.metaportalhome.Eyes
import net.ruippeixotog.metaportalhome.Settings
import net.ruippeixotog.metaportalhome.ui.*

private val delays = listOf(1, 2, 5, 10, 30)

private const val ABOUT_WAKING =
    "The dashboard shows while somebody is within the distance you set. The Portal can take a few " +
        "seconds to recognise a person. The blue dot is where it sees you now. Distances are " +
        "estimates.\n\n" +
        "At night, the dimmed clock stays until you touch it. A locked dashboard still needs its " +
        "PIN.\n\n" +
        "The Portal’s own software finds people with its camera. The dashboard reads only where " +
        "they are, and keeps and sends nothing."

private const val ALLOW =
    "adb shell pm grant net.ruippeixotog.metaportalhome android.permission.READ_LOGS"

/** [idleAfter] is the minutes until the clock, or 0 when it never shows. */
@Composable
internal fun sleepSummary(settings: Settings, idleAfter: Int): Summary {
    val wakes by settings.approach.collectAsState()
    val eyes by LocalSight.current.eyes.collectAsState()
    val after = Summary(if (idleAfter == 0) "Never" else "After $idleAfter min")
    if (idleAfter == 0 || !wakes) return after
    return when (eyes) {
        Eyes.STARTING,
        Eyes.READY -> after
        Eyes.UNSUPPORTED -> Summary("Can’t see people", true)
        Eyes.NO_CAMERA -> Summary("Camera is covered", true)
        Eyes.NOT_ALLOWED,
        Eyes.NEEDS_RESTART,
        Eyes.NO_RECORDS -> Summary("Needs setting up", true)
    }
}

@Composable
internal fun SleepSettings(settings: Settings, idleAfter: Int) {
    val wakes by settings.approach.collectAsState()
    val layouts = LocalEngine.current.config.idle.after
    val minutes = (delays + layouts).filter { it > 0 }.distinct().sorted()
    Group("Show the clock after") {
        Choice(
            minutes.map { "$it min" to it } + ("Never" to 0),
            { it == idleAfter },
            settings::setIdleAfter,
        )
    }
    if (idleAfter == 0) return
    Setting("Wake when somebody comes near", "Uses the Portal’s camera", info = ABOUT_WAKING) {
        Toggle(wakes, "Wake when somebody comes near", settings::setApproach)
    }
    if (wakes) Waking(settings)
}

/** The distance that wakes the dashboard, or the next step before people can be seen. */
@Composable
private fun Waking(settings: Settings) {
    val sight = LocalSight.current
    val eyes by sight.eyes.collectAsState()
    when (eyes) {
        Eyes.STARTING,
        Eyes.READY -> Reach(settings)
        Eyes.UNSUPPORTED ->
            Step(
                "Not available on this device",
                "It needs the people detection that comes with a Portal",
            )
        Eyes.NOT_ALLOWED ->
            Step("Allow it from a computer", "Connect the Portal over USB and run this once:") {
                Words(ALLOW, Type.label.copy(fontFamily = FontFamily.Monospace), lines = 3)
            }
        Eyes.NEEDS_RESTART ->
            Step("Restart the dashboard", "The permission starts to count after a restart") {
                Pill("Restart now", chosen = true, onClick = sight::restart)
            }
        Eyes.NO_CAMERA ->
            Step("Open the camera’s cover", "The camera is off, so nobody can be seen")
        Eyes.NO_RECORDS ->
            Step(
                "Turn on AI logging",
                "Scroll down to “Enable AI logging”, tick it and come back here",
            ) {
                Pill("Open camera settings", chosen = true, onClick = sight::openLogging)
            }
    }
}

@Composable
private fun Step(title: String, note: String, action: @Composable () -> Unit = {}) {
    val p = LocalPalette.current
    Column(
        Modifier.fillMaxWidth()
            .padding(bottom = 26.dp)
            .clip(RoundedCornerShape(24.dp))
            .background(p.raised)
            .padding(22.dp),
        Arrangement.spacedBy(14.dp),
    ) {
        Column {
            Words(title, Type.title, p.bad)
            Words(note, Type.body, lines = 4)
        }
        action()
    }
}

/** The distances at the ends of the slider, in metres. */
private const val NEAREST = 0.5f
private const val FARTHEST = 5f

/** Where a distance is on the slider, from 0 to 1. */
private fun place(metres: Float) = ((metres - NEAREST) / (FARTHEST - NEAREST)).coerceIn(0f, 1f)

/** The distance at a [place] on the slider, to 10 centimetres. */
private fun reachAt(place: Float) =
    ((NEAREST + place * (FARTHEST - NEAREST)) * 10).roundToInt() / 10f

private fun about(metres: Float) = String.format(Locale.UK, "about %.1f m", metres)

/** The slider, with a dot that follows the nearest person. */
@Composable
private fun Reach(settings: Settings) {
    val p = LocalPalette.current
    val sight = LocalSight.current
    val saved by settings.reach.collectAsState()
    val eyes by sight.eyes.collectAsState()
    val metres by sight.distance.collectAsState()
    var dragged by remember { mutableStateOf<Float?>(null) }
    val reach = dragged ?: saved
    val person = metres?.toFloat()
    val within = person != null && person <= reach
    Column(
        Modifier.fillMaxWidth().padding(bottom = 26.dp),
        Arrangement.spacedBy(10.dp),
    ) {
        Row {
            Words("Distance", Type.title, modifier = Modifier.weight(1f))
            Words(about(reach).replaceFirstChar(Char::uppercase), Type.title)
        }
        Box {
            Slider(
                place(saved),
                "Distance",
                SolidColor(p.amber),
                onDrag = { dragged = reachAt(it) },
            ) {
                settings.setReach(reachAt(it))
                dragged = null
            }
            if (person != null) {
                val at by animateFloatAsState(place(person), label = "person")
                Box(
                    Modifier.align(BiasAlignment(at * 2 - 1, 0f))
                        .size(24.dp)
                        .clip(CircleShape)
                        .background(p.blue)
                        .border(3.dp, p.card, CircleShape),
                )
            }
        }
        Row(
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                Modifier.size(12.dp)
                    .clip(CircleShape)
                    .background(if (person != null) p.blue else p.track),
            )
            Words(
                when {
                    eyes == Eyes.STARTING -> "Looking for people"
                    person == null -> "Nobody in sight"
                    within -> "You are ${about(person)} away, near enough to wake it"
                    else -> "You are ${about(person)} away, too far to wake it"
                },
                Type.label,
                if (within) p.good else soft,
            )
        }
    }
}
