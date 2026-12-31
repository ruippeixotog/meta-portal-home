package net.ruippeixotog.metaportalhome.core.assistant

import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Base64
import java.util.Locale
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonObjectBuilder
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import net.ruippeixotog.metaportalhome.core.assistant.tools.Tool
import net.ruippeixotog.metaportalhome.core.assistant.tools.failure
import net.ruippeixotog.metaportalhome.core.assistant.tools.field
import net.ruippeixotog.metaportalhome.core.assistant.tools.parameters
import net.ruippeixotog.metaportalhome.core.assistant.tools.success
import net.ruippeixotog.metaportalhome.core.emptyObject
import net.ruippeixotog.metaportalhome.core.flag
import net.ruippeixotog.metaportalhome.core.obj
import net.ruippeixotog.metaportalhome.core.objects
import net.ruippeixotog.metaportalhome.core.parseObject
import net.ruippeixotog.metaportalhome.core.str
import net.ruippeixotog.metaportalhome.core.strings
import net.ruippeixotog.metaportalhome.core.text
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okio.ByteString

sealed interface LiveEvent {
    data object Ready : LiveEvent

    /** More of what the person said, as text. */
    data class Heard(val text: String) : LiveEvent

    /** More of the answer, as text. It can come before or after its sound. */
    data class Said(val text: String) : LiveEvent

    /** More of the answer, as 16-bit mono sound at [GeminiLive.SPEAKER_RATE]. */
    class Sound(val pcm: ByteArray) : LiveEvent

    /** The person spoke over the answer, so what is left of it should not be heard. */
    data object Interrupted : LiveEvent

    data object TurnDone : LiveEvent

    data class Call(val id: String, val name: String, val args: JsonObject) : LiveEvent

    data class CallCancelled(val id: String) : LiveEvent

    /** Nothing follows this. */
    data class Closed(val problem: String?) : LiveEvent
}

/** A spoken conversation with an assistant. */
interface LiveSession {
    val events: Channel<LiveEvent>
    /** Tools that the session adds to those it was opened with. */
    val tools: List<Tool>
        get() = emptyList()

    /** Sends 16-bit mono sound at [GeminiLive.MICROPHONE_RATE]. */
    fun hear(pcm: ByteArray)

    fun answer(call: LiveEvent.Call, result: JsonElement)

    /** Sends [text], which the assistant responds to as it does to speech. */
    fun tell(text: String)

    fun close()
}

/** A conversation that could not start, with a [message] fit to show on screen. */
class LiveProblem(message: String) : Exception(message)

/**
 * Opens conversations with Gemini, using the person's own API key. Google Search is part of the
 * conversation when [model] accepts it with that key. Otherwise, web questions go to [searchModel].
 */
class GeminiLive(
    private val http: OkHttpClient,
    private val key: String,
    private val model: String,
    private val searchModel: String,
    private val url: String = "https://generativelanguage.googleapis.com",
) {
    /** When to try again whether the key allows searching within a conversation. */
    @Volatile private var searchAgainAt = 0L

    /** Returns a conversation that is ready to listen, or throws [LiveProblem]. */
    suspend fun open(instructions: String, tools: List<Tool>, speech: Speech): LiveSession {
        if (System.currentTimeMillis() >= searchAgainAt)
            try {
                return ready(Connection(setup(model, instructions, tools, search = true, speech)))
            } catch (e: LiveProblem) {
                if (e.message != LIMIT && e.message != ENDED) throw e
            }
        return ready(
                Connection(
                    setup(model, instructions, tools + searchTool, search = false, speech),
                    listOf(searchTool),
                ),
            )
            .also { searchAgainAt = System.currentTimeMillis() + DAY_MS }
    }

    private suspend fun ready(session: Connection): LiveSession {
        try {
            when (val first = session.events.receiveCatching().getOrNull()) {
                LiveEvent.Ready -> return session
                is LiveEvent.Closed -> throw LiveProblem(first.problem ?: UNREACHABLE)
                else -> throw LiveProblem(UNREACHABLE)
            }
        } catch (e: Exception) {
            session.close()
            throw e
        }
    }

    internal val searchTool =
        Tool(
            "search_web",
            "Looks something up with Google Search. Use it for news, sports, opening times, prices and any fact that changes.",
            parameters(
                "question" to
                    field(
                        "string",
                        "A complete question, in the person's language, with any place or date it needs",
                    ),
                required = listOf("question"),
            ),
            "Searching the web…",
        ) { args, _ ->
            val question = args.str("question") ?: return@Tool failure("There is no question")
            val answer =
                try {
                    withTimeoutOrNull(SEARCH_MS) { search(question) }
                } catch (e: LiveProblem) {
                    return@Tool failure(
                        if (e.message == LIMIT)
                            "The free web searches are used up for today. Answer from what you know, and say it may be out of date"
                        else "The web can't be searched right now",
                    )
                }
            if (answer.isNullOrBlank()) failure("Nothing was found") else success(answer)
        }

    private suspend fun search(question: String): String {
        val now = DateTimeFormatter.ofPattern("d MMMM yyyy", Locale.UK).format(LocalDate.now())
        val text = StringBuilder()
        ask(
            setup(
                searchModel,
                "Today is $now. Always search the web, and answer with the facts found, in one or two short sentences.",
                emptyList(),
                search = true,
            ),
            question,
        ) {
            if (it is LiveEvent.Said) text.append(it.text)
        }
        return text.toString().trim()
    }

    /**
     * Says a short phrase as [speech], and gives its sound to [play] as it arrives. Throws
     * [LiveProblem] when it can't.
     */
    suspend fun sample(speech: Speech, play: (ByteArray) -> Unit) {
        withTimeoutOrNull(SAMPLE_MS) {
            ask(
                setup(
                    model,
                    "Read aloud exactly the text you are given, in ${speech.accent.title} English, and say nothing else.",
                    emptyList(),
                    search = false,
                    speech,
                ),
                SAMPLE,
            ) {
                if (it is LiveEvent.Sound) play(it.pcm)
            }
        } ?: throw LiveProblem(UNREACHABLE)
    }

    /** Holds a conversation of a single [request], and gives the answer to [onEvent]. */
    private suspend fun ask(setup: JsonObject, request: String, onEvent: (LiveEvent) -> Unit) {
        val connection = Connection(setup)
        ready(connection)
        try {
            connection.tell(request)
            for (event in connection.events) when (event) {
                LiveEvent.TurnDone -> return
                is LiveEvent.Closed -> throw LiveProblem(event.problem ?: UNREACHABLE)
                else -> onEvent(event)
            }
        } finally {
            connection.close()
        }
    }

    private inner class Connection(
        private val setup: JsonObject,
        override val tools: List<Tool> = emptyList(),
    ) : WebSocketListener(), LiveSession {
        override val events = Channel<LiveEvent>(Channel.UNLIMITED)
        private val socket =
            http.newWebSocket(
                Request.Builder()
                    .url(
                        "${url.trimEnd('/')}/ws/google.ai.generativelanguage.v1beta.GenerativeService.BidiGenerateContent",
                    )
                    .header("x-goog-api-key", key)
                    .build(),
                this,
            )

        override fun onOpen(webSocket: WebSocket, response: Response) {
            webSocket.send(setup.toString())
        }

        override fun onMessage(webSocket: WebSocket, text: String) =
            parse(text).forEach { events.trySend(it) }

        override fun onMessage(webSocket: WebSocket, bytes: ByteString) =
            onMessage(webSocket, bytes.utf8())

        override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
            webSocket.close(1000, null)
            finish(if (code == 1000) null else problem(reason))
        }

        override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) =
            finish(if (response?.code == 429) LIMIT else UNREACHABLE)

        private fun finish(problem: String?) {
            events.trySend(LiveEvent.Closed(problem))
            events.close()
        }

        override fun hear(pcm: ByteArray) {
            send {
                putJsonObject("realtimeInput") {
                    putJsonObject("audio") {
                        put("mimeType", "audio/pcm;rate=$MICROPHONE_RATE")
                        put("data", Base64.getEncoder().encodeToString(pcm))
                    }
                }
            }
        }

        override fun tell(text: String) {
            send { putJsonObject("realtimeInput") { put("text", text) } }
        }

        private fun send(message: JsonObjectBuilder.() -> Unit) {
            socket.send(buildJsonObject(message).toString())
        }

        override fun answer(call: LiveEvent.Call, result: JsonElement) {
            send {
                putJsonObject("toolResponse") {
                    putJsonArray("functionResponses") {
                        addJsonObject {
                            put("id", call.id)
                            put("name", call.name)
                            put(
                                "response",
                                result as? JsonObject ?: buildJsonObject { put("result", result) },
                            )
                        }
                    }
                }
            }
        }

        override fun close() {
            socket.close(1000, null)
        }
    }

    companion object {
        private const val DAY_MS = 24 * 60 * 60_000L
        private const val SEARCH_MS = 18_000L
        private const val SAMPLE_MS = 15_000L
        /** Its vowels differ between the accents of English. */
        internal const val SAMPLE =
            "Hello, this is how I sound. You can't ask for a better afternoon!"
        /**
         * The silence that ends what the person says. Gemini starts to answer after it, and starts
         * over when they go on, so it is longer than a pause for thought.
         */
        const val END_OF_SPEECH_MS = 1_200L
        internal const val UNREACHABLE = "Gemini can’t be reached"
        private const val LIMIT = "Gemini’s limit is used up for now. Try again later"
        internal const val ENDED = "Gemini ended the conversation. Try again"
        const val MICROPHONE_RATE = 16_000
        const val SPEAKER_RATE = 24_000

        fun problem(reason: String): String =
            when {
                listOf("api key", "api_key", "unregistered callers", "permission").any {
                    it in reason.lowercase()
                } -> "Gemini didn’t accept the key. Check it in the settings"
                listOf("quota", "exhausted", "rate limit").any { it in reason.lowercase() } -> LIMIT
                "is not found" in reason ->
                    "Gemini doesn’t offer the layout’s model for live conversations. Check its name"
                else -> ENDED
            }

        /** The first message of a conversation. Without [speech], Gemini chooses how it sounds. */
        fun setup(
            model: String,
            instructions: String,
            tools: List<Tool>,
            search: Boolean,
            speech: Speech? = null,
        ) = buildJsonObject {
            putJsonObject("setup") {
                put("model", "models/$model")
                putJsonObject("generationConfig") {
                    putJsonArray("responseModalities") { add(JsonPrimitive("AUDIO")) }
                    if (speech != null)
                        putJsonObject("speechConfig") {
                            put("languageCode", speech.accent.language)
                            putJsonObject("voiceConfig") {
                                putJsonObject("prebuiltVoiceConfig") {
                                    put("voiceName", speech.voice)
                                }
                            }
                        }
                }
                putJsonObject("systemInstruction") {
                    putJsonArray("parts") { addJsonObject { put("text", instructions) } }
                }
                putJsonArray("tools") {
                    if (search) addJsonObject { putJsonObject("googleSearch") {} }
                    if (tools.isNotEmpty())
                        addJsonObject {
                            putJsonArray("functionDeclarations") {
                                tools.forEach { t ->
                                    // Blocking makes the spoken answer wait for the result.
                                    addJsonObject {
                                        put("name", t.name)
                                        put("description", t.description)
                                        t.parameters?.let { put("parameters", it) }
                                        put("behavior", "BLOCKING")
                                    }
                                }
                            }
                        }
                }
                putJsonObject("inputAudioTranscription") {}
                putJsonObject("outputAudioTranscription") {}
                putJsonObject("realtimeInputConfig") {
                    putJsonObject("automaticActivityDetection") {
                        put("silenceDurationMs", END_OF_SPEECH_MS)
                    }
                }
            }
        }

        /** What one message from the server says, in the order it should be handled. */
        fun parse(message: String): List<LiveEvent> = buildList {
            val root = runCatching { parseObject(message) }.getOrNull() ?: return@buildList
            if ("setupComplete" in root) add(LiveEvent.Ready)
            root.obj("serverContent")?.let { content ->
                if (content.flag("interrupted")) add(LiveEvent.Interrupted)
                content.obj("inputTranscription")?.str("text")?.let { add(LiveEvent.Heard(it)) }
                content.obj("outputTranscription")?.str("text")?.let { add(LiveEvent.Said(it)) }
                content.obj("modelTurn")?.objects("parts")?.forEach { part ->
                    part.obj("inlineData")?.str("data")?.let {
                        add(LiveEvent.Sound(Base64.getDecoder().decode(it)))
                    }
                }
                if (content.flag("turnComplete")) add(LiveEvent.TurnDone)
            }
            root.obj("toolCall")?.objects("functionCalls")?.forEach {
                add(
                    LiveEvent.Call(
                        it.str("id").orEmpty(),
                        it.str("name").orEmpty(),
                        it.obj("args") ?: emptyObject,
                    ),
                )
            }
            root.obj("toolCallCancellation")?.strings("ids")?.forEach {
                add(LiveEvent.CallCancelled(it))
            }
        }
    }
}

/** The parts of a JSON schema that Gemini accepts. */
private val schemaKeys =
    setOf(
        "type",
        "description",
        "enum",
        "items",
        "properties",
        "required",
        "anyOf",
        "minimum",
        "maximum",
        "nullable",
    )

/** Keeps the parts of a JSON schema that Gemini accepts. Null when the schema has no fields. */
fun geminiSchema(schema: JsonObject): JsonObject? {
    fun clean(e: JsonElement): JsonElement =
        when (e) {
            is JsonObject ->
                JsonObject(
                    e.filterKeys { it in schemaKeys }
                        .mapValues { (key, value) ->
                            when {
                                key == "properties" && value is JsonObject ->
                                    JsonObject(value.mapValues { clean(it.value) })
                                key == "items" || key == "anyOf" -> clean(value)
                                // Gemini takes a list of options as text only.
                                key == "enum" && value is JsonArray ->
                                    JsonArray(
                                        value.mapNotNull { v ->
                                            v.text()?.let { JsonPrimitive(it) }
                                        },
                                    )
                                else -> value
                            }
                        },
                )
            is JsonArray -> JsonArray(e.map(::clean))
            else -> e
        }
    return if (schema.obj("properties").isNullOrEmpty()) null else clean(schema) as JsonObject
}
