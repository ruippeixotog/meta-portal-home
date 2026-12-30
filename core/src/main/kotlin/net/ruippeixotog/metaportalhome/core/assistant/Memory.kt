package net.ruippeixotog.metaportalhome.core.assistant

/** What a person said, and what the assistant answered. */
data class Exchange(val heard: String, val said: String)

/** Keeps the latest exchanges, so that a new conversation can refer to them. */
class Memory(private val now: () -> Long = { System.nanoTime() / 1_000_000 }) {
    private val exchanges = ArrayDeque<Pair<Long, Exchange>>()

    @Synchronized
    fun add(exchange: Exchange) {
        exchanges.addLast(now() to exchange)
    }

    /** The exchanges of the last [minutes], oldest first. Older ones are forgotten. */
    @Synchronized
    fun recent(minutes: Int): List<Exchange> {
        val start = now() - minutes * 60_000L
        exchanges.removeAll { (at, _) -> at <= start }
        return exchanges.map { it.second }
    }
}
