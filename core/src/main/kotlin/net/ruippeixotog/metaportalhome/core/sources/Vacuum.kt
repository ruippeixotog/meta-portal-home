package net.ruippeixotog.metaportalhome.core.sources

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import net.ruippeixotog.metaportalhome.core.arr
import net.ruippeixotog.metaportalhome.core.num
import net.ruippeixotog.metaportalhome.core.objects
import net.ruippeixotog.metaportalhome.core.str
import net.ruippeixotog.metaportalhome.core.text

/** What a vacuum can do, as Home Assistant numbers it in `supported_features`. */
object VacuumFeature {
    const val PAUSE = 4
    const val STOP = 8
    const val DOCK = 16
    const val START = 8192
    const val CLEAN_AREA = 16384
}

/** A Home Assistant area that a vacuum can clean. [segments] are the vacuum's own IDs for it. */
data class Room(val area: String, val name: String, val segments: Set<String>)

/**
 * A robot vacuum and the [rooms] it can clean one by one. [twice] is the switch that makes it go
 * over everything twice, and [exposed] is whether voice assistants may use it.
 */
data class Vacuum(
    val entity: Entity,
    val rooms: List<Room> = emptyList(),
    val twice: Entity? = null,
    val exposed: Boolean = true,
)

/**
 * Cleans [rooms], or everywhere when there are none. A paused vacuum asked to clean everywhere goes
 * on with what it was doing. Without [twice], the vacuum keeps its present setting.
 */
suspend fun HomeSource.clean(
    vacuum: Vacuum,
    rooms: List<Room> = emptyList(),
    twice: Boolean? = null,
) {
    if (twice != null && vacuum.twice != null)
        call(vacuum.twice.domain, if (twice) "turn_on" else "turn_off", vacuum.twice.id)
    if (rooms.isEmpty()) call("vacuum", "start", vacuum.entity.id)
    else
        call(
            "vacuum",
            "clean_area",
            vacuum.entity.id,
            mapOf("cleaning_area_id" to JsonArray(rooms.map { JsonPrimitive(it.area) })),
        )
}

/** A place on a map, as shares of its width and height. */
data class Spot(val x: Float, val y: Float)

/** One of a vacuum's [segments][Room.segments] on its map, with its name at [label]. */
data class Outline(
    val segment: String,
    val name: String,
    val label: Spot,
    val corners: List<Spot>,
) {
    /** Whether a line from [spot] to the right crosses the edge an odd number of times. */
    operator fun contains(spot: Spot): Boolean =
        corners.indices.count { i ->
            val a = corners[i]
            val b = corners[(i + 1) % corners.size]
            (a.y > spot.y) != (b.y > spot.y) &&
                spot.x < a.x + (spot.y - a.y) / (b.y - a.y) * (b.x - a.x)
        } % 2 == 1
}

/** A map's shape, as its width over its height, and the rooms on it. */
data class FloorPlan(val ratio: Float, val outlines: List<Outline>)

/**
 * The rooms on a vacuum's map, or null when its image doesn't say where they are. The image has to
 * give its `width`, its `height` and its `regions`: the `room_id`, `name`, `point` for the name and
 * `outline` of each, in pixels.
 */
fun Entity.floorPlan(): FloorPlan? {
    val width = attributes.num("width")?.takeIf { it > 0 } ?: return null
    val height = attributes.num("height")?.takeIf { it > 0 } ?: return null
    fun spot(point: JsonArray): Spot? {
        val (x, y) = point.map { it.text()?.toFloatOrNull() }.takeIf { it.size == 2 } ?: return null
        return if (x == null || y == null) null
        else Spot((x / width).toFloat(), (y / height).toFloat())
    }
    fun outline(region: JsonObject): Outline? {
        val corners = region.arr("outline").mapNotNull { (it as? JsonArray)?.let(::spot) }
        return if (corners.size < 3) null
        else
            Outline(
                region.str("room_id") ?: return null,
                region.str("name").orEmpty(),
                spot(region.arr("point")) ?: return null,
                corners,
            )
    }
    val outlines = attributes.objects("regions").mapNotNull(::outline)
    return if (outlines.isEmpty()) null else FloorPlan((width / height).toFloat(), outlines)
}
