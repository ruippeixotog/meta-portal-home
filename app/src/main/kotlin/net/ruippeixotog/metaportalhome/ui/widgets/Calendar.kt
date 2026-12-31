package net.ruippeixotog.metaportalhome.ui.widgets

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.Icon
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import net.ruippeixotog.metaportalhome.Settings
import net.ruippeixotog.metaportalhome.core.*
import net.ruippeixotog.metaportalhome.core.sources.*
import net.ruippeixotog.metaportalhome.ui.*

private val zone
    get() = ZoneId.systemDefault()

/** When it ends, with the date unless that is on the day of [from]. */
private fun CalendarEvent.ending(from: Instant) =
    if (on(from.atZone(zone).toLocalDate().plusDays(1), zone)) end.show("EEE d MMM, HH:mm")
    else end.clock()

private val CalendarEvent.times
    get() = "${start.clock()} – ${ending(start)}"

@Composable
internal fun CalendarWidget(w: WidgetConfig.Calendar, modifier: Modifier) {
    val events = calendarEvents(w)
    val now by rememberNow()
    val today = now.toLocalDate()
    when (w.view) {
        CalendarView.WEEK -> WeekView(w, events, today, now.toInstant(), modifier)
        CalendarView.AGENDA -> ListView(w, events, 7, today, now.toInstant(), modifier)
        CalendarView.TODAY -> ListView(w, events, 2, today, now.toInstant(), modifier)
    }
}

@Composable
private fun ListView(
    w: WidgetConfig.Calendar,
    events: List<CalendarEvent>?,
    days: Int,
    today: LocalDate,
    now: Instant,
    modifier: Modifier,
) {
    Card(modifier, padding = 0.dp) {
        LazyColumn(
            Modifier.fillMaxSize(),
            contentPadding = PaddingValues(20.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            for (i in 0 until days) {
                val day = today.plusDays(i.toLong())
                // An event over several days is listed once, on the first of them shown.
                val list =
                    events.orEmpty().filter {
                        it.on(day, zone) &&
                            it.end > now &&
                            (i == 0 || !it.on(day.minusDays(1), zone))
                    }
                if (i > 0 && list.isEmpty()) continue
                val title =
                    when (i) {
                        0 -> "Today"
                        1 -> "Tomorrow"
                        else -> day.atStartOfDay(zone).toInstant().show("EEEE d")
                    }
                val (whole, timed) = list.partition { it.allDay }
                item {
                    Row(
                        Modifier.fillMaxWidth()
                            .padding(
                                start = 4.dp,
                                top = if (i == 0) 0.dp else 14.dp,
                                bottom = 4.dp,
                            ),
                        Arrangement.SpaceBetween,
                        Alignment.CenterVertically,
                    ) {
                        Words(title, Type.title)
                        if (i == 0) ChooseCalendars(w)
                    }
                }
                if (whole.isNotEmpty()) item { Column { whole.forEach { AllDayRow(it) } } }
                if (i == 0 && events != null && list.isEmpty())
                    item {
                        Words("Nothing else today", Type.body, soft, Modifier.padding(start = 4.dp))
                    }
                items(timed) { EventRow(it, now) }
            }
        }
    }
}

/** Opens the choice of calendars for one widget. */
@Composable
private fun ChooseCalendars(w: WidgetConfig.Calendar, modifier: Modifier = Modifier) {
    val open = LocalOpen.current
    val key = LocalEngine.current.config.calendarKey(w)
    IconButton(Icons.Rounded.Tune, "Choose calendars", modifier, 36.dp) {
        open(Detail.Calendars(key, w))
    }
}

/** An event without a time, as one quiet line. Its dot sits under the bars of the timed events. */
@Composable
private fun AllDayRow(e: CalendarEvent) {
    val open = LocalOpen.current
    Row(
        Modifier.fillMaxWidth()
            .press { open(Detail.Event(e)) }
            .height(34.dp)
            .padding(horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Dot(e.colors, 9.dp)
        Words(e.title, type(17.sp, 500), soft, Modifier.padding(start = 12.dp), least = 14.sp)
    }
}

/** The same in the week's columns, where every event has a box. */
@Composable
private fun AllDay(e: CalendarEvent, modifier: Modifier = Modifier) {
    val open = LocalOpen.current
    Row(
        modifier
            .press(depth = 0.94f) { open(Detail.Event(e)) }
            .clip(CircleShape)
            .background(LocalPalette.current.raised)
            .height(36.dp)
            .padding(horizontal = 13.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Dot(e.colors, 8.dp)
        Words(e.title, type(15.sp, 500), soft, Modifier.padding(start = 8.dp), least = 13.sp)
    }
}

@Composable
private fun EventRow(e: CalendarEvent, now: Instant) {
    val open = LocalOpen.current
    val p = LocalPalette.current
    val current = e.start <= now
    Row(
        Modifier.fillMaxWidth()
            .press { open(Detail.Event(e)) }
            .clip(Shapes.row)
            .background(
                Brush.linearGradient(
                    *shares(e.colors, if (!current) 0f else if (p.dark) 0.22f else 0.25f),
                ),
            )
            .padding(horizontal = 6.dp, vertical = 9.dp)
            .height(IntrinsicSize.Min),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier.width(5.dp)
                .fillMaxHeight()
                .clip(CircleShape)
                .background(Brush.verticalGradient(*shares(e.colors))),
        )
        Column(Modifier.padding(start = 14.dp)) {
            Words(e.title, type(19.sp, 600))
            Words(
                if (current) "Now, until ${e.ending(now)}" else e.times,
                Type.label,
                soft,
                least = 13.sp,
            )
        }
    }
}

/** The least width of a day in which most words of a title fit on a line. */
private val dayWidth = 124.dp
private val dayGap = 6.dp

@Composable
private fun WeekView(
    w: WidgetConfig.Calendar,
    events: List<CalendarEvent>?,
    today: LocalDate,
    now: Instant,
    modifier: Modifier,
) {
    val open = LocalOpen.current
    val p = LocalPalette.current
    Card(modifier, padding = 12.dp) {
        BoxWithConstraints(Modifier.fillMaxSize()) {
            val seventh = (maxWidth - dayGap * 6) / 7
            val scrolls = seventh < dayWidth
            // When the days scroll, the last one in view is cut in half to show that there are
            // more.
            val inView = ((maxWidth + dayGap) / (dayWidth + dayGap) - 0.5f).toInt() + 0.5f
            val width = (maxWidth - dayGap * inView.toInt()) / inView
            Row(
                if (scrolls) Modifier.fillMaxHeight().horizontalScroll(rememberScrollState())
                else Modifier.fillMaxSize(),
                Arrangement.spacedBy(dayGap),
            ) {
                for (i in 0L..6L) Box(
                    (if (scrolls) Modifier.width(width) else Modifier.weight(1f)).fillMaxHeight(),
                ) {
                    WeekDay(today.plusDays(i), i == 0L, events.orEmpty(), now)
                    if (i == if (scrolls) 0L else 6L)
                        ChooseCalendars(w, Modifier.align(Alignment.TopEnd).padding(4.dp))
                }
            }
        }
    }
}

@Composable
private fun WeekDay(day: LocalDate, today: Boolean, events: List<CalendarEvent>, now: Instant) {
    val open = LocalOpen.current
    val p = LocalPalette.current
    val start = day.atStartOfDay(zone).toInstant()
    Column(
        Modifier.fillMaxSize()
            .clip(Shapes.row)
            .background(if (today) p.raised else Color.Transparent)
            .padding(8.dp),
    ) {
        Words(
            if (today) "Today" else start.show("EEE"),
            Type.label,
            soft,
            Modifier.padding(start = 6.dp, top = 6.dp),
        )
        Words(
            start.show("d"),
            Type.number,
            modifier = Modifier.padding(start = 6.dp, bottom = 12.dp),
        )
        LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            items(events.filter { it.on(day, zone) }) { e ->
                if (e.allDay) return@items AllDay(e, Modifier.fillMaxWidth())
                Column(
                    Modifier.fillMaxWidth()
                        .press { open(Detail.Event(e)) }
                        .graphicsLayer { alpha = if (e.end < now) 0.45f else 1f }
                        .clip(Shapes.small)
                        .background(
                            Brush.linearGradient(*shares(e.colors, if (p.dark) 0.24f else 0.3f)),
                        )
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                ) {
                    Words(
                        if (e.start >= start) e.start.clock()
                        else if (e.on(day.plusDays(1), zone)) "All day"
                        else "Until ${e.end.clock()}",
                        type(15.sp, 600),
                        soft,
                    )
                    Words(e.title, type(17.sp, 600, 1.18f), lines = 3)
                }
            }
        }
    }
}

@Composable
internal fun EventDetail(e: CalendarEvent) {
    val open = LocalOpen.current
    Column(Modifier.width(680.dp).verticalScroll(rememberScrollState())) {
        Heading(
            e.title,
            if (e.allDay) {
                val last = e.end.minusSeconds(3600)
                if (e.start.show("d M") == last.show("d M"))
                    "${e.start.show("EEEE, d MMMM")}, all day"
                else "${e.start.show("EEE d MMM")} – ${last.show("EEE d MMM")}"
            } else "${e.start.show("EEEE, d MMMM")}, ${e.times}",
        )
        e.calendars.forEach {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Dot(listOf(it.color), 14.dp)
                Words(it.name, Type.body, modifier = Modifier.padding(start = 12.dp))
            }
        }
        Spacer(Modifier.height(16.dp))
        val way = e.directions()
        if (way != null) PlaceBlock(way.to) { open(way) } else e.location?.let { Fact("Where", it) }
        e.meeting?.let { Fact("Call", "Google Meet") }
        if (e.guests.isNotEmpty())
            Fact(
                "Guests",
                e.guests.take(8).joinToString(", ") +
                    if (e.guests.size > 8) " and ${e.guests.size - 8} more" else "",
            )
        e.description?.let {
            Words(it, Type.body.copy(lineHeight = 26.sp), soft, Modifier.padding(top = 16.dp), 40)
        }
    }
}

/** Where an event is, with a button to get there. */
@Composable
private fun PlaceBlock(place: String, onDirections: () -> Unit) =
    Row(
        Modifier.fillMaxWidth()
            .padding(bottom = 12.dp)
            .press(depth = 0.985f, onClick = onDirections)
            .clip(Shapes.block)
            .background(LocalPalette.current.raised)
            .padding(start = 20.dp, top = 12.dp, end = 12.dp, bottom = 12.dp),
        Arrangement.spacedBy(14.dp),
        Alignment.CenterVertically,
    ) {
        Icon(Icons.Rounded.Place, "Where", Modifier.size(24.dp), soft)
        Words(place, Type.body, modifier = Modifier.weight(1f), lines = 3)
        Pill("Directions", chosen = true, icon = Icons.Rounded.Directions, onClick = onDirections)
    }

/** The way to an event with a location, to be there by its start, and back after its end. */
@Composable
private fun CalendarEvent.directions(): Detail.Directions? {
    val source = LocalEngine.current.directions ?: return null
    val place = location?.takeUnless { "://" in it } ?: return null
    val now = Instant.now()
    return Detail.Directions(
        source,
        place,
        title,
        TripTime(start, arriving = true).takeIf { !allDay && it.at > now },
        TripTime(end, arriving = false).takeIf { !allDay && it.at > now },
        Detail.Event(this),
    )
}

/** Which calendars one widget shows. */
@Composable
internal fun CalendarsDetail(d: Detail.Calendars, settings: Settings) {
    val engine = LocalEngine.current
    val calendars by engine.source<CalendarSource>(d.widget.source).calendars.collectAsState()
    val picks by settings.calendars.collectAsState()
    val choice = engine.calendarChoice(d.widget, picks)
    Column(Modifier.width(620.dp)) {
        Heading("Calendars", "Shown in this widget, on this device")
        Column(Modifier.heightIn(max = 520.dp).verticalScroll(rememberScrollState())) {
            calendars.forEach { c ->
                val shown = choice.shows(c)
                Row(
                    Modifier.fillMaxWidth().heightIn(min = 64.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Dot(listOf(c.color), 14.dp)
                    Words(
                        c.name,
                        Type.title,
                        if (shown) ink else soft,
                        Modifier.weight(1f).padding(horizontal = 16.dp),
                    )
                    Toggle(shown, "Show ${c.name}") { settings.showCalendar(d.key, c.id, it) }
                }
            }
        }
    }
}
