package net.ruippeixotog.metaportalhome.core.sources

import kotlin.math.roundToInt

/** Turns a device's own volume levels, from 0 to [max], into percentages of [max] and back. */
data class VolumeScale(val max: Int = 100) {
    /** Levels above [max], set from elsewhere, count as 100%. */
    fun percent(level: Int): Int = (level.coerceIn(0, max) * 100f / max).roundToInt()

    fun level(percent: Int): Int = (percent.coerceIn(0, 100) * max / 100f).roundToInt()

    /** The percentage some [levels] above or below another. */
    fun step(percent: Int, levels: Int) = percent(level(percent) + levels)
}
