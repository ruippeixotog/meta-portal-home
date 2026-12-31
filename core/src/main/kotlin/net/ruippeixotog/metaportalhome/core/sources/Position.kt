package net.ruippeixotog.metaportalhome.core.sources

/** How far into its [length] something had played [at] a system time. All are in milliseconds. */
data class Position(
    val time: Long,
    val length: Long,
    val at: Long = System.currentTimeMillis(),
) {
    /** How far it is by [clock], if it has been [playing] since. */
    fun now(playing: Boolean, clock: Long = System.currentTimeMillis()): Long =
        (if (playing) time + clock - at else time).coerceIn(0, length)

    /** The same place, measured now. */
    fun renewed(playing: Boolean) = movedTo(now(playing))

    /** As it is after moving to another [time] now. */
    fun movedTo(time: Long) = Position(time.coerceIn(0, length), length)
}
