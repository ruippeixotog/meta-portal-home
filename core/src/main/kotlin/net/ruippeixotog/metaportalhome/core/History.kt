package net.ruippeixotog.metaportalhome.core

import java.time.Duration
import java.time.Instant

/**
 * A value at a moment, or the average around it with the [low] and [high] it moved between. NaN
 * marks a break with no data.
 */
data class Point(
    val time: Instant,
    val value: Double,
    val low: Double = value,
    val high: Double = value,
) {
    val isBreak
        get() = value.isNaN()
}

/**
 * Averages a sensor over equal stretches of time. Home Assistant records only changes, so each
 * value in [changes] holds until the next. A null value is a time when the sensor had none.
 */
fun average(
    changes: List<Pair<Instant, Double?>>,
    from: Instant,
    to: Instant,
    count: Int = 288,
): List<Point> {
    val begin = from.toEpochMilli()
    val step = (to.toEpochMilli() - begin).toDouble() / count
    val times = changes.map { it.first.toEpochMilli().toDouble() }
    var at = 0
    return List(count) { i ->
        val a = begin + i * step
        val b = a + step
        while (at + 1 < times.size && times[at + 1] <= a) at++
        var sum = 0.0
        var held = 0.0
        var low = Double.MAX_VALUE
        var high = -Double.MAX_VALUE
        var k = at
        while (k < times.size && times[k] < b) {
            val span = minOf(b, times.getOrElse(k + 1) { b }) - maxOf(a, times[k])
            val v = changes[k].second
            if (v != null && span > 0) {
                sum += v * span
                held += span
                low = minOf(low, v)
                high = maxOf(high, v)
            }
            k++
        }
        val time = Instant.ofEpochMilli((a + step / 2).toLong())
        if (held > 0) Point(time, sum / held, low, high) else Point(time, Double.NaN)
    }
}

/** Adds a break wherever two points are further apart than [longest]. */
fun List<Point>.withBreaks(longest: Duration): List<Point> = flatMapIndexed { i, p ->
    if (i > 0 && Duration.between(this[i - 1].time, p.time) > longest)
        listOf(Point(this[i - 1].time.plusMillis(1), Double.NaN), p)
    else listOf(p)
}
