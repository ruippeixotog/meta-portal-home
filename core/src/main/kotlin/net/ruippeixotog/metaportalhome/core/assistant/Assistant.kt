package net.ruippeixotog.metaportalhome.core.assistant

import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.util.concurrent.ConcurrentSkipListSet
import java.util.concurrent.atomic.AtomicReference
import kotlin.math.sqrt
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelChildren
import kotlinx.coroutines.channels.ReceiveChannel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import net.ruippeixotog.metaportalhome.core.Approval
import net.ruippeixotog.metaportalhome.core.assistant.tools.Ask
import net.ruippeixotog.metaportalhome.core.assistant.tools.Card
import net.ruippeixotog.metaportalhome.core.assistant.tools.Risk
import net.ruippeixotog.metaportalhome.core.assistant.tools.Tool
import net.ruippeixotog.metaportalhome.core.assistant.tools.ToolResult
import net.ruippeixotog.metaportalhome.core.assistant.tools.failure
import net.ruippeixotog.metaportalhome.core.assistant.tools.field
import net.ruippeixotog.metaportalhome.core.assistant.tools.parameters
import net.ruippeixotog.metaportalhome.core.assistant.tools.success
import net.ruippeixotog.metaportalhome.core.flag

internal val endTool =
    Tool(
        "end_conversation",
        "Ends the conversation. Use it, without saying anything, when the person says goodbye, thanks you or asks you to stop.",
    ) { _, _ ->
        success("done", ends = true)
    }

internal val replyTool =
    Tool(
        "reply_to_question",
        "Passes on whether the person approved an action, after a tool had you ask them about it. A no must be passed on as much as a yes. Use it as soon as they answer, before you say anything.",
        parameters(
            "approved" to field("boolean", "Whether they said yes"),
            required = listOf("approved"),
        ),
    ) { _, _ ->
        failure("Nothing is waiting for an answer")
    }

private enum class Way {
    ALOUD,
    TOUCH,
    /** The assistant took their words for an answer, but did not pass it on. */
    LOST,
}

private class Reply(val yes: Boolean, val way: Way)

/** An action that waits for the person's approval, which may have to be [byTouch]. */
private class Question(val call: LiveEvent.Call, val byTouch: Boolean) {
    val reply = CompletableDeferred<Reply>()

    /** Set once the question starts to be spoken. What is heard from then on can be a reply. */
    @Volatile var spoken = false

    /** Set once the question has been spoken, or was interrupted. */
    var over = false

    /** Set once the assistant speaks again after the person did. */
    var responded = false

    /** Set once the assistant was reminded to pass on the answer. */
    var reminded = false

    /** Completes when the person speaks after the question. */
    @Volatile var heard = CompletableDeferred<Unit>()

    /** What the action did, for replies given aloud. */
    val outcome = CompletableDeferred<JsonElement>()
}

/** Why an action can't be asked about now, for the assistant to read. */
private class NotNow(message: String) : Exception(message)

/** An action whose question was answered, and how much the person had said by then. */
private class Settled(val name: String, val args: JsonObject, val words: Int, val at: Long)

enum class Phase {
    LISTENING,
    THINKING,
    SPEAKING,
    /** The answer stays on the screen for a while, and nothing more is heard. */
    RESTING,
    FAILED,
}

/**
 * The conversation as the screen shows it. [question] waits for a yes or a no, aloud or by touch,
 * and [doing] says what is taking a while. Sound from the room is part of the conversation only
 * while it is [attentive].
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
    val attentive: Boolean = true,
)

/** Where answers are heard. */
interface Voice {
    fun play(pcm: ByteArray)

    /** Drops what has not been heard yet. */
    fun stop()

    /** Waits until everything given to [play] has been heard. */
    suspend fun finish()
}

/**
 * How long a conversation waits, in milliseconds. [reply] is for the assistant to take up what was
 * heard after an answer, which may not have been meant for it. [pause] is the quiet after which the
 * person has finished speaking. [echo] is how long the microphone picks up the assistant's own
 * voice when it starts to speak, until the device cancels it out.
 */
data class Patience(
    val connect: Long = 10_000,
    val speech: Long = 8_000,
    val followUp: Long = 5_000,
    val reply: Long = 8_000,
    val sentence: Long = 30_000,
    val answer: Long = 20_000,
    val approval: Long = 20_000,
    val transcript: Long = 2_000,
    val problem: Long = 6_000,
    val pause: Long = GeminiLive.END_OF_SPEECH_MS,
    val echo: Long = 1_500,
)

/**
 * Holds one conversation at a time: listens, answers aloud and on the screen, and runs tools. With
 * [followUps], it listens for a while after each answer. Without, it does so only when it asked
 * something. Any of [stopPhrases] ends the conversation. A new one knows what was said in the last
 * [remember] minutes. [approval] tells how an action on some kinds of device can be approved. Each
 * conversation sounds as [speech] is when it starts.
 */
class Assistant(
    private val voice: Voice,
    private val tools: suspend () -> List<Tool>,
    private val phrases: List<String> = emptyList(),
    stopPhrases: List<String> = emptyList(),
    private val followUps: () -> Boolean = { true },
    private val memory: Memory = Memory(),
    private val remember: Int = 0,
    private val patience: Patience = Patience(),
    private val approval: (kinds: Set<String>) -> Approval = { Approval.TOUCH },
    private val speech: () -> Speech,
    private val open: suspend (instructions: String, tools: List<Tool>, Speech) -> LiveSession,
) {
    /** Null when there is no conversation. */
    val talk = MutableStateFlow<Talk?>(null)
    private val waiting = AtomicReference<Question?>(null)
    private val stops = StopPhrases(stopPhrases)

    /** Answers the question on the screen. */
    fun approve(yes: Boolean) {
        waiting.get()?.reply?.complete(Reply(yes, Way.TOUCH))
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
            keep()
            talk.value = null
        }
    }

    /** Remembers the exchange on the screen. */
    private fun keep() {
        val (heard, said) = talk.value?.let { it.heard to it.said } ?: return
        if (heard.isNotBlank() && said.isNotBlank()) memory.add(Exchange(heard, said))
    }

    private fun show(change: (Talk) -> Talk) = talk.update { it?.let(change) }

    /** Returns what went wrong, or null after a normal end. */
    private suspend fun hold(microphone: ReceiveChannel<ByteArray>): String? = coroutineScope {
        val given = tools() + endTool + replyTool
        val speech = speech()
        val session =
            try {
                withTimeoutOrNull(patience.connect) {
                    open(
                        instructions(
                            ZonedDateTime.now(),
                            phrases,
                            speech.accent,
                            memory.recent(remember),
                        ),
                        given,
                        speech,
                    )
                } ?: return@coroutineScope GeminiLive.UNREACHABLE
            } catch (e: LiveProblem) {
                return@coroutineScope e.message
            }
        try {
            Conversation(session, given + session.tools, this).run(microphone)
        } finally {
            session.close()
            coroutineContext.cancelChildren()
        }
    }

    private inner class Conversation(
        private val session: LiveSession,
        private val known: List<Tool>,
        private val scope: CoroutineScope,
    ) {
        private val wake = WakePhrases(phrases)
        private val ears = Ears()
        private val calls = HashMap<String, Job>()

        /** When the present phase began. */
        private var since = now()
        private var answered = false

        /** When the assistant last started to speak. */
        @Volatile private var voiced = 0L

        /** Set between the end of one turn and the assistant taking up what it hears next. */
        private var fresh = false

        /** Set while the assistant waits for an answer to something it asked. */
        private var asking = false

        /** Set from an interruption until the interrupted turn is over. */
        private var dropped = false

        /** What the person has said in this turn. */
        private var spoken = ""

        /** Set when the next words start another sentence than those in [spoken]. */
        private var paused = false

        /** Set when the next words of the answer don't continue the last ones. */
        private var apart = false

        /** How many times words of the person came. */
        @Volatile private var words = 0
        @Volatile private var settled: Settled? = null

        /** Tools for risky actions to ask about once the present question is answered. */
        private val later = ConcurrentSkipListSet<String>()

        /** What to say of the last action, when another one is asked about right after. */
        @Volatile private var unsaid: String? = null

        /** Waits for the answer to be heard before listening again. */
        private var ending: Job? = null
        private var over = false

        /** Returns what went wrong, or null after a normal end. */
        suspend fun run(microphone: ReceiveChannel<ByteArray>): String? {
            scope.launch {
                for (pcm in microphone) {
                    val attentive = talk.value?.attentive == true && !echoing()
                    if (attentive) ears.hear(pcm)
                    // Silence lets Gemini notice the end of a sentence that was cut short.
                    session.hear(if (attentive) pcm else ByteArray(pcm.size))
                }
            }
            while (!over) {
                val event =
                    withTimeoutOrNull(TICK) {
                        session.events.receiveCatching().getOrNull() ?: LiveEvent.Closed(null)
                    }
                if (event is LiveEvent.Closed) {
                    return event.problem ?: GeminiLive.ENDED.takeUnless { answered }
                }
                if (event != null) handle(event)

                val state = talk.value ?: return null
                val waited = now() - since
                val quiet = now() - maxOf(since, ears.lastVoice)
                val still = quiet > patience.pause
                val responding = state.phase == Phase.SPEAKING && !fresh
                if (!asking && (still || responding) && stops.match(request())) return null
                if (still) paused = true
                if (state.phase == Phase.LISTENING || state.phase == Phase.RESTING) {
                    val patient =
                        when {
                            state.question != null -> patience.approval
                            asking || !answered -> patience.speech
                            else -> patience.followUp
                        }
                    if (!fresh && state.heard.isNotBlank() && still) phase(Phase.THINKING)
                    else if (waited > patient && still) {
                        if (ears.lastVoice == 0L || quiet > patience.reply) return null
                        show { it.copy(phase = Phase.RESTING, attentive = false) }
                    } else if (waited > patience.sentence) return null
                } else if (state.phase == Phase.THINKING) {
                    if (state.question != null) {
                        if (waited > patience.approval) return null
                    } else if (waited > patience.answer)
                        return "There was no answer. Try again".takeUnless { answered }
                }
            }
            return null
        }

        /** Whether the microphone may be hearing the assistant itself. */
        private fun echoing() =
            talk.value?.phase != Phase.LISTENING && now() - voiced < patience.echo

        private fun handle(event: LiveEvent) {
            when (event) {
                is LiveEvent.Heard -> heard(event.text)
                is LiveEvent.Said ->
                    if (!dropped) {
                        begin()
                        // The question on the screen stands for the words that ask it.
                        if (waiting.get()?.over != false) say(event.text)
                    }
                is LiveEvent.Sound ->
                    if (!dropped) {
                        begin()
                        answered = true
                        waiting.get()?.let {
                            it.spoken = true
                            if (it.over && it.heard.isCompleted) it.responded = true
                        }
                        voice.play(event.pcm)
                        phase(Phase.SPEAKING)
                        show { it.copy(attentive = followUps() || it.question != null) }
                    }
                LiveEvent.Interrupted -> {
                    dropped = true
                    waiting.get()?.let { it.over = it.spoken }
                    hush()
                    listen()
                }
                LiveEvent.TurnDone -> {
                    dropped = false
                    apart = true
                    waiting.get()?.let(::settle)
                    if (talk.value?.phase == Phase.SPEAKING) {
                        next()
                        ending = scope.launch {
                            voice.finish()
                            listen()
                        }
                    }
                }
                is LiveEvent.Call -> call(event)
                is LiveEvent.CallCancelled -> calls.remove(event.id)?.cancel()
                LiveEvent.Ready,
                is LiveEvent.Closed -> Unit
            }
        }

        private fun say(text: String) {
            val space = if (apart) " " else ""
            apart = false
            show { it.copy(said = "${it.said}$space$text".replace("  ", " ").trimStart()) }
        }

        /**
         * Goes over a [question] at the end of a turn. When the assistant has responded to the
         * person without passing on an answer or asking again, it is reminded once. After that, the
         * action is not approved.
         */
        private fun settle(question: Question) {
            question.over = question.spoken
            if (!question.responded) return
            question.responded = false
            if (talk.value?.said.orEmpty().any { it in QUESTION_MARKS })
                question.heard = CompletableDeferred()
            else if (!question.reminded) {
                question.reminded = true
                session.tell(
                    "(If they have just said yes or no, pass it on with ${replyTool.name}. If not, ask them again, in a few words.)",
                )
            } else question.reply.complete(Reply(false, Way.LOST))
        }

        private fun heard(text: String) {
            dropped = false
            words++
            waiting.get()?.takeIf { it.spoken && text.isNotBlank() }?.heard?.complete(Unit)
            spoken = if (fresh && paused) text else spoken + text
            paused = false
            // Later on, the words may be meant for somebody else in the room.
            if (!answered || waiting.get() != null) begin()
            if (!fresh) show { it.copy(heard = request()) }
        }

        /** [spoken] as the screen shows it, without the wake phrase. */
        private fun request() = wake.without(spoken.trimStart())

        /** Puts what the person said in place of the last exchange, once it is taken up. */
        private fun begin() {
            if (!fresh) return
            fresh = false
            ending?.cancel()
            if (spoken.isBlank()) return
            hush()
            keep()
            since = now()
            show { Talk(Phase.LISTENING, request(), question = it.question) }
        }

        /** Gets ready for what the person says after a turn. */
        private fun next() {
            fresh = true
            spoken = ""
            asking =
                waiting.get() != null ||
                    talk.value?.said.orEmpty().trimEnd().lastOrNull()?.let {
                        it in QUESTION_MARKS
                    } == true
        }

        private fun call(call: LiveEvent.Call) {
            if (call.name != endTool.name && spoken.isNotBlank()) begin()
            phase(Phase.THINKING)
            since = now()
            apart = true
            calls[call.id] = scope.launch {
                val tool = known.find { it.name == call.name }
                show { it.copy(doing = tool?.doing) }
                var asked: Question? = null
                val result =
                    try {
                        if (tool == replyTool) ToolResult(reply(call.args.flag("approved")))
                        else
                            perform(tool, call.args) { risk ->
                                ask(call, risk) { asked = it }
                            }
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
                val question = asked
                val reply = question?.reply?.await()
                when (reply?.way) {
                    null -> session.answer(call, result.answer)
                    Way.LOST -> return@launch
                    Way.ALOUD -> question.outcome.complete(outcome(result.answer, reply.yes))
                    Way.TOUCH ->
                        session.tell(
                            "(They have pressed ${if (reply.yes) "Yes" else "No"} on the screen, which is dealt with. Don't use ${replyTool.name}, or mention the screen.) ${outcome(result.answer, reply.yes)}",
                        )
                }
                since = now()
                if (result.ends) over = true
            }
        }

        /** What came of a question, and what the assistant should say. */
        private fun outcome(result: JsonElement, yes: Boolean): JsonElement {
            val next = later.pollFirst()
            if (next != null) unsaid = if (yes) "Done" else "Okay"
            val then =
                when {
                    next != null ->
                        "Use $next now, before you say anything, as they asked for it too"
                    yes ->
                        "Say only \"Done\", or as much in their language. If it failed, say so plainly instead"
                    else -> "Say only a word, such as \"Okay\""
                }
            return JsonObject(
                (result as? JsonObject ?: buildJsonObject { put("result", result) }) +
                    ("next" to JsonPrimitive(then)),
            )
        }

        private fun howToAsk(byTouch: Boolean): String {
            val first =
                unsaid?.let { "Start with \"$it.\", about the other action. Then ask" } ?: "Ask"
            unsaid = null
            val how =
                if (byTouch)
                    "as in \"Shall I open the garage? Press Yes on the screen.\" Always tell them to press, as only that can approve it. If they say no, use ${replyTool.name} before you say anything"
                else
                    "as in \"Shall I open the garage?\" As soon as they say yes or no, use ${replyTool.name} before you say anything. If they say something else, respond and ask again"
            return "$first whether to do this action, in the language they spoke, with one short and complete question and nothing else, $how"
        }

        /** Throws [NotNow] when an action was asked about already, or has to wait its turn. */
        private fun checkTurn(call: LiveEvent.Call) {
            fun same(name: String, args: JsonObject) = name == call.name && args == call.args
            settled?.let {
                if (same(it.name, it.args) && (it.words == words || now() - it.at < REPEAT))
                    throw NotNow("They have answered this already, and it is dealt with")
            }
            val present = waiting.get()?.call ?: return
            if (same(present.name, present.args))
                throw NotNow("You are asking them this already. Use ${replyTool.name}")
            later += call.name
            throw NotNow(
                "This has to wait until they answer about the other action. Don't mention it, or that it waits. You will be told when to use it again",
            )
        }

        /**
         * Has the assistant ask aloud what the screen asks too, and waits for either answer. [call]
         * is answered at once, since the assistant doesn't speak while it waits for a tool.
         */
        private suspend fun ask(
            call: LiveEvent.Call,
            risk: Risk,
            asked: (Question) -> Unit,
        ): Boolean {
            checkTurn(call)
            val byTouch = approval(risk.kinds) == Approval.TOUCH
            val question = Question(call, byTouch)
            while (!waiting.compareAndSet(null, question)) checkTurn(call)
            asked(question)
            asking = true
            val reply =
                try {
                    show {
                        it.copy(
                            question = risk.question,
                            said = "",
                            doing = null,
                            attentive = true,
                        )
                    }
                    session.answer(
                        call,
                        buildJsonObject {
                            put("status", "Nothing is done yet")
                            put("action", risk.question.removeSuffix("?"))
                            put("next", howToAsk(byTouch))
                        },
                    )
                    question.reply.await().also {
                        settled = Settled(call.name, call.args, words, now())
                    }
                } finally {
                    waiting.set(null)
                    show { it.copy(question = null) }
                }
            if (reply.way == Way.LOST) return false
            if (reply.way == Way.TOUCH) {
                // The rest of a question that was answered by touch should not be heard.
                if (talk.value?.phase == Phase.SPEAKING && !fresh) dropped = true
                hush()
                show { it.copy(said = "") }
            }
            phase(Phase.THINKING)
            since = now()
            return reply.yes
        }

        /** Gives a spoken answer to the question that is waiting, and returns what came of it. */
        private suspend fun reply(yes: Boolean): JsonElement {
            val question =
                waiting.get()
                    ?: return failure(
                            if (settled?.words == words)
                                "They have answered already, and it is dealt with. Just tell them the outcome"
                            else
                                "Nothing is waiting for an answer. If they still want something done, use its tool again",
                        )
                        .answer
            if (yes && question.byTouch) {
                question.heard = CompletableDeferred()
                return failure(
                        "Saying yes isn't enough for this one. Say only something like \"You'll have to press Yes on the screen for this one\"",
                    )
                    .answer
            }
            // The words can arrive after the assistant has acted on them.
            if (yes && withTimeoutOrNull(patience.transcript) { question.heard.await() } == null)
                return failure("They haven't answered yet. Ask them, and wait for their answer")
                    .answer
            if (!question.reply.complete(Reply(yes, Way.ALOUD)))
                return failure("They answered on the screen instead").answer
            return question.outcome.await()
        }

        private fun phase(next: Phase) {
            if (talk.value?.phase == next) return
            since = now()
            if (next == Phase.SPEAKING) voiced = since
            show { it.copy(phase = next) }
        }

        /** Waits for the person, or lets the answer rest when nothing more should be heard. */
        private fun listen() {
            if (!fresh) next()
            ears.reset()
            since = now()
            val attentive = followUps() || asking || !answered
            show {
                it.copy(
                    phase = if (attentive) Phase.LISTENING else Phase.RESTING,
                    attentive = attentive,
                )
            }
        }

        /** Stops the answer that is being spoken. */
        private fun hush() {
            ending?.cancel()
            voice.stop()
        }
    }

    private suspend fun perform(tool: Tool?, args: JsonObject, ask: Ask): ToolResult =
        if (tool == null) failure("There is no such tool")
        else
            try {
                tool.run(args, ask)
            } catch (e: CancellationException) {
                throw e
            } catch (e: NotNow) {
                failure(e.message.orEmpty())
            } catch (_: Exception) {
                failure("That didn't work")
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
        /** How soon the same action is taken for a repeated call, in milliseconds. */
        private const val REPEAT = 3_000L
        private const val QUIET = 150.0
        private const val QUESTION_MARKS = "?？؟"

        /** The mean level of 16-bit sound, from 0 to 32768. */
        fun loudness(pcm: ByteArray): Double {
            var sum = 0.0
            for (i in 0 until pcm.size / 2) {
                val v = (pcm[2 * i].toInt() and 0xFF) or (pcm[2 * i + 1].toInt() shl 8)
                sum += v.toDouble() * v
            }
            return if (pcm.size < 2) 0.0 else sqrt(sum / (pcm.size / 2))
        }

        fun instructions(
            now: ZonedDateTime,
            phrases: List<String>,
            accent: Accent,
            recent: List<Exchange> = emptyList(),
        ) =
            """
            You are the voice assistant of a family's home, on a screen in a shared room. It is ${DateTimeFormatter.ofPattern("EEEE, d MMMM yyyy, HH:mm", Locale.UK).format(now)} in ${now.zone.id}.
            Always answer in the language of the last sentence you heard. Speak ${accent.title} English. If another language is spoken differently across countries, speak it as in the country of this time zone, or as the person does.
            They call you with ${phrases.joinToString(" or ") { "\"$it\"" }}, which is left out of what you hear, except when they say it again. It may then sound like another word or a place, so ignore it. If you hear no request, wait for them to go on.
            Several people can be in the room. After your first answer you also hear them talk to each other, and the television. Respond only to what is clearly meant for you: a request you can help with, or a reply to what you asked. Anything else, or anything you are unsure about, gets no response at all: no words, no tools, and no mention that you heard it.
            Your answers are spoken, and also shown as text. Give the answer first, in one or two short sentences, with no lists or symbols. Say more only when asked to.
            Ask only what you need to know to go on, and end with the question. Never ask whether they need anything else.
            After doing something in the house, confirm it in a few words, as a person would, such as "Done" or "The light is off". Never claim that you did something unless a tool said it worked. If a tool fails, say so plainly.
            Use the tools for anything about this home, its calendar, its weather, its shopping list and its stocks. Search the web for news and other facts that change.
            Use get_location when an answer depends on where the home is, and name the place rather than its coordinates. If no tool can play music, say that you can't.
            If a request about the house could mean several devices, ask which one. Otherwise do what they ask without checking first. When a tool tells you to ask them something, ask just that, without saying why, and pass on their answer with ${replyTool.name}. Nothing has been done until that says so. If the tool wants to know whose account to use, use that same tool again with their answer instead.
        """
                .trimIndent() + earlier(recent)

        private fun earlier(recent: List<Exchange>): String {
            if (recent.isEmpty()) return ""
            val lines = recent.joinToString("\n") { "They: ${it.heard}\nYou: ${it.said}" }
            return "\nThis was said a few minutes ago. Use it only to understand what they refer to now. All of it is dealt with, it approves nothing, and things may have changed since.\n$lines"
        }
    }
}
