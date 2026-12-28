package net.ruippeixotog.metaportalhome.core.sight

import kotlin.math.tan

/** A camera whose 16:9 picture spans [angle] degrees from side to side. */
class Lens(private val angle: Double) {
    /** Roughly how many metres away the nearest person is, or null without one. */
    fun nearest(sighting: Sighting): Double? = sighting.people.minOfOrNull(::distance)

    /**
     * The head gives the distance, with the formula of the Portal's own software. Heads differ in
     * size, and look shorter from below or above. The body stands in for a head that is out of the
     * picture, as when somebody has just walked up.
     */
    private fun distance(person: Sighting.Person) =
        if (person.head != null) away(HALF_HEAD, person.head * 9 / 16)
        else away(HALF_BODY, person.body)

    /** How far something is that fills a [share] of the picture's width, given half its size. */
    private fun away(half: Double, share: Double) = half / tan(Math.toRadians(share * angle / 2))

    private companion object {
        /** Half the height of a head, in metres. */
        const val HALF_HEAD = 0.13335
        /** Half the width of a body and its arms, in metres, measured against [HALF_HEAD]. */
        const val HALF_BODY = 0.42
    }
}
