package net.ruippeixotog.metaportalhome.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.Icon
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.time.LocalDate
import java.time.ZoneId
import kotlin.math.PI
import kotlin.math.sin
import kotlin.random.Random
import kotlinx.coroutines.launch
import net.ruippeixotog.metaportalhome.GeminiKey
import net.ruippeixotog.metaportalhome.Hearing
import net.ruippeixotog.metaportalhome.core.Card
import net.ruippeixotog.metaportalhome.core.Phase
import net.ruippeixotog.metaportalhome.core.Talk

/** The voice assistant's parts that the screen needs. */
class AssistantControls(val hearing: Hearing, val key: GeminiKey, val askPermission: () -> Unit)

val LocalAssistant = staticCompositionLocalOf<AssistantControls> { error("No assistant") }

private val hints =
    listOf(
        "“What’s on tomorrow?”" to "“Will it rain today?”",
        "“Turn off the bedroom light”" to "“How warm is it inside?”",
        "“Is it warm enough for a walk?”" to "“What’s in the news?”",
    )

/** The conversation, over the bottom of the dashboard or of the idle clock. */
@Composable
fun BoxScope.AssistantPanel(talk: Talk?, hearing: Hearing) {
    val p = LocalPalette.current
    val scope = rememberCoroutineScope()
    // Keeps the last words while the panel leaves.
    var last by remember { mutableStateOf(Talk()) }
    LaunchedEffect(talk) { if (talk != null) last = talk }
    AnimatedVisibility(
        talk != null,
        Modifier.align(Alignment.BottomCenter),
        slideInVertically(tween(260)) { it } + fadeIn(tween(200)),
        slideOutVertically(tween(220)) { it } + fadeOut(tween(200)),
    ) {
        val shown = talk ?: last
        val shape = RoundedCornerShape(36.dp)
        Row(
            Modifier.padding(20.dp)
                .widthIn(max = 980.dp)
                .fillMaxWidth()
                .shadow(24.dp, shape)
                .clip(shape)
                .background(p.raised)
                .clickable(remember { MutableInteractionSource() }, null) {}
                .animateContentSize(tween(200))
                .padding(28.dp),
            Arrangement.spacedBy(26.dp),
        ) {
            Box(Modifier.size(64.dp).clip(CircleShape).background(p.card), Alignment.Center) {
                Waves(shown.phase, hearing)
            }
            Column(Modifier.weight(1f).semantics { liveRegion = LiveRegionMode.Polite }) {
                if (shown.heard.isNotBlank())
                    Words(shown.heard, Type.title, soft, Modifier.padding(top = 4.dp), 2)
                when {
                    shown.phase == Phase.FAILED ->
                        Words(
                            shown.problem.orEmpty(),
                            type(26.sp, 500, 1.3f),
                            p.bad,
                            Modifier.padding(top = 6.dp),
                            3,
                        )
                    shown.said.isNotBlank() -> Answer(shown.said)
                    shown.phase == Phase.THINKING ->
                        if (shown.question == null)
                            Words(
                                shown.doing ?: "One moment…",
                                type(26.sp, 500, 1.3f),
                                soft,
                                Modifier.padding(top = 6.dp),
                            )
                    shown.heard.isBlank() -> {
                        val (one, other) = remember { hints[Random.nextInt(hints.size)] }
                        Words("I’m listening", type(30.sp, 600))
                        Words(
                            "Try $one or $other",
                            Type.body,
                            soft,
                            Modifier.padding(top = 6.dp),
                            2,
                        )
                    }
                }
                shown.card?.let { CardRow(it, Modifier.padding(top = 20.dp)) }
                if (shown.question != null) {
                    Words(
                        shown.question.orEmpty(),
                        type(26.sp, 600, 1.3f),
                        modifier = Modifier.padding(top = 14.dp),
                        lines = 2,
                    )
                    Row(Modifier.padding(top = 16.dp), Arrangement.spacedBy(12.dp)) {
                        PanelButton("Yes", true) { hearing.approve(true) }
                        PanelButton("No", false) { hearing.approve(false) }
                    }
                }
                if (shown.undo != null)
                    PanelButton("Undo", false, Modifier.padding(top = 18.dp)) {
                        scope.launch { hearing.undo() }
                    }
                if (shown.undone) Words("Undone", Type.body, soft, Modifier.padding(top = 18.dp))
            }
            Box(
                Modifier.press(depth = 0.88f, onClick = hearing::stop)
                    .size(56.dp)
                    .clip(CircleShape)
                    .background(p.card)
                    .semantics { contentDescription = "Stop" },
                Alignment.Center,
            ) {
                Icon(Icons.Rounded.Close, null, Modifier.size(26.dp), p.ink)
            }
        }
    }
}

/** The answer's text, which follows its own end as it grows. */
@Composable
private fun Answer(text: String) {
    val scroll = rememberScrollState()
    LaunchedEffect(scroll.maxValue) { scroll.animateScrollTo(scroll.maxValue) }
    Box(Modifier.padding(top = 6.dp).heightIn(max = 260.dp).verticalScroll(scroll)) {
        Words(text, type(28.sp, 500, 1.32f), lines = Int.MAX_VALUE)
    }
}

@Composable
private fun PanelButton(
    text: String,
    main: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val p = LocalPalette.current
    Box(
        modifier
            .press(depth = 0.94f, onClick = onClick)
            .clip(CircleShape)
            .background(if (main) p.amber else p.card)
            .heightIn(min = 56.dp)
            .widthIn(min = 120.dp)
            .padding(horizontal = 28.dp),
        Alignment.Center,
    ) {
        Words(text, Type.title, if (main) Color(0xFF15191B) else p.ink)
    }
}

/**
 * Four bars that follow the voice in the room, sway while an answer is spoken, and rest otherwise.
 */
@Composable
private fun Waves(phase: Phase, hearing: Hearing) {
    val p = LocalPalette.current
    val level by hearing.level.collectAsState()
    val loud by
        animateFloatAsState(
            if (phase == Phase.LISTENING) level else 0f,
            tween(110),
            label = "level",
        )
    val time by
        rememberInfiniteTransition(label = "waves")
            .animateFloat(
                0f,
                1f,
                infiniteRepeatable(tween(1_100, easing = LinearEasing), RepeatMode.Restart),
                label = "time",
            )
    val color =
        when (phase) {
            Phase.LISTENING -> p.amber
            Phase.FAILED -> p.bad
            Phase.THINKING -> p.soft
            Phase.SPEAKING -> p.blue
        }
    Canvas(Modifier.size(34.dp)) {
        val gap = size.width / 4
        for (i in 0 until 4) {
            val sway = (sin(2 * PI * (time - i * 0.18)).toFloat() + 1) / 2
            val tall =
                when (phase) {
                    Phase.LISTENING ->
                        0.22f + 0.1f * sway + 0.68f * loud * (if (i == 1 || i == 2) 1f else 0.6f)
                    Phase.THINKING -> 0.2f + 0.2f * sway
                    Phase.SPEAKING -> 0.3f + 0.6f * sway
                    Phase.FAILED -> 0.2f
                } * size.height
            val x = gap * (i + 0.5f)
            drawLine(
                color,
                Offset(x, (size.height - tall) / 2),
                Offset(x, (size.height + tall) / 2),
                5.dp.toPx(),
                StrokeCap.Round,
            )
        }
    }
}

@Composable
private fun CardRow(card: Card, modifier: Modifier) {
    val p = LocalPalette.current
    val zone = ZoneId.systemDefault()
    when (card) {
        is Card.Hours ->
            Row(modifier.fillMaxWidth(), Arrangement.SpaceBetween) {
                card.hours
                    .filterIndexed { i, _ -> i % 2 == 0 }
                    .take(8)
                    .forEach { h ->
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Words(h.time.clock(), Type.label, soft)
                            WeatherArt(h.sky, 42.dp, night = h.night)
                            Words(degrees(h.temperature), Type.title)
                            Words(h.rainChance?.let { "$it%" } ?: " ", Type.label, p.blue)
                        }
                    }
            }
        is Card.Days ->
            Row(modifier.fillMaxWidth(), Arrangement.SpaceBetween) {
                card.days.take(7).forEach { d ->
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Words(d.date.weekday(), Type.label, soft)
                        WeatherArt(d.sky, 42.dp)
                        Words("${degrees(d.high)}  ${degrees(d.low)}", Type.body)
                        Words(d.rainChance?.let { "$it%" } ?: " ", Type.label, p.blue)
                    }
                }
            }
        is Card.Events ->
            Column(modifier, Arrangement.spacedBy(10.dp)) {
                val days = card.events.map { it.start.atZone(zone).toLocalDate() }.distinct().size
                card.events.take(4).forEach { e ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.size(12.dp).clip(CircleShape).background(Color(e.color)))
                        val time = if (e.allDay) "All day" else e.start.clock()
                        val started = e.start.atZone(zone).toLocalDate() < LocalDate.now(zone)
                        Words(
                            if (started) "Now"
                            else if (days > 1) "${e.start.show("EEE d")}  $time" else time,
                            Type.body,
                            soft,
                            Modifier.padding(start = 14.dp).width(if (days > 1) 150.dp else 80.dp),
                        )
                        Words(e.title, Type.body)
                    }
                }
                if (card.events.size > 4)
                    Words("and ${card.events.size - 4} more", Type.label, soft)
            }
        is Card.Prices ->
            Row(modifier.fillMaxWidth(), Arrangement.spacedBy(36.dp)) {
                card.quotes.take(5).forEach { q ->
                    Column {
                        Words(q.symbol, Type.label, soft)
                        Words(money(q.price, q.currency), Type.title)
                        Words(percent(q.percent), Type.label, if (q.change >= 0) p.good else p.bad)
                    }
                }
            }
    }
}
