package net.ruippeixotog.metaportalhome.ui.widgets

import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.center
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.toOffset
import java.io.IOException
import kotlinx.coroutines.delay
import net.ruippeixotog.metaportalhome.Engine
import net.ruippeixotog.metaportalhome.core.*
import net.ruippeixotog.metaportalhome.core.sources.*
import net.ruippeixotog.metaportalhome.ui.*

/** Something to ask of a vacuum that has the [feature]. [doing] is shown until it answers. */
private enum class Order(
    val label: String,
    val doing: String,
    val icon: ImageVector,
    val feature: Int,
    val service: String,
) {
    START("Start", "Starting…", Icons.Rounded.PlayArrow, VacuumFeature.START, "start"),
    RESUME("Resume", "Resuming…", Icons.Rounded.PlayArrow, VacuumFeature.START, "start"),
    PAUSE("Pause", "Pausing…", Icons.Rounded.Pause, VacuumFeature.PAUSE, "pause"),
    STOP("Stop", "Stopping…", Icons.Rounded.Stop, VacuumFeature.STOP, "stop"),
    DOCK("Dock", "Sending it back…", Icons.Rounded.Home, VacuumFeature.DOCK, "return_to_base"),
}

/** What makes sense to ask of a vacuum now, with the most likely first. */
private fun Entity.orders(): List<Order> =
    when (state) {
        "unavailable" -> emptyList()
        "docked" -> listOf(Order.START)
        "cleaning" -> listOf(Order.PAUSE, Order.STOP, Order.DOCK)
        "paused" -> listOf(Order.RESUME, Order.STOP, Order.DOCK)
        "returning" -> listOf(Order.START, Order.STOP)
        else -> listOf(Order.START, Order.DOCK)
    }.filter { can(it.feature) }

/** Sends orders to the vacuum [id], one at a time. */
private class Remote(
    private val engine: Engine,
    private val source: String,
    private val id: String,
) {
    /** The order on its way. */
    var sending by mutableStateOf<Order?>(null)
        private set

    /** Why the last order failed. */
    var problem by mutableStateOf<String?>(null)
        private set

    fun forgetProblem() {
        problem = null
    }

    fun send(
        order: Order,
        request: suspend HomeSource.() -> Unit = { call("vacuum", order.service, id) },
    ) {
        if (sending != null) return
        sending = order
        problem = null
        engine.act {
            try {
                engine.source<HomeSource>(source).request()
            } catch (e: IOException) {
                problem = e.message ?: "Home Assistant can’t be reached"
            } finally {
                sending = null
            }
        }
    }
}

@Composable
private fun rememberRemote(w: WidgetConfig.Vacuum): Remote {
    val engine = LocalEngine.current
    val remote = remember(engine, w) { Remote(engine, w.source, w.entity) }
    LaunchedEffect(remote, remote.problem) {
        delay(10_000)
        remote.forgetProblem()
    }
    return remote
}

/** What a vacuum is doing, and its charge. */
@Composable
private fun vacuumStatus(w: WidgetConfig.Vacuum, e: Entity?, sending: Order?): String {
    val charge = entity(w.source, w.battery)?.takeIf { it.available }?.reading()
    val doing =
        sending?.doing
            ?: e.status {
                when (it.state) {
                    "error" -> "Needs help"
                    else -> it.state.replaceFirstChar(Char::uppercase)
                }
            }
    return listOfNotNull(doing, charge?.let { (value, unit) -> value + unit }).joinToString(" · ")
}

@Composable
internal fun VacuumWidget(w: WidgetConfig.Vacuum, modifier: Modifier) {
    val open = LocalOpen.current
    val p = LocalPalette.current
    val e = entity(w.source, w.entity)
    val name = w.name ?: e?.name ?: ""
    val remote = rememberRemote(w)
    Card(modifier, { open(Detail.Vacuum(w)) }) {
        BoxWithConstraints {
            val roomy = maxWidth >= 190.dp && maxHeight >= 100.dp
            val orders = e?.orders().orEmpty().minus(Order.STOP).take(if (roomy) 2 else 1)
            Tile(
                badge = {
                    Badge(
                        icon("vacuum", Icons.Rounded.CleaningServices),
                        name,
                        e?.state == "cleaning",
                        p.amber,
                        it,
                    )
                },
                control = {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        for (order in orders) Badge(
                            order.icon,
                            "${order.label} $name",
                            false,
                            p.amber,
                            it,
                        ) {
                            remote.send(order)
                        }
                    }
                },
            ) {
                TileWords(name, remote.problem ?: vacuumStatus(w, e, remote.sending))
            }
        }
    }
}

/** The vacuum with its rooms, or null until they are read. */
@Composable
private fun rememberVacuum(w: WidgetConfig.Vacuum): Vacuum? {
    val home = home(w.source)
    val status by home.status.collectAsState()
    return produceState<Vacuum?>(null, home, w.entity, status) {
            if (status == Status.ONLINE)
                try {
                    value = home.vacuums().find { it.entity.id == w.entity }
                } catch (_: IOException) {}
        }
        .value
}

/** The rooms picked for the next cleaning, where none stands for the whole home. */
private class Choice {
    var rooms by mutableStateOf(emptyList<Room>())
        private set

    /** The name of the room pressed last, if it can't be picked. */
    var unlinked by mutableStateOf<String?>(null)
        private set

    fun toggle(room: Room) {
        unlinked = null
        rooms = if (room in rooms) rooms - room else rooms + room
    }

    fun refuse(name: String) {
        unlinked = name
    }

    fun clear() {
        unlinked = null
        rooms = emptyList()
    }
}

@Composable
internal fun VacuumDetail(d: Detail.Vacuum) {
    val w = d.widget
    val e = entity(w.source, w.entity) ?: return
    val remote = rememberRemote(w)
    val vacuum = rememberVacuum(w)
    val map = entity(w.source, w.map)
    val picture = rememberPicture(w.source, map?.imagePath())
    val plan = remember(map) { map?.floorPlan() }
    val ratio = plan?.ratio ?: picture?.let { it.width / it.height.toFloat() }
    val orders = e.orders()
    val choosing = vacuum != null && Order.START in orders && e.can(VacuumFeature.CLEAN_AREA)
    val choice = remember { Choice() }
    LaunchedEffect(choosing) { if (!choosing) choice.clear() }
    Column(Modifier.width(if (ratio != null) 860.dp else 560.dp)) {
        Heading(w.name ?: e.name, vacuumStatus(w, e, remote.sending))
        Row(Modifier.height(IntrinsicSize.Max), Arrangement.spacedBy(36.dp)) {
            if (ratio != null)
                Box(Modifier.weight(1f), Alignment.Center) {
                    FloorMap(
                        picture,
                        plan?.outlines.orEmpty(),
                        vacuum?.rooms.orEmpty(),
                        choice.rooms,
                        Modifier.heightIn(max = 480.dp).aspectRatio(ratio),
                    ) { outline, room ->
                        when {
                            !choosing -> {}
                            room != null -> choice.toggle(room)
                            else -> choice.refuse(outline.name)
                        }
                    }
                }
            Column(
                if (ratio != null) Modifier.width(320.dp).fillMaxHeight() else Modifier.weight(1f),
                Arrangement.SpaceBetween,
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(22.dp)) {
                    if (choosing) Target(choice, vacuum.rooms, onMap = plan != null)
                    entity(w.source, vacuum?.twice?.id)?.let { CleanTwice(w.source, it) }
                }
                Column(
                    Modifier.padding(top = 28.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    remote.problem?.let {
                        Words(it, Type.body, LocalPalette.current.bad, lines = 4)
                    }
                    Orders(orders) { order ->
                        val rooms = choice.rooms
                        if (order == Order.START && vacuum != null)
                            remote.send(order) { clean(vacuum, rooms) }
                        else remote.send(order)
                    }
                }
            }
        }
    }
}

/** Where an image entity's picture is. The path changes with the picture. */
private fun Entity.imagePath() = attributes.str("entity_picture")?.let { "$it&state=$state" }

/** What the next cleaning covers. The [rooms] are buttons here unless they are [onMap]. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Target(choice: Choice, rooms: List<Room>, onMap: Boolean) =
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        val chosen = choice.rooms
        Row(
            Modifier.fillMaxWidth().heightIn(min = 48.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Words(
                if (chosen.isEmpty()) "Whole home" else chosen.joinToString { it.name },
                Type.title,
                modifier = Modifier.weight(1f),
                lines = 3,
            )
            if (chosen.isNotEmpty())
                IconButton(Icons.Rounded.Close, "Clean the whole home", onClick = choice::clear)
        }
        val hint =
            when {
                choice.unlinked != null ->
                    "${choice.unlinked} can’t be picked until it is linked to an area in Home Assistant"
                rooms.isEmpty() ->
                    "To pick rooms, link them to areas in the vacuum’s settings in Home Assistant"
                chosen.isEmpty() && onMap -> "Press rooms on the map to clean only those"
                else -> null
            }
        if (hint != null) Words(hint, Type.body, soft, lines = 4)
        if (!onMap)
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                for (room in rooms) Pill(room.name, chosen = room in chosen) { choice.toggle(room) }
            }
    }

@Composable
private fun CleanTwice(source: String, switch: Entity) =
    Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
        Words("Clean twice")
        PowerToggle(source, switch, "clean twice")
    }

/** The first of [orders] across the whole width, and the others side by side below it. */
@Composable
private fun Orders(orders: List<Order>, onPress: (Order) -> Unit) {
    val main = orders.firstOrNull() ?: return
    ActionButton(main.label, Modifier.fillMaxWidth(), main.icon, main = true) { onPress(main) }
    if (orders.size > 1)
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            for (order in orders.drop(1)) ActionButton(
                order.label,
                Modifier.weight(1f),
                order.icon,
            ) {
                onPress(order)
            }
        }
}

private fun polygon(corners: List<Offset>) =
    Path().apply {
        moveTo(corners[0].x, corners[0].y)
        corners.drop(1).forEach { lineTo(it.x, it.y) }
        close()
    }

/** A room as it is on the screen, with its name at [nameAt]. */
private class DrawnRoom(
    val shape: Path,
    val name: TextLayoutResult,
    val nameAt: Offset,
    val lit: Boolean,
)

/**
 * A map with the names of its rooms, and the [chosen] ones lit. [onPress] gets the room under the
 * finger, or null for one that isn't linked to an area.
 */
@Composable
private fun FloorMap(
    picture: ImageBitmap?,
    outlines: List<Outline>,
    rooms: List<Room>,
    chosen: List<Room>,
    modifier: Modifier,
    onPress: (Outline, Room?) -> Unit,
) {
    val p = LocalPalette.current
    val measurer = rememberTextMeasurer()
    val press by rememberUpdatedState(onPress)
    fun roomOf(outline: Outline) = rooms.find { outline.segment in it.segments }
    Box(
        modifier
            .semantics { contentDescription = "Map" }
            .pointerInput(outlines, rooms) {
                detectTapGestures { at ->
                    val spot = Spot(at.x / size.width, at.y / size.height)
                    outlines.find { spot in it }?.let { press(it, roomOf(it)) }
                }
            },
    ) {
        if (picture != null) Picture(picture, Modifier.fillMaxSize(), ContentScale.Fit)
        Spacer(
            Modifier.fillMaxSize().drawWithCache {
                fun Spot.offset() = Offset(x * size.width, y * size.height)
                val drawn = outlines.map { outline ->
                    val room = roomOf(outline)
                    val color = if (room != null) p.ink else p.soft
                    val name = measurer.measure(room?.name ?: outline.name, Type.label.copy(color))
                    DrawnRoom(
                        polygon(outline.corners.map { it.offset() }),
                        name,
                        outline.label.offset() - name.size.center.toOffset(),
                        room != null && room in chosen,
                    )
                }
                val edge = Stroke(3.dp.toPx(), join = StrokeJoin.Round)
                onDrawBehind {
                    for (room in drawn) {
                        if (picture == null) drawPath(room.shape, p.track)
                        if (room.lit) {
                            drawPath(room.shape, p.amber, 0.4f)
                            drawPath(room.shape, p.amber, style = edge)
                        }
                    }
                    for (room in drawn) drawText(room.name, topLeft = room.nameAt)
                }
            },
        )
    }
}
