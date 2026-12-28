package net.ruippeixotog.metaportalhome.core.sight

/** Decides whether somebody is near: from the first sighting, until they are missing from two. */
class Approach {
    var near = false
        private set

    private var missed = 0

    /** Takes the [distance] of the nearest person, if any, with the [reach] that counts as near. */
    fun see(distance: Double?, reach: Double): Boolean {
        // Somebody who stands right at the limit stays near.
        val limit = if (near) reach * 1.15 else reach
        missed = if (distance != null && distance <= limit) 0 else missed + 1
        near = missed == 0 || near && missed < 2
        return near
    }
}
