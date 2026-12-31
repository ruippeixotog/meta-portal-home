package net.ruippeixotog.metaportalhome.ui.widgets

import android.util.Log
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Place
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Train
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material3.Icon
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import java.io.IOException
import java.time.Instant
import java.time.temporal.ChronoUnit
import java.util.Locale
import kotlinx.coroutines.delay
import net.ruippeixotog.metaportalhome.core.WidgetConfig
import net.ruippeixotog.metaportalhome.core.sources.*
import net.ruippeixotog.metaportalhome.core.sources.DirectionsSource.Companion.HOME
import net.ruippeixotog.metaportalhome.ui.*

private fun duration(minutes: Long) =
    if (minutes < 60) "$minutes min" else "${minutes / 60} h %02d".format(minutes % 60)

private val Journey.length
    get() = duration(minutes)

private val Journey.times
    get() = "${start.clock()} – ${end.clock()}"

private val Journey.timesAndFare
    get() =
        listOfNotNull(times, pence?.let { "£%.2f".format(Locale.UK, it / 100.0) })
            .joinToString("  ·  ")

/** How much of a journey its strip shows, from the most. */
private enum class Strip(val names: Boolean, val walks: Boolean) {
    FULL(true, true),
    LINES(true, false),
    SYMBOLS(false, false),
}

/**
 * The legs of a journey in a row, or in more where they don't fit. An unknown journey leaves its
 * space empty.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun JourneyStrip(journey: Journey?, strip: Strip) {
    if (journey == null) return Spacer(Modifier.height(BADGE_HEIGHT))
    val rides = journey.legs.filter { it.line != null }
    val shown = if (strip.walks || rides.isEmpty()) journey.legs else rides
    val disrupted = journey.legs.any { it.notices.isNotEmpty() }
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        shown.forEachIndexed { i, leg ->
            Row(
                Modifier.height(BADGE_HEIGHT),
                Arrangement.spacedBy(4.dp),
                Alignment.CenterVertically,
            ) {
                LineBadge(leg, named = strip.names)
                if (leg.line == null) Words("${leg.minutes}", Type.label, soft)
                if (i < shown.lastIndex)
                    Icon(Icons.Rounded.ChevronRight, null, Modifier.size(16.dp), soft)
                else if (disrupted) Disrupted()
            }
        }
    }
}

/** Marks a journey, or a part of it, on a line with a problem. */
@Composable
private fun Disrupted() =
    Icon(Icons.Rounded.Warning, "Disrupted", Modifier.size(20.dp), LocalPalette.current.amber)

@Composable
internal fun DirectionsWidget(w: WidgetConfig.Directions, modifier: Modifier) {
    val open = LocalOpen.current
    val source = LocalEngine.current.source<DirectionsSource>(w.source)
    val places = w.shown(source.places)
    val ways by source.ways.collectAsState()
    val now by rememberNow()
    val minute = now.toInstant().truncatedTo(ChronoUnit.MINUTES)
    Card(modifier) {
        BoxWithConstraints {
            // Each place needs its name and its lines, and the search a button.
            val roomy = maxHeight >= 84.dp * places.size + 68.dp
            Column(Modifier.fillMaxSize(), Arrangement.spacedBy(20.dp)) {
                places.forEach { place ->
                    WayTo(
                        place,
                        ways[place]?.next(minute),
                        Modifier.weight(1f).fillMaxWidth().press {
                            open(Detail.Directions(w.source, place, place))
                        },
                    )
                }
                if (roomy)
                    Pill(
                        "Search for a place",
                        Modifier.fillMaxWidth(),
                        icon = Icons.Rounded.Search,
                    ) {
                        open(Detail.PlaceSearch(w.source))
                    }
            }
        }
    }
}

/** How long it takes to get to a [place], and how. */
@Composable
private fun WayTo(place: String, journey: Journey?, modifier: Modifier) {
    val plain: @Composable () -> Unit = {
        Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
            Words(place, Type.title, modifier = Modifier.weight(1f))
            Words(journey?.length ?: "—", Type.title)
        }
    }
    val tall: @Composable (Strip) -> Unit = {
        Column(Modifier.fillMaxSize(), Arrangement.spacedBy(8.dp)) {
            Column {
                Words(place, Type.title)
                Words(journey?.length ?: "—", Type.number)
                Words(journey?.times.orEmpty(), Type.body, soft)
            }
            JourneyStrip(journey, it)
        }
    }
    val low: @Composable (Strip) -> Unit = {
        Column(Modifier.fillMaxSize(), Arrangement.spacedBy(8.dp, Alignment.CenterVertically)) {
            plain()
            JourneyStrip(journey, it)
        }
    }
    val options =
        listOf(tall, low).flatMap { way ->
            Strip.entries.map<Strip, @Composable () -> Unit> { { way(it) } }
        }
    FirstFit(options + plain, modifier)
}

private const val RETRY_MS = 5_000L

/** What [ask] finds, however many tries it takes, or null when there is nothing to find. */
private suspend fun <T> untilFound(onProblem: (String?) -> Unit, ask: suspend () -> T): T? {
    while (true) {
        try {
            return ask()
        } catch (e: DirectionsProblem) {
            onProblem(e.message)
            return null
        } catch (e: IOException) {
            Log.w("Directions", "Trying again", e)
            onProblem("Directions aren’t available right now. Trying again…")
            delay(RETRY_MS)
        }
    }
}

/** A place to type where to go, and the places that can be. */
@Composable
internal fun PlaceSearchDetail(d: Detail.PlaceSearch) {
    val source = LocalEngine.current.source<DirectionsSource>(d.source)
    val open = LocalOpen.current
    val text = rememberTextFieldState(d.text)
    val focus = remember { FocusRequester() }
    val keyboard = LocalFocusManager.current
    var found by remember { mutableStateOf<List<TripEnd>?>(null) }
    var problem by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(Unit) {
        if (d.text.isEmpty()) focus.requestFocus()
        else found = untilFound({ problem = it }) { source.search(d.text) }
    }
    val search = {
        val typed = text.text.trim().toString()
        if (typed.isNotEmpty()) {
            keyboard.clearFocus()
            open(d.copy(text = typed))
        }
    }
    Column(Modifier.width(720.dp)) {
        Heading("Where to?", "Anywhere in London")
        Row(
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Field(
                text,
                KeyboardType.Text,
                Modifier.weight(1f).focusRequester(focus),
                "A place, station, address or postcode",
                search,
            )
            IconButton(
                Icons.Rounded.Search,
                "Search",
                size = 56.dp,
                look = Look.STRONG,
                onClick = search,
            )
        }
        if (d.text.isEmpty()) return@Column
        val places = found
        if (places.isNullOrEmpty())
            Words(
                if (places == null) problem ?: "Searching…"
                else "“${d.text}” wasn’t found in London. Try its address or postcode",
                Type.body,
                soft,
                Modifier.padding(top = 20.dp),
                2,
            )
        else
            Column(
                Modifier.padding(top = 12.dp)
                    .heightIn(max = 460.dp)
                    .verticalScroll(rememberScrollState()),
            ) {
                places.forEach { place ->
                    PlaceRow(place) {
                        open(Detail.Directions(d.source, place.code, place.name, parent = d))
                    }
                }
            }
    }
}

/** A place that was found. Only stations have no address. */
@Composable
private fun PlaceRow(place: TripEnd, onClick: () -> Unit) =
    Row(
        Modifier.fillMaxWidth().press(onClick = onClick).padding(vertical = 12.dp),
        Arrangement.spacedBy(16.dp),
        Alignment.CenterVertically,
    ) {
        val station = place.address == null
        Icon(
            if (station) Icons.Rounded.Train else Icons.Rounded.Place,
            null,
            Modifier.size(26.dp),
            soft,
        )
        Column(Modifier.weight(1f)) {
            Words(place.name, Type.title)
            Words(place.address ?: "Station", Type.body, soft)
        }
        Icon(Icons.Rounded.ChevronRight, null, Modifier.size(24.dp), soft)
    }

/** The ways there and back, with the steps of one of them. */
@Composable
internal fun DirectionsDetail(d: Detail.Directions) {
    val source = LocalEngine.current.source<DirectionsSource>(d.source)
    var back by remember { mutableStateOf(false) }
    val time = if (back) d.leave else d.arrive
    var found by remember { mutableStateOf(if (time == null) source.ways.value[d.to] else null) }
    var problem by remember { mutableStateOf<String?>(null) }
    var chosen by remember { mutableIntStateOf(0) }
    LaunchedEffect(back) {
        problem = null
        untilFound({ problem = it }) {
                if (back) source.directions(HOME, d.to, time)
                else source.directions(d.to, HOME, time)
            }
            ?.let {
                found = it
                chosen = 0
            }
    }
    val place = found?.run { if (back) from else to }
    Column(Modifier.width(980.dp)) {
        Heading(
            d.name,
            listOfNotNull(
                    place?.run { (address ?: name).takeIf { it != d.name } },
                    time?.run {
                        (if (arriving) "Arriving by " else "Leaving at ") +
                            at.show("EEE d MMM, HH:mm")
                    } ?: "Leaving now",
                )
                .joinToString("  ·  "),
        )
        Row(Modifier.padding(bottom = 20.dp), Arrangement.spacedBy(10.dp)) {
            for ((label, way) in listOf("From home" to false, "To home" to true)) Pill(
                label,
                chosen = back == way,
            ) {
                if (back != way) found = null
                back = way
            }
        }
        val directions = found
        // As high while looking for the way, and lower where the screen is.
        val tall = Modifier.weight(1f, fill = false).height(440.dp)
        if (directions == null)
            Box(tall.fillMaxWidth(), Alignment.Center) {
                Words(problem ?: "Finding the way…", Type.body, soft, lines = 3)
            }
        else
            Row(tall, Arrangement.spacedBy(32.dp)) {
                Column(
                    Modifier.width(400.dp).verticalScroll(rememberScrollState()),
                    Arrangement.spacedBy(8.dp),
                ) {
                    directions.journeys.forEachIndexed { i, journey ->
                        JourneyRow(journey, i == chosen) { chosen = i }
                    }
                }
                key(directions, chosen) {
                    Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
                        Steps(directions.journeys[chosen])
                    }
                }
            }
        Words(
            "Powered by TfL Open Data. Places © OpenStreetMap contributors",
            Type.small,
            soft,
            Modifier.padding(top = 18.dp),
        )
    }
}

@Composable
private fun JourneyRow(journey: Journey, chosen: Boolean, onClick: () -> Unit) =
    Column(
        Modifier.fillMaxWidth()
            .press(onClick = onClick)
            .clip(Shapes.row)
            .background(if (chosen) LocalPalette.current.raised else Color.Transparent)
            .padding(16.dp),
        Arrangement.spacedBy(10.dp),
    ) {
        Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
            Words(journey.timesAndFare, Type.body, soft)
            Words(journey.length, Type.title)
        }
        FirstFit(listOf(Strip.FULL, Strip.LINES).map { { JourneyStrip(journey, it) } })
    }

@Composable
private fun Steps(journey: Journey) {
    journey.legs.forEach { leg ->
        Step(leg.start, leg) {
            Words(
                listOfNotNull(leg.from, leg.stop?.let { "Stop $it" }).joinToString("  ·  "),
                Type.title,
                lines = 2,
            )
            if (leg.line == null) {
                Words("Walk ${duration(leg.minutes)}", Type.body, soft)
                return@Step
            }
            Row(
                Modifier.padding(vertical = 4.dp),
                Arrangement.spacedBy(10.dp),
                Alignment.CenterVertically,
            ) {
                LineBadge(leg)
                leg.towards?.let { Words("towards $it", Type.body) }
            }
            Words(leg.ride, Type.body, soft)
            leg.notices.forEach { Notice(it) }
        }
    }
    Step(journey.end, null) { Words(journey.legs.last().to, Type.title, lines = 2) }
}

/** What is wrong with a line, which can be long. A press unfolds it. */
@Composable
private fun Notice(text: String) {
    var open by remember { mutableStateOf(false) }
    Row(
        Modifier.press { open = !open }.padding(top = 8.dp),
        Arrangement.spacedBy(8.dp),
    ) {
        Disrupted()
        Words(text, Type.label, lines = if (open) Int.MAX_VALUE else 2)
    }
}

private val Leg.ride
    get() =
        listOfNotNull(
                if (stops > 0) "$stops ${if (stops == 1) "stop" else "stops"}" else null,
                duration(minutes),
            )
            .joinToString("  ·  ")

/** A point of a journey, and the [leg] that starts there. A walk is dotted. */
@Composable
private fun Step(time: Instant, leg: Leg?, content: @Composable ColumnScope.() -> Unit) =
    Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min)) {
        val soft = soft
        Words(time.clock(), Type.body, soft, Modifier.width(60.dp).padding(top = 1.dp))
        Box(Modifier.width(16.dp).fillMaxHeight(), Alignment.TopCenter) {
            if (leg?.line != null)
                Box(
                    Modifier.padding(top = 5.dp)
                        .width(10.dp)
                        .fillMaxHeight()
                        .lineColor(leg.color, CircleShape),
                )
            else if (leg != null)
                Canvas(Modifier.padding(top = 26.dp).fillMaxHeight()) {
                    drawLine(
                        soft,
                        Offset.Zero,
                        Offset(0f, size.height - 4.dp.toPx()),
                        4.dp.toPx(),
                        StrokeCap.Round,
                        PathEffect.dashPathEffect(floatArrayOf(0.1f, 9.dp.toPx())),
                    )
                }
            if (leg?.line == null)
                Box(Modifier.padding(top = 6.dp).size(14.dp).clip(CircleShape).background(ink))
        }
        Column(
            Modifier.weight(1f).padding(start = 14.dp, bottom = if (leg == null) 0.dp else 22.dp),
            content = content,
        )
    }

/** The best way there, next to a spoken answer. */
@Composable
internal fun DirectionsCard(directions: Directions, modifier: Modifier) {
    val journey = directions.journeys.first()
    Column(modifier.fillMaxWidth(), Arrangement.spacedBy(12.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(18.dp)) {
            Words(journey.length, Type.number, modifier = Modifier.alignByBaseline())
            Words(journey.timesAndFare, Type.body, soft, Modifier.alignByBaseline())
        }
        journey.legs.forEach { leg ->
            Row(
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Words(leg.start.clock(), Type.body, soft, Modifier.width(56.dp))
                LineBadge(leg)
                Words(
                    if (leg.line == null) "Walk ${duration(leg.minutes)} to ${leg.to}"
                    else "${leg.from} to ${leg.to}",
                    Type.body,
                    modifier = Modifier.weight(1f, fill = false),
                )
                if (leg.line != null) Words(leg.ride, Type.label, soft)
                if (leg.notices.isNotEmpty()) Disrupted()
            }
        }
    }
}
