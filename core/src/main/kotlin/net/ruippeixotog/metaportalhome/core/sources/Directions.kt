package net.ruippeixotog.metaportalhome.core.sources

import java.time.Duration
import java.time.Instant
import kotlinx.coroutines.flow.StateFlow

enum class Transport {
    WALK,
    TUBE,
    OVERGROUND,
    ELIZABETH,
    DLR,
    TRAM,
    TRAIN,
    BUS,
    BOAT,
    CABLE_CAR,
}

/** A line, by its ID at Transport for London, such as `hammersmith-city` or a bus's number. */
data class Line(val id: String, val name: String)

/**
 * A part of a journey, on one [line] or on foot. [stop] is the letter on the bus stop it leaves
 * from. [notices] say what is wrong with the line.
 */
data class Leg(
    val transport: Transport,
    val line: Line?,
    val from: String,
    val to: String,
    val start: Instant,
    val end: Instant,
    val towards: String? = null,
    val stop: String? = null,
    val stops: Int = 0,
    val notices: List<String> = emptyList(),
) {
    val minutes: Long
        get() = Duration.between(start, end).toMinutes()
}

/** One way to get somewhere. The fare is in [pence], where known. */
data class Journey(val legs: List<Leg>, val pence: Int? = null) {
    val start: Instant
        get() = legs.first().start

    val end: Instant
        get() = legs.last().end

    val minutes: Long
        get() = Duration.between(start, end).toMinutes()
}

/** Somewhere to leave from or go to. [code] is how the source knows it. */
data class TripEnd(val name: String, val address: String?, val code: String)

/** When to leave, or when to be there if [arriving]. */
data class TripTime(val at: Instant, val arriving: Boolean)

/** The [journeys] between two places, from the best one. */
data class Directions(val from: TripEnd, val to: TripEnd, val journeys: List<Journey>) {
    /** The best journey that can still be caught. */
    fun next(now: Instant): Journey? = journeys.firstOrNull { it.start >= now }
}

/** The directions can't be given, for a reason fit to show. */
class DirectionsProblem(message: String) : Exception(message)

interface DirectionsSource : Source {
    /** The names of the places it knows, besides [HOME]. */
    val places: Collection<String>

    /** The ways from home to those of the [places] that have been read, leaving now. */
    val ways: StateFlow<Map<String, Directions>>

    /** The places that [text] can mean, which is anything [directions] takes. */
    suspend fun search(text: String): List<TripEnd>

    /**
     * The ways between two places, leaving now unless [time] says otherwise. Each is one of the
     * [places], [HOME], an address, a postcode, the name of a station, or the code of a place that
     * [search] found. Throws a [DirectionsProblem] when there are none.
     */
    suspend fun directions(to: String, from: String = HOME, time: TripTime? = null): Directions

    companion object {
        const val HOME = "Home"
    }
}

/** The best first: those that arrive soonest or, to be there by a time, those that leave last. */
internal fun List<Journey>.bestFirst(time: TripTime?): List<Journey> =
    if (time?.arriving != true) sortedBy { it.end }
    else sortedWith(compareBy<Journey> { it.end > time.at }.thenByDescending { it.start })
