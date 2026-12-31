package net.ruippeixotog.metaportalhome.core.assistant

import java.util.concurrent.CopyOnWriteArrayList
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put
import net.ruippeixotog.metaportalhome.core.Approval
import net.ruippeixotog.metaportalhome.core.AssistantConfig
import net.ruippeixotog.metaportalhome.core.ConfigException
import net.ruippeixotog.metaportalhome.core.ConfigParser
import net.ruippeixotog.metaportalhome.core.Place
import net.ruippeixotog.metaportalhome.core.assistant.tools.HomeRisk
import net.ruippeixotog.metaportalhome.core.assistant.tools.HomeTools
import net.ruippeixotog.metaportalhome.core.assistant.tools.Risk
import net.ruippeixotog.metaportalhome.core.assistant.tools.Tool
import net.ruippeixotog.metaportalhome.core.assistant.tools.ToolResult
import net.ruippeixotog.metaportalhome.core.assistant.tools.failure
import net.ruippeixotog.metaportalhome.core.assistant.tools.locationTool
import net.ruippeixotog.metaportalhome.core.assistant.tools.refused
import net.ruippeixotog.metaportalhome.core.assistant.tools.success
import net.ruippeixotog.metaportalhome.core.json
import net.ruippeixotog.metaportalhome.core.obj
import net.ruippeixotog.metaportalhome.core.sources.DemoHome
import net.ruippeixotog.metaportalhome.core.sources.HomeSource
import net.ruippeixotog.metaportalhome.core.str
import okhttp3.OkHttpClient
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest

private fun args(vararg fields: Pair<String, String>) =
    JsonObject(fields.associate { (k, v) -> k to JsonPrimitive(v) })

class WakePhraseTest {
    private val phrases = WakePhrases(listOf("Hey Portal", "Oi, Portal!"))

    private fun heard(vararg words: Pair<String, Double>) =
        """{"result":[${words.joinToString(",") { """{"word":"${it.first}","conf":${it.second},"start":0,"end":1}""" }}],"text":""}"""

    @Test
    fun `the phrase wakes only at the start`() {
        assertNotNull(phrases.end(heard("hey" to 1.0, "portal" to 1.0)))
        assertNotNull(phrases.end(heard("oi" to 0.9, "portal" to 0.95, "[unk]" to 1.0)))
        assertNull(phrases.end(heard("[unk]" to 1.0, "hey" to 1.0, "portal" to 1.0)))
        assertNull(phrases.end(heard("hey" to 0.5, "portal" to 1.0)))
        assertNull(phrases.end(heard("portal" to 1.0)))
        assertNull(phrases.end("""{"text":""}"""))
        assertNull(phrases.end("nonsense"))
    }
}

class StopPhrasesTest {
    @Test
    fun `only whole sentences stop it`() {
        val stops = StopPhrases(listOf("OK", "Thank you", "Obrigado"))
        for (text in listOf("ok", " Thank you! ", "OK, obrigado.")) assertTrue(stops.match(text))
        for (text in listOf("", "OK, and tomorrow?", "Thank", "Okay", "Say thank you")) assertFalse(
            stops.match(text),
        )
        assertFalse(StopPhrases(emptyList()).match("ok"))
    }
}

class MemoryTest {
    @Test
    fun `exchanges are forgotten after a while`() {
        var now = 0L
        val memory = Memory { now }
        val (first, second) = listOf(Exchange("a", "b"), Exchange("c", "d"))
        memory.add(first)
        now = 60_000
        memory.add(second)
        assertEquals(listOf(first, second), memory.recent(5))
        now = 5 * 60_000
        assertEquals(listOf(second), memory.recent(5))
        assertEquals(emptyList(), memory.recent(0))
    }
}

class PhraseConfigTest {
    private fun read(assistant: String) =
        ConfigParser.parse(
                "assistant: $assistant\npages:\n  - title: Home\n    widgets:\n      - {type: clock, at: [0, 0], size: [4, 2]}\n",
            )
            .assistant

    @Test
    fun `phrases come from the layout`() {
        assertEquals(listOf("Hey Portal"), read("{gemini_key: k}").wakePhrases)
        val own = WakePhrases(read("{wake_phrases: [Good morning house]}").wakePhrases)
        assertEquals("""["good morning house","[unk]"]""", own.grammar)
        assertNotNull(
            own.end(
                """{"result":[{"word":"good","conf":1.0},{"word":"morning","conf":0.9},{"word":"house","conf":0.9}]}""",
            ),
        )
        assertNull(
            own.end("""{"result":[{"word":"good","conf":1.0},{"word":"morning","conf":0.9}]}"""),
        )
        assertTrue(
            "two to four" in
                kotlin.test
                    .assertFailsWith<ConfigException> { read("{wake_phrases: [Portal]}") }
                    .message!!,
        )
        kotlin.test.assertFailsWith<ConfigException> { read("{wake_phrases: []}") }
    }

    @Test
    fun `how conversations end and are remembered comes from the layout`() {
        assertTrue("Obrigado" in read("{gemini_key: k}").stopPhrases)
        assertEquals(5, read("{gemini_key: k}").remember)
        val own = read("{stop_phrases: [Já chega], remember: 0}")
        assertEquals(listOf("Já chega") to 0, own.stopPhrases to own.remember)
        assertEquals(emptyList(), read("{stop_phrases: []}").stopPhrases)
        for ((key, wrong) in listOf("stop_phrases" to "['!']", "remember" to "-1")) assertTrue(
            "assistant.$key" in
                kotlin.test.assertFailsWith<ConfigException> { read("{$key: $wrong}") }.message!!,
        )
    }

    @Test
    fun `models come from the layout`() {
        assertEquals(
            "gemini-4-live" to "gemini-live-1",
            read("{gemini_key: k}").let { it.model to it.searchModel },
        )
        assertEquals(
            "a-live" to "b-live",
            read("{model: a-live, search_model: b-live}").let { it.model to it.searchModel },
        )
        assertTrue(
            "assistant.model" in
                kotlin.test.assertFailsWith<ConfigException> { read("{model: ''}") }.message!!,
        )
    }

    @Test
    fun `voice and accent come from the layout`() {
        fun AssistantConfig.speech() = Speech(voice, accent)
        assertEquals(Speech("Zephyr", Accent.BRITISH), read("{gemini_key: k}").speech())
        assertEquals(
            Speech("Puck", Accent.INDIAN),
            read("{voice: Puck, accent: indian}").speech(),
        )
        assertTrue(
            "assistant.voice" in
                kotlin.test.assertFailsWith<ConfigException> { read("{voice: Nobody}") }.message!!,
        )
        kotlin.test.assertFailsWith<ConfigException> { read("{accent: martian}") }
    }

    @Test
    fun `how to approve risky actions comes from the layout`() {
        val touch = Approval.TOUCH
        val voice = Approval.VOICE
        fun AssistantConfig.of(vararg kinds: String) = approvalOf(kinds.toSet())
        assertEquals(touch, read("{gemini_key: k}").of("lock"))

        val mostlyVoice = read("{approval: voice, approval_overrides: {lock: touch}}")
        assertEquals(touch, mostlyVoice.of("lock"))
        assertEquals(voice, mostlyVoice.of("script"))
        assertEquals(touch, mostlyVoice.of("script", "lock"))
        assertEquals(touch, mostlyVoice.of())
        assertEquals(voice, read("{approval: voice}").of())

        val mostlyTouch = read("{approval_overrides: {script: voice}}")
        assertEquals(voice, mostlyTouch.of("script"))
        assertEquals(touch, mostlyTouch.of("lock"))
        assertEquals(touch, mostlyTouch.of())

        kotlin.test.assertFailsWith<ConfigException> { read("{approval: never}") }
        for (wrong in listOf("light", "Front door")) assertTrue(
            "assistant.approval_overrides" in
                kotlin.test
                    .assertFailsWith<ConfigException> {
                        read("{approval_overrides: {$wrong: touch}}")
                    }
                    .message!!,
        )
    }

    @Test
    fun `phrases with unknown words are left out`() {
        val phrases = WakePhrases(listOf("Hey Portal", "Olá Portal"))
        val known = { word: String -> word != "olá" }
        assertEquals(listOf("olá"), phrases.unknown(known))
        assertEquals("""["hey portal","[unk]"]""", phrases.usable(known).grammar)
    }
}

class SentenceTest {
    @Test
    fun `a sentence starts after two quiet frames`() {
        fun starts(vararg levels: Int) =
            SentenceStart().let { s -> levels.map { s.hear(it.toDouble()) } }
        assertEquals(
            listOf(false, false, true, false, false, false),
            starts(3, 3, 900, 900, 3, 900),
        )
        assertEquals(listOf(false, false, false, false, true), starts(5_000, 5_000, 90, 90, 4_000))
    }

    @Test
    fun `the wake phrase is left out of the question`() {
        val phrases = WakePhrases(listOf("Hey Portal", "Oi Portal"))
        assertEquals("What is the weather?", phrases.without("A portal. What is the weather?"))
        assertEquals("Que horas são?", phrases.without("Oi, Portal, que horas são?"))
        assertEquals("", phrases.without("Hey Portal."))
        assertEquals("What is the school portal?", phrases.without("What is the school portal?"))
        assertEquals(
            "¿Qué hora es?",
            phrases.without("Hey Portal, ¿qué hora es?").replace("¿qué", "¿Qué"),
        )
    }
}

class AfterPhraseTest {
    @Test
    fun `only what follows the phrase is kept`() {
        assertEquals(
            1.25,
            WakePhrases(listOf("Hey Portal"))
                .end(
                    """{"result":[{"word":"hey","conf":1.0,"end":0.7},{"word":"portal","conf":1.0,"end":1.25},{"word":"[unk]","conf":1.0,"end":2.0}]}""",
                ),
        )
        val frames = listOf(byteArrayOf(1, 2), byteArrayOf(3, 4), byteArrayOf(5, 6))
        assertEquals(listOf<Byte>(4, 5, 6), WakePhrases.last(frames, 3).flatMap { it.toList() })
        assertEquals(6, WakePhrases.last(frames, 99).sumOf { it.size })
        assertTrue(WakePhrases.last(frames, 0).isEmpty())
    }
}

class LocationTest {
    @Test
    fun `the home's coordinates are given once known`() = runBlocking {
        val known = locationTool { Place(41.15, -8.61) }.run(args()) { false }.answer.jsonObject
        assertEquals(
            listOf("41.15", "-8.61"),
            listOf(known.str("latitude"), known.str("longitude")),
        )
        assertTrue("error" in locationTool { null }.run(args()) { false }.answer.jsonObject)
    }
}

class HomeRiskTest {
    private val domains = mapOf("front door" to "lock", "lamp" to "light", "garage" to "cover")

    @Test
    fun `only what is known to be harmless skips approval`() {
        assertFalse(HomeRisk.asks("HassTurnOn", args("name" to "Lamp"), domains))
        assertFalse(HomeRisk.asks("HassLightSet", args("name" to "Lamp"), domains))
        assertFalse(HomeRisk.asks("HassListAddItem", args("item" to "Milk"), domains))
        assertFalse(
            HomeRisk.asks("HassTurnOff", args("area" to "Kitchen", "domain" to "light"), domains),
        )
        assertTrue(HomeRisk.asks("HassTurnOff", args("name" to "Front door"), domains))
        assertTrue(HomeRisk.asks("HassTurnOn", args("name" to "Garage"), domains))
        assertTrue(HomeRisk.asks("HassTurnOn", args("name" to "Something new"), domains))
        assertTrue(HomeRisk.asks("HassTurnOn", args("area" to "Hall"), domains))
        assertTrue(HomeRisk.asks("my_script", args(), domains))
    }

    @Test
    fun `tools named after their integration are judged by it`() {
        assertFalse(HomeRisk.asks("todo__HassListAddItem", args("item" to "Milk"), domains))
        assertFalse(HomeRisk.asks("light__HassLightSet", args("name" to "Lamp"), domains))
        assertFalse(HomeRisk.asks("intent__HassTurnOn", args("name" to "Lamp"), domains))
        assertFalse(HomeRisk.asks("intent__HassStartTimer", args(), domains))
        assertTrue(HomeRisk.asks("intent__HassTurnOff", args("name" to "Front door"), domains))
        assertTrue(HomeRisk.asks("intent__HassSetPosition", args("name" to "Garage"), domains))
        assertTrue(HomeRisk.asks("script__todo_get_items", args(), domains))
        assertTrue(HomeRisk.asks("homeassistant__call_action", args(), domains))
    }

    @Test
    fun `questions say what will happen`() {
        assertEquals(
            "Unlock Front door?",
            HomeRisk.question("intent__HassTurnOff", args("name" to "Front door"), domains),
        )
        assertEquals(
            "Set position Garage?",
            HomeRisk.question("intent__HassSetPosition", args("name" to "Garage"), domains),
        )
        assertEquals(
            "Unlock Front door?",
            HomeRisk.question("HassTurnOff", args("name" to "Front door"), domains),
        )
        assertEquals(
            "Open Garage?",
            HomeRisk.question("HassTurnOn", args("name" to "Garage"), domains),
        )
    }

    @Test
    fun `the kinds of device acted on are known when they can be`() {
        fun kinds(tool: String, args: JsonObject) = HomeRisk.of(tool, args, domains).kinds
        assertEquals(setOf("lock"), kinds("intent__HassTurnOff", args("name" to "Front door")))
        assertEquals(setOf("cover"), kinds("HassTurnOn", args("domain" to "cover")))
        assertEquals(setOf("script"), kinds("script__good_night", args()))
        assertEquals(emptySet(), kinds("intent__HassTurnOff", args("area" to "Hall")))
        assertEquals(
            "Run “Good night”?",
            HomeRisk.of("script__good_night", args(), domains).question,
        )
    }

    @Test
    fun `device kinds are read from the live context`() {
        val context =
            """{"success":true,"result":"Live Context: An overview\n- names: Front Door, Main lock\n  domain: lock\n  state: locked\n- names: 'Lamp'\n  domain: light\n"}"""
        val found = HomeTools.domainsIn(context)
        assertEquals("lock", found["front door"])
        assertEquals("lock", found["main lock"])
        assertEquals("light", found["lamp"])
    }
}

class HomeToolsTest {
    private class Home :
        HomeSource by DemoHome(ConfigParser.parse(java.io.File("../config/demo.yaml").readText()))

    private fun <T> withServer(
        respond: (JsonObject) -> MockResponse,
        block: suspend (HomeTools) -> T,
    ): T {
        val server = MockWebServer()
        server.dispatcher =
            object : Dispatcher() {
                override fun dispatch(request: RecordedRequest): MockResponse {
                    assertEquals("/api/mcp/assist", request.path)
                    assertEquals("Bearer t", request.getHeader("Authorization"))
                    return respond(json.parseToJsonElement(request.body.readUtf8()).jsonObject)
                }
            }
        server.start()
        return try {
            runBlocking {
                block(HomeTools(OkHttpClient(), server.url("/").toString(), Home()) { "t" })
            }
        } finally {
            server.shutdown()
        }
    }

    @Test
    fun `actions that need approval are not sent without it`() {
        val sent = CopyOnWriteArrayList<String>()
        withServer({ body ->
            MockResponse()
                .setBody(
                    if (body.str("method") == "tools/list")
                        """{"jsonrpc":"2.0","id":1,"result":{"tools":[{"name":"HassTurnOff","description":"Off","inputSchema":{"type":"object","properties":{"name":{"type":"string","title":"x"}}}}]}}"""
                    else {
                        sent += body.obj("params")!!.obj("arguments").toString()
                        """{"jsonrpc":"2.0","id":1,"result":{"content":[{"type":"text","text":"ok"}],"isError":false}}"""
                    },
                )
        }) { home ->
            val tool = home.load().single()
            assertTrue(home.full)
            assertNull(tool.parameters!!.obj("properties")!!.obj("name")!!["title"])
            var question = ""
            tool
                .run(args("name" to "Front door")) {
                    question = it.question
                    false
                }
                .answer
                .jsonObject
                .let { assertTrue("error" in it) }
            assertEquals("Turn off Front door?", question)
            assertTrue(sent.isEmpty())
            assertEquals(
                "ok",
                tool.run(args("name" to "Front door")) { true }.answer.jsonObject.str("result"),
            )
            assertEquals(1, sent.size)
        }
    }

    @Test
    fun `the kinds of devices come from the live context`() =
        withServer({ body ->
            MockResponse()
                .setBody(
                    if (body.str("method") == "tools/list")
                        """{"result":{"tools":[{"name":"homeassistant__GetLiveContext"},{"name":"intent__HassTurnOff"}]}}"""
                    else
                        """{"result":{"content":[{"type":"text","text":"- names: Lamp\n  domain: light\n- names: Front door\n  domain: lock\n"}]}}""",
                )
        }) { home ->
            val off = home.load().single { it.name == "intent__HassTurnOff" }
            val questions = mutableListOf<String>()
            for (name in listOf("Lamp", "Front door")) off.run(args("name" to name)) {
                questions += it.question
                false
            }
            assertEquals(listOf("Unlock Front door?"), questions)
        }

    @Test
    fun `new tools are found, without those for vacuums, and kept while the server fails`() {
        var names = listOf("light__HassLightSet")
        val vacuum = "vacuum__HassVacuumStart"
        var code = 200
        withServer({
            MockResponse()
                .setResponseCode(code)
                .setBody(
                    (names + vacuum).joinToString(",", """{"result":{"tools":[""", "]}}") {
                        """{"name":"$it"}"""
                    },
                )
        }) { home ->
            assertEquals(names, home.load().map { it.name })
            names = names + "todo__HassListAddItem"
            assertEquals(names, home.load().map { it.name })
            code = 500
            assertEquals(names, home.load().map { it.name })
            assertTrue(home.full)
        }
    }

    @Test
    fun `the dashboard's devices stand in for a missing server`() =
        withServer({ MockResponse().setResponseCode(404) }) { home ->
            val tools = home.load()
            assertFalse(home.full)
            assertEquals(listOf("get_home_state", "control_device"), tools.map { it.name })
            val light = Home().states.value.values.first { it.domain == "light" }
            val on =
                tools[1].run(
                    args(
                        "entity" to light.id,
                        "action" to if (light.isOn) "turn_off" else "turn_on",
                    ),
                ) {
                    false
                }
            assertEquals("done", on.answer.jsonObject.str("result"))
            assertNotNull(on.undo)
            assertTrue(
                "error" in
                    tools[1]
                        .run(args("entity" to "lock.none", "action" to "turn_on")) { true }
                        .answer
                        .jsonObject,
            )
        }
}

private val speech = Speech("Kore", Accent.AUSTRALIAN)

class GeminiLiveTest {
    @Test
    fun `a conversation has the chosen voice and accent, and a search has none`() {
        fun speechConfig(speech: Speech?) =
            GeminiLive.setup("talker", "Be brief", emptyList(), search = true, speech)
                .obj("setup")
                ?.obj("generationConfig")
                ?.obj("speechConfig")
        assertEquals<JsonElement?>(
            json.parseToJsonElement(
                """{"languageCode":"en-AU","voiceConfig":{"prebuiltVoiceConfig":{"voiceName":"Kore"}}}""",
            ),
            speechConfig(speech),
        )
        assertNull(speechConfig(null))
    }

    @Test
    fun `messages are read in order`() {
        val events =
            GeminiLive.parse(
                """{"serverContent":{"modelTurn":{"parts":[{"inlineData":{"mimeType":"audio/pcm","data":"AQI="}}]},"outputTranscription":{"text":"Olá"},"turnComplete":true}}""",
            )
        assertEquals(LiveEvent.Said("Olá"), events[0])
        assertEquals(listOf<Byte>(1, 2), (events[1] as LiveEvent.Sound).pcm.toList())
        assertEquals(LiveEvent.TurnDone, events[2])
        assertEquals(
            listOf<LiveEvent>(LiveEvent.Call("1", "x", args("a" to "b"))),
            GeminiLive.parse(
                """{"toolCall":{"functionCalls":[{"id":"1","name":"x","args":{"a":"b"}}]}}""",
            ),
        )
        assertEquals(
            listOf<LiveEvent>(LiveEvent.CallCancelled("1")),
            GeminiLive.parse("""{"toolCallCancellation":{"ids":["1"]}}"""),
        )
        assertTrue(GeminiLive.parse("nonsense").isEmpty())
    }

    /**
     * Answers each connection's setup, by its model and whether it searches. A refusal is a close
     * with a reason.
     */
    private fun withServer(
        respond: (WebSocket, model: String, search: Boolean) -> Unit,
        onText: (WebSocket, String) -> Unit = { _, _ -> },
        block: suspend (GeminiLive, MockWebServer) -> Unit,
    ) = runBlocking {
        val server = MockWebServer()
        server.dispatcher =
            object : Dispatcher() {
                override fun dispatch(request: RecordedRequest) =
                    MockResponse()
                        .withWebSocketUpgrade(
                            object : WebSocketListener() {
                                override fun onClosing(
                                    webSocket: WebSocket,
                                    code: Int,
                                    reason: String,
                                ) {
                                    webSocket.close(1000, null)
                                }

                                override fun onMessage(webSocket: WebSocket, text: String) {
                                    val message = json.parseToJsonElement(text).jsonObject
                                    message.obj("setup")?.let { setup ->
                                        respond(
                                            webSocket,
                                            setup.str("model")!!,
                                            "googleSearch" in setup["tools"].toString(),
                                        )
                                    }
                                    message.obj("realtimeInput")?.str("text")?.let {
                                        onText(webSocket, it)
                                    }
                                }
                            },
                        )
            }
        server.start()
        try {
            withTimeout(10_000) {
                block(
                    GeminiLive(
                        OkHttpClient(),
                        "k",
                        "talker",
                        "searcher",
                        server.url("/").toString(),
                    ),
                    server,
                )
            }
        } finally {
            server.shutdown()
        }
    }

    private val quota = "You exceeded your current quota, please check your plan"

    @Test
    fun `a refused key is explained, and kept out of the address`() =
        withServer({ s, _, _ ->
            s.close(1007, "API key not valid. Please pass a valid API key.")
        }) { gemini, server ->
            assertTrue(
                "key" in
                    kotlin.test
                        .assertFailsWith<LiveProblem> {
                            gemini.open("Be brief", listOf(endTool), speech)
                        }
                        .message!!,
            )
            val request = server.takeRequest()
            assertEquals("k", request.getHeader("x-goog-api-key"))
            assertFalse("key" in request.path!!)
            assertEquals(1, server.requestCount)
        }

    @Test
    fun `without free search, web questions go to another model`() =
        withServer(
            { s, model, search ->
                if (search && model == "models/talker") s.close(1011, quota)
                else s.send("""{"setupComplete":{}}""")
            },
            { s, text ->
                s.send(
                    """{"serverContent":{"outputTranscription":{"text":"$text Yes."},"turnComplete":true}}""",
                )
            },
        ) { gemini, server ->
            gemini
                .open("Be brief", emptyList(), speech)
                .also { assertEquals(listOf("search_web"), it.tools.map { t -> t.name }) }
                .close()
            assertEquals(2, server.requestCount)
            gemini.open("Be brief", emptyList(), speech).close()
            assertEquals(3, server.requestCount)
            assertEquals(
                "Open? Yes.",
                gemini.searchTool
                    .run(args("question" to "Open?")) { false }
                    .answer
                    .jsonObject
                    .str("result"),
            )
        }

    @Test
    fun `a model that can't search still talks`() =
        withServer({ s, _, search ->
            if (search) s.close(1007, "Tool is not supported for this model.")
            else s.send("""{"setupComplete":{}}""")
        }) { gemini, _ ->
            gemini
                .open("Be brief", emptyList(), speech)
                .also { assertEquals(listOf("search_web"), it.tools.map { t -> t.name }) }
                .close()
        }

    @Test
    fun `an unknown model is explained`() =
        withServer({ s, _, _ ->
            s.close(
                1008,
                "models/talker is not found for API version v1beta, or is not supported for bidiGenerateContent.",
            )
        }) { gemini, server ->
            assertTrue(
                "model" in
                    kotlin.test
                        .assertFailsWith<LiveProblem> {
                            gemini.open("Be brief", emptyList(), speech)
                        }
                        .message!!,
            )
            assertEquals(1, server.requestCount)
        }

    @Test
    fun `used up searches are told to the assistant`() =
        withServer({ s, _, search ->
            if (search) s.close(1011, quota) else s.send("""{"setupComplete":{}}""")
        }) { gemini, _ ->
            gemini.open("Be brief", emptyList(), speech).close()
            assertTrue(
                "used up for today" in
                    gemini.searchTool
                        .run(args("question" to "Open?")) { false }
                        .answer
                        .jsonObject
                        .str("error")!!,
            )
        }

    @Test
    fun `a sample is one phrase in the chosen voice`() {
        val asked = mutableListOf<String>()
        withServer(
            { s, model, search ->
                assertEquals("models/talker" to false, model to search)
                s.send("""{"setupComplete":{}}""")
            },
            { s, text ->
                asked += text
                s.send(
                    """{"serverContent":{"modelTurn":{"parts":[{"inlineData":{"mimeType":"audio/pcm","data":"AQI="}}]},"turnComplete":true}}""",
                )
            },
        ) { gemini, server ->
            val heard = mutableListOf<Byte>()
            gemini.sample(speech) { heard += it.toList() }
            assertEquals(listOf<Byte>(1, 2), heard)
            assertEquals(listOf(GeminiLive.SAMPLE), asked)
            assertEquals(1, server.requestCount)
        }
    }

    @Test
    fun `a sample that can't be played is explained`() =
        withServer({ s, _, _ -> s.close(1011, quota) }) { gemini, _ ->
            assertTrue(
                "limit" in
                    kotlin.test.assertFailsWith<LiveProblem> { gemini.sample(speech) {} }.message!!,
            )
        }

    @Test
    fun `a used up limit is explained`() =
        withServer({ s, _, _ -> s.close(1011, quota) }) { gemini, _ ->
            assertTrue(
                "limit" in
                    kotlin.test
                        .assertFailsWith<LiveProblem> {
                            gemini.open("Be brief", emptyList(), speech)
                        }
                        .message!!,
            )
        }
}

class ConversationTest {
    private class FakeSession : LiveSession {
        override val events = Channel<LiveEvent>(Channel.UNLIMITED)
        override var tools = emptyList<Tool>()
        val answers = Channel<JsonElement>(Channel.UNLIMITED)
        val heard = CopyOnWriteArrayList<ByteArray>()
        var closed = false

        override fun hear(pcm: ByteArray) {
            heard += pcm
        }

        override fun answer(call: LiveEvent.Call, result: JsonElement) {
            answers.trySend(result)
        }

        val told = Channel<String>(Channel.UNLIMITED)

        override fun tell(text: String) {
            told.trySend(text)
        }

        override fun close() {
            closed = true
        }

        fun say(vararg e: LiveEvent) = e.forEach { events.trySend(it) }
    }

    private class FakeVoice : Voice {
        val played = MutableStateFlow(0)
        val stops = MutableStateFlow(0)

        override fun play(pcm: ByteArray) {
            played.value++
        }

        override fun stop() {
            stops.value++
        }

        override suspend fun finish() {}
    }

    private val quick =
        Patience(
            connect = 500,
            speech = 600,
            followUp = 600,
            reply = 1_200,
            sentence = 3_000,
            answer = 1_000,
            approval = 600,
            problem = 50,
            pause = 200,
            transcript = 200,
            echo = 300,
        )

    private fun run(
        tools: List<Tool> = emptyList(),
        added: List<Tool> = emptyList(),
        approval: (Set<String>) -> Approval = { Approval.VOICE },
        followUps: Boolean = true,
        memory: Memory = Memory(),
        opened: (String, Speech) -> Unit = { _, _ -> },
        block:
            suspend CoroutineScope.(
                Assistant,
                FakeSession,
                FakeVoice,
                Channel<ByteArray>,
            ) -> Unit,
    ) =
        runBlocking(Dispatchers.Default) {
            val session = FakeSession().also { it.tools = added }
            val voice = FakeVoice()
            val microphone = Channel<ByteArray>(Channel.UNLIMITED)
            val assistant =
                Assistant(
                    voice,
                    { tools },
                    stopPhrases = listOf("Thank you", "OK"),
                    followUps = { followUps },
                    memory = memory,
                    remember = 5,
                    patience = quick,
                    approval = approval,
                    speech = { speech },
                ) { instructions, _, speech ->
                    opened(instructions, speech)
                    session
                }
            val talk = launch { assistant.converse(microphone) }
            withTimeout(8_000) {
                block(assistant, session, voice, microphone)
                talk.join()
            }
            assertTrue(session.closed)
            assertNull(assistant.talk.value)
        }

    private suspend fun Assistant.until(test: (Talk?) -> Boolean) =
        withTimeout(3_000) { talk.first(test) }

    @Test
    fun `a conversation starts with the chosen voice, and is told its accent`() {
        val given = mutableListOf<Pair<String, Speech>>()
        run(opened = { instructions, speech -> given += instructions to speech }) { _, s, _, _ ->
            s.say(LiveEvent.Closed(null))
        }
        val (instructions, used) = given.single()
        assertEquals(speech, used)
        assertTrue("Speak Australian English" in instructions)
    }

    @Test
    fun `what was said before the connection is sent, and the answer is shown and heard`() =
        run { a, s, v, mic ->
            mic.send(ByteArray(4))
            s.say(LiveEvent.Ready, LiveEvent.Heard("Que horas"), LiveEvent.Heard(" são?"))
            assertEquals("Que horas são?", a.until { it?.phase == Phase.THINKING }!!.heard)
            s.say(
                LiveEvent.Said("São "),
                LiveEvent.Sound(ByteArray(2)),
                LiveEvent.Said("dez."),
                LiveEvent.TurnDone,
            )
            assertEquals(
                "São dez.",
                a.until { it?.said == "São dez." && it.phase == Phase.LISTENING }!!.said,
            )
            assertEquals(1, v.played.value)
            assertEquals(1, s.heard.size)
            s.say(LiveEvent.Heard("E amanhã?"), LiveEvent.Sound(ByteArray(2)))
            assertEquals("", a.until { it?.heard == "E amanhã?" }!!.said)
            s.say(LiveEvent.TurnDone)
        }

    @Test
    fun `tools the session adds can be used`() =
        run(
            added = listOf(Tool("search_web", "") { _, _ -> ToolResult(JsonPrimitive("found")) }),
        ) { _, s, _, _ ->
            s.say(LiveEvent.Heard("News?"), LiveEvent.Call("1", "search_web", args()))
            assertEquals(JsonPrimitive("found"), s.answers.receive())
        }

    @Test
    fun `speaking over an answer silences it`() = run { a, s, v, _ ->
        s.say(LiveEvent.Ready, LiveEvent.Heard("Hi"), LiveEvent.Sound(ByteArray(2)))
        a.until { it?.phase == Phase.SPEAKING }
        s.say(LiveEvent.Interrupted, LiveEvent.Sound(ByteArray(2)))
        a.until { it?.phase == Phase.LISTENING }
        assertEquals(1, v.played.value)
        assertTrue(v.stops.value > 0)
    }

    private fun pcm(level: Int) =
        ByteArray(3_200) { if (it % 2 == 0) level.toByte() else (level shr 8).toByte() }

    @Test
    fun `it doesn't hear itself start to speak, and hears the person right after`() =
        run(
            tools = listOf(Tool("wait", "") { _, _ -> awaitCancellation() }),
        ) { a, s, _, mic ->
            suspend fun hears(): Boolean {
                val before = s.heard.size
                mic.send(pcm(2_000))
                while (s.heard.size == before) kotlinx.coroutines.delay(5)
                return s.heard.last().any { it != 0.toByte() }
            }
            s.say(LiveEvent.Heard("Hi"))
            a.until { it?.heard == "Hi" }
            assertTrue(hears())
            s.say(LiveEvent.Sound(ByteArray(2)))
            a.until { it?.phase == Phase.SPEAKING }
            assertFalse(hears())
            s.say(LiveEvent.Call("1", "wait", args()))
            a.until { it?.phase == Phase.THINKING }
            assertFalse(hears())
            kotlinx.coroutines.delay(350)
            assertTrue(hears())
            s.say(LiveEvent.Sound(ByteArray(2)), LiveEvent.TurnDone)
            a.until { it?.phase == Phase.LISTENING }
            assertTrue(hears())
            s.say(LiveEvent.Closed(null))
        }

    /** Has a question answered with [said], and waits until the answer was heard. */
    private suspend fun FakeSession.answers(
        assistant: Assistant,
        said: String,
        phase: Phase = Phase.LISTENING,
    ): Talk {
        say(LiveEvent.Heard("Hi"), LiveEvent.Said(said), LiveEvent.Sound(ByteArray(2)))
        assistant.until { it?.phase == Phase.SPEAKING }
        say(LiveEvent.TurnDone)
        return assistant.until { it?.phase == phase }!!
    }

    @Test
    fun `what isn't meant for the assistant leaves the answer on the screen`() {
        val memory = Memory()
        run(memory = memory) { a, s, _, _ ->
            s.answers(a, "Hello.")
            s.say(LiveEvent.Heard("Dinner is ready"))
            kotlinx.coroutines.delay(300)
            assertEquals("Hi" to "Hello.", a.talk.value?.let { it.heard to it.said })
            s.say(LiveEvent.Heard("And now?"), LiveEvent.Said("Bye."))
            assertEquals("And now?", a.until { it?.said == "Bye." }!!.heard)
        }
        assertEquals(
            listOf(Exchange("Hi", "Hello."), Exchange("And now?", "Bye.")),
            memory.recent(5),
        )
    }

    @Test
    fun `talk in the room doesn't keep it listening`() = run { a, s, _, mic ->
        s.answers(a, "Hello.")
        repeat(10) {
            mic.send(pcm(2_000))
            kotlinx.coroutines.delay(50)
        }
        val talking = launch {
            while (true) {
                repeat(6) {
                    mic.send(pcm(2_000))
                    kotlinx.coroutines.delay(50)
                }
                repeat(7) {
                    mic.send(pcm(3))
                    kotlinx.coroutines.delay(50)
                }
            }
        }
        assertFalse(a.until { it?.phase == Phase.RESTING }!!.attentive)
        a.until { it == null }
        talking.cancel()
    }

    @Test
    fun `without follow-ups, it listens only for what it asked`() {
        run(followUps = false) { a, s, _, mic ->
            assertFalse(s.answers(a, "Hello.", Phase.RESTING).attentive)
            mic.send(pcm(2_000))
            kotlinx.coroutines.delay(100)
            assertTrue(s.heard.last().all { it == 0.toByte() })
        }
        run(followUps = false) { a, s, _, _ ->
            s.say(LiveEvent.Heard("What's"), LiveEvent.Interrupted, LiveEvent.TurnDone)
            s.say(LiveEvent.Heard("the time?"))
            assertTrue(a.until { it?.heard == "the time?" }!!.attentive)
            s.say(LiveEvent.Sound(ByteArray(2)), LiveEvent.TurnDone)
        }
        run(followUps = false) { a, s, _, _ ->
            assertTrue(s.answers(a, "Which light?").attentive)
            s.say(LiveEvent.Heard("The bedroom's"), LiveEvent.Said("Done."))
            s.say(LiveEvent.Sound(ByteArray(2)), LiveEvent.TurnDone)
            assertEquals("Done.", a.until { it?.phase == Phase.RESTING }!!.said)
        }
        run(listOf(risky), followUps = false) { a, s, _, _ ->
            s.askToOpen(a)
            s.say(LiveEvent.Sound(ByteArray(2)))
            assertTrue(a.until { it?.phase == Phase.SPEAKING }!!.attentive)
            s.say(LiveEvent.TurnDone)
        }
    }

    @Test
    fun `a stop phrase ends it at once, unless it is part of an answer`() {
        run { a, s, v, _ ->
            s.answers(a, "Hello.")
            s.say(LiveEvent.Heard(" OK, thank"), LiveEvent.Heard(" you."))
            withTimeout(500) { a.talk.first { it == null } }
            assertEquals(1, v.played.value)
        }
        run { a, s, _, _ ->
            s.answers(a, "Hello.")
            s.say(LiveEvent.Heard("OK, and tomorrow?"), LiveEvent.Said("Rain."))
            assertEquals("OK, and tomorrow?", a.until { it?.said == "Rain." }!!.heard)
        }
        run { a, s, _, _ ->
            s.answers(a, "Shall I turn it off?")
            s.say(LiveEvent.Heard("OK"), LiveEvent.Said("Done."), LiveEvent.Sound(ByteArray(2)))
            s.say(LiveEvent.TurnDone)
            a.until { it?.said == "Done." && it.phase == Phase.LISTENING }
        }
    }

    @Test
    fun `a new conversation knows the last one`() {
        val memory = Memory()
        val given = mutableListOf<String>()
        repeat(2) {
            run(memory = memory, opened = { instructions, _ -> given += instructions }) { a, s, _, _
                ->
                s.answers(a, "Hello.")
            }
        }
        assertFalse("You: Hello." in given[0])
        assertTrue("They: Hi\nYou: Hello." in given[1])
    }

    @Test
    fun `speech keeps it listening, and short noises do not`() {
        suspend fun lasts(
            session: FakeSession,
            microphone: Channel<ByteArray>,
            assistant: Assistant,
            level: (Int) -> Int,
        ): Boolean {
            session.say(LiveEvent.Ready)
            for (i in 0 until 24) {
                microphone.send(pcm(level(i)))
                kotlinx.coroutines.delay(50)
            }
            return assistant.talk.value != null
        }
        run { a, s, _, mic -> assertTrue(lasts(s, mic, a) { 2_000 }) }
        run { a, s, _, mic -> assertFalse(lasts(s, mic, a) { if (it % 6 == 0) 2_000 else 3 }) }
    }

    @Test
    fun `silence and goodbyes end it, and problems are shown`() {
        run { _, s, _, _ -> s.say(LiveEvent.Ready) }
        run { _, s, _, _ ->
            s.say(
                LiveEvent.Ready,
                LiveEvent.Heard("Thanks"),
                LiveEvent.Call("1", "end_conversation", args()),
            )
        }
        run { a, s, _, _ ->
            s.say(LiveEvent.Closed("No key"))
            assertEquals("No key", a.until { it?.phase == Phase.FAILED }!!.problem)
        }
        run { a, s, _, _ ->
            s.say(LiveEvent.Ready, LiveEvent.Heard("Hello?"))
            assertNotNull(a.until { it?.phase == Phase.FAILED }!!.problem)
        }
    }

    private var ran = 0
    private var undone = 0
    private val risky =
        Tool("open", "Opens") { _, ask ->
            if (ask.allowed(Risk("Open?", setOf("cover")))) {
                ran++
                ToolResult(buildJsonObject { put("result", "done") }, undo = { undone++ })
            } else failure("No")
        }

    /** Asks for the risky action, and waits until it needs approval. */
    private suspend fun FakeSession.askToOpen(assistant: Assistant) {
        say(LiveEvent.Ready, LiveEvent.Heard("Open"), LiveEvent.Call("1", "open", args()))
        assistant.until { it?.question == "Open?" }
        assertEquals("Open", answers.receive().jsonObject.str("action"))
        assertEquals(0, ran)
    }

    private fun reply(yes: Boolean) =
        LiveEvent.Call(
            "2",
            "reply_to_question",
            buildJsonObject { put("approved", yes) },
        )

    private suspend fun FakeSession.error() = answers.receive().jsonObject.str("error")

    @Test
    fun `a risky action can be approved by touch, and undone`() =
        run(listOf(risky)) { a, s, v, _ ->
            s.askToOpen(a)
            s.say(LiveEvent.Said("Shall I"), LiveEvent.Sound(ByteArray(2)))
            a.until { it?.phase == Phase.SPEAKING }
            a.approve(true)
            assertTrue("done" in s.told.receive())
            assertTrue(v.stops.value > 0)
            assertNull(a.until { it?.undo != null }!!.question)
            s.say(LiveEvent.TurnDone, LiveEvent.Said("It's open."))
            assertEquals("It's open.", a.until { it?.said?.endsWith("open.") == true }!!.said)
            a.undo()
            assertTrue(a.talk.value!!.undone)
            assertEquals(1, ran)
            assertEquals(1, undone)
        }

    @Test
    fun `a risky action can be approved aloud`() =
        run(listOf(risky)) { a, s, _, _ ->
            s.askToOpen(a)
            s.say(LiveEvent.Sound(ByteArray(2)), LiveEvent.TurnDone, LiveEvent.Heard("Yes"))
            assertEquals("Open?", a.until { it?.heard == "Yes" }!!.question)
            s.say(reply(true))
            assertEquals("done", s.answers.receive().jsonObject.str("result"))
            assertNull(a.talk.value?.question)
            assertEquals(1, ran)
        }

    @Test
    fun `an action that needs a touch can't be approved aloud`() {
        val asked = CopyOnWriteArrayList<Set<String>>()
        run(
            listOf(risky),
            approval = {
                asked += it
                Approval.TOUCH
            },
        ) { a, s, _, _ ->
            s.askToOpen(a)
            s.say(LiveEvent.Sound(ByteArray(2)), LiveEvent.TurnDone, LiveEvent.Heard("Yes"))
            s.say(reply(true))
            assertTrue("on the screen" in s.error()!!)
            assertEquals(0, ran)
            a.approve(true)
            assertTrue("done" in s.told.receive())
            assertEquals(1, ran)
        }
        assertEquals(listOf(setOf("cover")), asked)
    }

    @Test
    fun `a risky action can be refused aloud`() =
        run(listOf(risky)) { a, s, _, _ ->
            s.askToOpen(a)
            s.say(LiveEvent.Sound(ByteArray(2)), LiveEvent.TurnDone, LiveEvent.Heard("No"))
            s.say(reply(false))
            assertEquals("No", s.error())
            assertEquals(0, ran)
        }

    @Test
    fun `the question goes away when the assistant takes an answer without passing it on`() =
        run(listOf(risky)) { a, s, _, _ ->
            val sound = LiveEvent.Sound(ByteArray(2))
            s.askToOpen(a)
            s.say(LiveEvent.Said("Shall I open it?"), sound, LiveEvent.TurnDone)
            s.say(LiveEvent.Heard("Open what?"))
            s.say(LiveEvent.Said("The door. Shall I?"), sound, LiveEvent.TurnDone)
            assertEquals("The door. Shall I?", a.until { it?.said == "The door. Shall I?" }!!.said)
            s.say(reply(true))
            assertTrue("haven't answered" in s.error()!!)
            assertEquals("Open?", a.talk.value?.question)

            s.say(LiveEvent.Heard("No"), LiveEvent.Said("I won't open it."), sound)
            s.say(LiveEvent.TurnDone)
            assertTrue("reply_to_question" in s.told.receive())
            assertEquals("Open?", a.talk.value?.question)
            s.say(LiveEvent.Said("All right."), sound, LiveEvent.TurnDone)
            assertEquals(
                "I won't open it. All right.",
                a.until { it != null && it.question == null }!!.said,
            )
            s.say(reply(true))
            assertTrue("answered already" in s.error()!!)
            assertTrue(s.told.tryReceive().isFailure)
            assertEquals(0, ran)
        }

    @Test
    fun `the assistant can't approve a risky action by itself`() =
        run(listOf(risky)) { a, s, _, _ ->
            s.askToOpen(a)
            s.say(LiveEvent.Heard(" the door"), reply(true))
            assertTrue("haven't answered" in s.error()!!)
            s.say(LiveEvent.Sound(ByteArray(2)), LiveEvent.TurnDone, reply(true))
            assertTrue("haven't answered" in s.error()!!)
            assertEquals("Open?", a.talk.value?.question)
            assertEquals(0, ran)
        }

    @Test
    fun `an unanswered question ends the conversation, and nothing is done`() {
        run(listOf(risky)) { a, s, _, _ -> s.askToOpen(a) }
        run(listOf(risky)) { a, s, _, _ ->
            s.askToOpen(a)
            s.say(LiveEvent.Sound(ByteArray(2)), LiveEvent.TurnDone)
        }
        assertEquals(0, ran)
    }

    @Test
    fun `the question on the screen stands for the spoken one`() =
        run(listOf(risky)) { a, s, _, _ ->
            s.askToOpen(a)
            s.say(LiveEvent.Said("Shall I open it?"), LiveEvent.Sound(ByteArray(2)))
            assertEquals("", a.until { it?.phase == Phase.SPEAKING }!!.said)
            s.say(LiveEvent.TurnDone, LiveEvent.Heard("Yes"), reply(true))
            s.answers.receive()
            s.say(LiveEvent.Said("Done."))
            assertEquals("Done.", a.until { it?.said?.isNotBlank() == true }!!.said)
        }

    @Test
    fun `risky actions are asked about one after the other, and once each`() {
        val other =
            Tool("other", "") { _, ask ->
                if (ask.allowed(Risk("Other?"))) success("done") else refused()
            }
        run(listOf(risky, other)) { a, s, _, _ ->
            s.askToOpen(a)
            s.say(LiveEvent.Call("3", "other", args()))
            assertTrue("has to wait" in s.error()!!)
            s.say(LiveEvent.Call("4", "open", args()))
            assertTrue("asking them this already" in s.error()!!)
            s.say(LiveEvent.Sound(ByteArray(2)), LiveEvent.TurnDone, LiveEvent.Heard("Yes"))
            s.say(reply(true))
            assertTrue("Use other now" in s.answers.receive().jsonObject.str("next")!!)
            s.say(LiveEvent.Call("5", "open", args()))
            assertTrue("dealt with" in s.error()!!)
            assertEquals(1, ran)
            s.say(LiveEvent.Call("6", "other", args()))
            a.until { it?.question == "Other?" }
            assertTrue("Start with \"Done.\"" in s.answers.receive().jsonObject.str("next")!!)
            a.approve(false)
            assertTrue("pressed No" in s.told.receive())
        }
    }
}
