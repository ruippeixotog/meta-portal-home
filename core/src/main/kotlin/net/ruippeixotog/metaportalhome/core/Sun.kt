package net.ruippeixotog.metaportalhome.core

import java.time.Instant
import kotlin.math.PI
import kotlin.math.asin
import kotlin.math.cos
import kotlin.math.sin

data class Place(val latitude: Double, val longitude: Double)

/** The sun's height over the horizon in degrees, and whether it is climbing. */
data class Sun(val height: Double, val rising: Boolean) {
    /**
     * The sky is dark enough for a dark screen. An evening turns dark as the sun nears the horizon.
     */
    val dark
        get() = height < if (rising) -1.0 else 2.5

    val up
        get() = height > -0.8

    companion object {
        fun at(time: Instant, place: Place): Sun {
            val now = height(time, place)
            return Sun(now, height(time.plusSeconds(120), place) > now)
        }

        /**
         * The next time the sun comes up, or goes down, to the minute. Null where that does not
         * happen within a day.
         */
        fun next(up: Boolean, from: Instant, place: Place): Instant? =
            (1..1450L)
                .map { from.plusSeconds(it * 60) }
                .zipWithNext()
                .firstOrNull { (a, b) -> at(a, place).up != up && at(b, place).up == up }
                ?.second

        /** Low-precision solar position, good to a few hundredths of a degree. */
        private fun height(time: Instant, place: Place): Double {
            val rad = PI / 180
            val days = time.toEpochMilli() / 86_400_000.0 - 10957.5
            val anomaly = (357.529 + 0.98560028 * days) * rad
            val mean = 280.459 + 0.98564736 * days
            val along = (mean + 1.915 * sin(anomaly) + 0.020 * sin(2 * anomaly)) * rad
            val tilt = (23.439 - 0.00000036 * days) * rad
            val declination = asin(sin(tilt) * sin(along))
            val ascension = kotlin.math.atan2(cos(tilt) * sin(along), cos(along))
            val sidereal = (280.46061837 + 360.98564736629 * days + place.longitude) * rad
            val latitude = place.latitude * rad
            return asin(
                sin(latitude) * sin(declination) +
                    cos(latitude) * cos(declination) * cos(sidereal - ascension),
            ) / rad
        }
    }
}
