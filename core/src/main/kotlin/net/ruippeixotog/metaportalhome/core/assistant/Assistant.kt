package net.ruippeixotog.metaportalhome.core

import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.sqrt
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelChildren
import kotlinx.coroutines.channels.ReceiveChannel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull

enum class Phase {
    LISTENING,
    THINKING,
    SPEAKING,
    FAILED,
}

/**
 * The conversation as the screen shows it. [question] waits for a yes or a no by touch, and [doing]
 * says what is taking a while.
 */
data class Talk(
    val phase: Phase = Phase.LISTENING,
    val heard: String = "",
    val said: String = "",
    val card: Card? = null,
    val question: String? = null,
    val undo: (suspend () -> Unit)? = null,
    val undone: Boolean = false,
    val doing: String? = null,
    val problem: String? = null,
)

/** Where answers are heard. */
interface Voice {
    fun play(pcm: ByteArray)

    /** Drops what has not been heard yet. */
    fun stop()

    /** Waits until everything given to [play] has been heard. */
    suspend fun finish()
}

/** How long a conversation waits, in milliseconds. */
data class Patience(
    val connect: Long = 10_000,
    val speech: Long = 8_000,
    val followUp: Long = 8_000,
    val sentence: Long = 30_000,
    val answer: Long = 20_000,
    val approval: Long = 20_000,
    val problem: Long = 6_000,
    val pause: Long = 1_000,
)

/**
 * Holds one conversation at a time: listens, answers aloud and on the screen, runs tools, and stays
 * a while for a follow-up.
 */
class Assistant(
    private val voice: Voice,
    private val tools: suspend () -> List<Tool>,
    private val phrases: List<String> = emptyList(),
    private val patience: Patience = Patience(),
    private val open: suspend (instructions: String, tools: List<Tool>) -> LiveSession,
) {
    /** Null when there is no conversation. */
    val talk = MutableStateFlow<Talk?>(null)
    private val asking = Mutex()
    @Volatile private var approval: CompletableDeferred<Boolean>? = null

    /** Answers the question on the screen. */
    fun approve(yes: Boolean) {
        approval?.complete(yes)
    }

    suspend fun undo() {
        val undo = talk.value?.undo ?: return
        show { it.copy(undo = null) }
        if (runCatching { undo() }.isSuccess) show { it.copy(undone = true) }
    }

    /**
     * Runs until the conversation is over. [microphone] starts with what was said right before, and
     * is not closed here.
     */
    suspend fun converse(microphone: ReceiveChannel<ByteArray>) {
        talk.value = Talk()
        try {
            val problem = hold(microphone)
            if (problem != null) {
                show { it.copy(phase = Phase.FAILED, problem = problem, question = null) }
                delay(patience.problem)
            }
        } finally {
            voice.stop()
            talk.value = null
        }
    }

    private fun show(change: (Talk) -> Talk) = talk.update { it?.let(change) }

    /** Returns what went wrong, or null after a normal end. */
    private suspend fun hold(microphone: ReceiveChannel<ByteArray>): String? = coroutineScope {
        val given = tools() + endTool
        val session =
            try {
                withTimeoutOrNull(patience.connect) {
                    open(instructions(ZonedDateTime.now(), phrases), given)
                } ?: return@coroutineScope "Gemini can’t be reached"
            } catch (e: LiveProblem) {
                return@coroutineScope e.message
            }
        val known = given + session.tools
        val wake = WakePhrases(phrases)
        val calls = HashMap<String, Job>()
        val ears = Ears()
        var over = false
        try {
            launch {
                for (pcm in microphone) {
                    ears.hear(pcm)
                    session.hear(pcm)
                }
            }

            var since = now()
            var answered = false
            // Set between the end of one turn and the first words of the next.
            var fresh = false
            var dropped = false
            var spoken = ""
            var ending: Job? = null
            fun phase(next: Phase) {
                if (talk.value?.phase != next) {
                    since = now()
                    show { it.copy(phase = next) }
                }
            }
            fun listen() {
                fresh = true
                ears.reset()
                since = now()
                show { it.copy(phase = Phase.LISTENING) }
            }

            while (!over) {
                val event =
                    withTimeoutOrNull(TICK) {
                        session.events.receiveCatching().getOrNull() ?: LiveEvent.Closed(null)
                    }
                when (event) {
                    null,
                    LiveEvent.Ready -> Unit
                    is LiveEvent.Heard -> {
                        dropped = false
                        spoken = if (fresh) event.text else spoken + event.text
                        val heard = wake.without(spoken.trimStart())
                        if (fresh) {
                            fresh = false
                            ending?.cancel()
                            voice.stop()
                            since = now()
                            show { Talk(Phase.LISTENING, heard) }
                        } else show { it.copy(heard = heard) }
                    }
                    is LiveEvent.Said ->
                        if (!dropped) {
                            fresh = false
                            show { it.copy(said = (it.said + event.text).trimStart()) }
                        }
                    is LiveEvent.Sound ->
                        if (!dropped) {
                            fresh = false
                            answered = true
                            voice.play(event.pcm)
                            phase(Phase.SPEAKING)
                        }
                    LiveEvent.Interrupted -> {
                        dropped = true
                        ending?.cancel()
                        voice.stop()
                        listen()
                    }
                    LiveEvent.TurnDone -> {
                        val spoke = talk.value?.phase == Phase.SPEAKING
                        dropped = false
                        if (spoke) {
                            fresh = true
                            ending = launch {
                                voice.finish()
                                listen()
                            }
                        }
                    }
                    is LiveEvent.Call -> {
                        phase(Phase.THINKING)
                        since = now()
                        calls[event.id] = launch {
                            show {
                                it.copy(doing = known.find { t -> t.name == event.name }?.doing)
                            }
                            val result =
                                try {
                                    run(known, event)
                                } finally {
                                    show { it.copy(doing = null) }
                                }
                            show {
                                it.copy(
                                    card = result.card ?: it.card,
                                    undo = result.undo ?: it.undo,
                                    undone = false,
                                )
                            }
                            session.answer(event, result.answer)
                            since = now()
                            if (result.ends) over = true
                        }
                    }
                    is LiveEvent.CallCancelled -> calls.remove(event.id)?.cancel()
                    is LiveEvent.Closed ->
                        return@coroutineScope if (event.problem == null && answered) null
                        else event.problem ?: "Gemini ended the conversation. Try again"
                }
                val state = talk.value ?: break
                when (state.phase) {
                    Phase.LISTENING -> {
                        val quiet = now() - maxOf(since, ears.lastVoice)
                        if (!fresh && state.heard.isNotBlank() && quiet > patience.pause)
                            phase(Phase.THINKING)
                        else if (
                            quiet > (if (answered) patience.followUp else patience.speech) ||
                                now() - since > patience.sentence
                        )
                            over = true
                    }
                    Phase.THINKING ->
                        if (state.question == null && now() - since > patience.answer)
                            return@coroutineScope if (answered) null
                            else "There was no answer. Try again"
                    Phase.SPEAKING,
                    Phase.FAILED -> Unit
                }
            }
            null
        } finally {
            session.close()
            coroutineContext.cancelChildren()
        }
    }

    private suspend fun run(known: List<Tool>, call: LiveEvent.Call): ToolResult {
        val tool = known.find { it.name == call.name } ?: return failure("There is no such tool")
        return try {
            tool.run(call.args, ::ask)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            failure("That didn't work")
        }
    }

    private suspend fun ask(question: String): Boolean = asking.withLock {
        val answer = CompletableDeferred<Boolean>().also { approval = it }
        show { it.copy(question = question) }
        try {
            withTimeoutOrNull(patience.approval) { answer.await() } ?: false
        } finally {
            approval = null
            show { it.copy(question = null) }
        }
    }

    private fun now() = System.nanoTime() / 1_000_000

    /**
     * Notices speech: sound that stays louder than the quietest of late. Knocks and rustles are too
     * short to count.
     */
    private inner class Ears {
        @Volatile
        var lastVoice = 0L
            private set

        private var floor = QUIET
        private val loud = ArrayDeque<Boolean>()

        fun reset() {
            lastVoice = 0
        }

        fun hear(pcm: ByteArray) {
            val level = loudness(pcm)
            floor = if (level < floor) level else floor + (level - floor) * 0.02
            loud.addLast(level > maxOf(floor * 3, QUIET))
            if (loud.size > 6) loud.removeFirst()
            if (loud.count { it } >= 4) lastVoice = now()
        }
    }

    companion object {
        private const val TICK = 200L
        private const val QUIET = 150.0

        /** The mean level of 16-bit sound, from 0 to 32768. */
        fun loudness(pcm: ByteArray): Double {
            var sum = 0.0
            for (i in 0 until pcm.size / 2) {
                val v = (pcm[2 * i].toInt() and 0xFF) or (pcm[2 * i + 1].toInt() shl 8)
                sum += v.toDouble() * v
            }
            return if (pcm.size < 2) 0.0 else sqrt(sum / (pcm.size / 2))
        }

        fun instructions(now: ZonedDateTime, phrases: List<String>) =
            """
            You are the voice assistant of a family's home, on a screen in a shared room. It is ${DateTimeFormatter.ofPattern("EEEE, d MMMM yyyy, HH:mm", Locale.UK).format(now)} in ${now.zone.id}.
            Always answer in the language of the last sentence you heard. If it is spoken differently across countries, speak it as in the country of this time zone, or as the person does.
            They call you with ${phrases.joinToString(" or ") { "\"$it\"" }}, which is left out of what you hear, except when they say it again. It may then sound like another word or a place, so ignore it. If you hear no request, wait for them to go on.
            Your answers are spoken, and also shown as text. Give the answer first, in one or two short sentences, with no lists or symbols. Say more only when asked to.
            After doing something in the house, confirm it in a few words. Never claim that you did something unless a tool said it worked. If a tool fails, say so plainly.
            Use the tools for anything about this home, its calendar, its weather, its shopping list and its stocks. Search the web for news and other facts that change.
            Use get_location when an answer depends on where the home is, and name the place rather than its coordinates. If no tool can play music, say that you can't.
            If a request about the house could mean several devices, ask which one. The screen asks for approval by itself when an action needs it, so don't ask for it too.
        """
                .trimIndent()
    }
}
