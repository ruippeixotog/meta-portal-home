package net.ruippeixotog.metaportalhome.core.sources

import java.io.IOException
import java.time.Instant
import java.time.OffsetDateTime
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import net.ruippeixotog.metaportalhome.core.AuthException
import net.ruippeixotog.metaportalhome.core.Point
import net.ruippeixotog.metaportalhome.core.Session
import net.ruippeixotog.metaportalhome.core.average
import net.ruippeixotog.metaportalhome.core.emptyObject
import net.ruippeixotog.metaportalhome.core.flag
import net.ruippeixotog.metaportalhome.core.json
import net.ruippeixotog.metaportalhome.core.num
import net.ruippeixotog.metaportalhome.core.obj
import net.ruippeixotog.metaportalhome.core.objects
import net.ruippeixotog.metaportalhome.core.str
import net.ruippeixotog.metaportalhome.core.strings
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener

data class Entity(
    val id: String,
    val state: String,
    val attributes: JsonObject = emptyObject,
    val changed: Instant = Instant.now(),
) {
    val domain
        get() = id.substringBefore('.')

    val name
        get() =
            attributes.str("friendly_name")
                ?: id.substringAfter('.').replace('_', ' ').replaceFirstChar { it.uppercase() }

    val isOn
        get() = state !in setOf("off", "unavailable", "unknown", "idle", "standby")

    val available
        get() = state != "unavailable" && state != "unknown"

    val number
        get() = state.toDoubleOrNull()
}

data class Rate(val start: Instant, val end: Instant, val pence: Double)

/** Home Assistant, or something that behaves like it. */
interface HomeSource : Source {
    override val status: StateFlow<Status>
    val states: StateFlow<Map<String, Entity>>

    suspend fun call(
        domain: String,
        service: String,
        entity: String,
        data: Map<String, JsonElement> = emptyMap(),
    )

    /** Averages over the last [hours], evenly spaced. */
    suspend fun history(entity: String, hours: Long): List<Point>

    suspend fun image(path: String): ByteArray?
}

fun parseInstant(text: String): Instant = OffsetDateTime.parse(text).toInstant()

/** The rates in an Octopus Energy day-rates event, whose values are in pounds. */
fun Entity.rates(): List<Rate> =
    attributes.objects("rates").mapNotNull { o ->
        runCatching {
            Rate(
                parseInstant(o.str("start")!!),
                parseInstant(o.str("end")!!),
                o.num("value_inc_vat")!! * 100,
            )
        }
            .getOrNull()
    }

/** The rates of several [days] that end after [now], in order. */
fun ratesAhead(days: List<Entity>, now: Instant): List<Rate> =
    days
        .flatMap { it.rates() }
        .distinctBy { it.start }
        .sortedBy { it.start }
        .filter { it.end > now }

/** The start of the cheapest [slots] half hours in a row, and their average price. */
fun cheapest(rates: List<Rate>, slots: Int = 4): Pair<Instant, Double>? =
    rates
        .windowed(slots)
        .minByOrNull { w -> w.sumOf { it.pence } }
        ?.let { w -> w.first().start to w.sumOf { it.pence } / slots }

/**
 * A Home Assistant server over its WebSocket API, following only [entities]. Reconnects for as long
 * as [run] runs.
 */
class HomeAssistant(
    private val http: OkHttpClient,
    url: String,
    private val session: Session,
    private val entities: Set<String>,
) : HomeSource {
    private val base = url.trimEnd('/')
    override val status =
        MutableStateFlow(if (session.signedIn) Status.CONNECTING else Status.SIGN_IN)
    override val states = MutableStateFlow<Map<String, Entity>>(emptyMap())
    private val ids = AtomicInteger(1)
    private val pending = ConcurrentHashMap<Int, CompletableDeferred<JsonElement>>()
    private val events = ConcurrentHashMap<Int, (JsonObject) -> Unit>()
    @Volatile private var socket: WebSocket? = null

    override suspend fun run() {
        var wait = 1_000L
        while (true) {
            if (!session.signedIn) {
                status.value = Status.SIGN_IN
                delay(500)
                continue
            }
            try {
                connect { wait = 1_000L }
            } catch (_: AuthException) {
                continue
            } catch (_: IOException) {} catch (_: TimeoutCancellationException) {}
            status.value = Status.OFFLINE
            delay(wait)
            wait = (wait * 2).coerceAtMost(30_000)
        }
    }

    private suspend fun connect(ready: () -> Unit) = coroutineScope {
        val access = session.access()
        val inbox = Channel<JsonObject>(Channel.UNLIMITED)
        val ws =
            http.newWebSocket(
                Request.Builder().url("$base/api/websocket").build(),
                object : WebSocketListener() {
                    override fun onMessage(webSocket: WebSocket, text: String) {
                        runCatching { json.parseToJsonElement(text) }
                            .getOrNull()
                            ?.let {
                                // Home Assistant may group messages in an array.
                                if (it is JsonArray) it.forEach { m -> inbox.trySend(m.jsonObject) }
                                else inbox.trySend(it.jsonObject)
                            }
                    }

                    override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
                        webSocket.close(1000, null)
                        inbox.close(IOException("closed"))
                    }

                    override fun onFailure(
                        webSocket: WebSocket,
                        t: Throwable,
                        response: Response?,
                    ) {
                        inbox.close(IOException(t))
                    }
                },
            )
        var setup: Job? = null
        try {
            withTimeout(15_000) {
                inbox.receive()
                ws.send(
                    buildJsonObject {
                        put("type", "auth")
                        put("access_token", access)
                    }
                        .toString(),
                )
                if (inbox.receive().str("type") != "auth_ok") throw IOException("Access refused")
            }
            socket = ws
            setup = launch {
                subscribe(
                    buildJsonObject {
                        put("type", "subscribe_entities")
                        putJsonArray("entity_ids") { entities.forEach { add(it) } }
                    },
                    ::onStates,
                )
                status.value = Status.ONLINE
                ready()
            }
            for (message in inbox) {
                val id = message.num("id")?.toInt() ?: continue
                when (message.str("type")) {
                    "event" -> message.obj("event")?.let { events[id]?.invoke(it) }
                    "result" -> {
                        val waiting = pending.remove(id) ?: continue
                        if (message.flag("success"))
                            waiting.complete(message["result"] ?: emptyObject)
                        else
                            waiting.completeExceptionally(
                                IOException(
                                    message.obj("error")?.str("message") ?: "Request refused",
                                ),
                            )
                    }
                }
            }
        } finally {
            socket = null
            ws.cancel()
            pending.values.forEach { it.completeExceptionally(IOException("Disconnected")) }
            pending.clear()
            events.clear()
            setup?.cancel()
        }
    }

    private fun onStates(event: JsonObject) = states.update { old ->
        val next = HashMap(old)
        event.obj("a")?.forEach { (id, v) ->
            val o = v.jsonObject
            next[id] =
                Entity(
                    id,
                    o.str("s").orEmpty(),
                    o.obj("a") ?: emptyObject,
                    instant(o.num("lc")),
                )
        }
        event.obj("c")?.forEach { (id, v) ->
            val was = next[id] ?: return@forEach
            val plus = v.jsonObject.obj("+")
            val removed = v.jsonObject.obj("-")?.strings("a").orEmpty().toSet()
            next[id] =
                was.copy(
                    state = plus?.str("s") ?: was.state,
                    attributes =
                        JsonObject(
                            was.attributes.filterKeys { it !in removed } +
                                (plus?.obj("a") ?: emptyMap()),
                        ),
                    changed = plus?.num("lc")?.let(::instant) ?: was.changed,
                )
        }
        event.strings("r").forEach { next.remove(it) }
        next
    }

    private fun instant(seconds: Double?) =
        seconds?.let { Instant.ofEpochMilli((it * 1000).toLong()) } ?: Instant.now()

    private suspend fun request(message: JsonObject, id: Int = ids.getAndIncrement()): JsonElement {
        val ws = socket ?: throw IOException("Not connected")
        val answer = CompletableDeferred<JsonElement>()
        pending[id] = answer
        try {
            if (!ws.send(JsonObject(message + ("id" to JsonPrimitive(id))).toString()))
                throw IOException("Not connected")
            return withTimeout(15_000) { answer.await() }
        } finally {
            pending.remove(id)
        }
    }

    private suspend fun subscribe(message: JsonObject, onEvent: (JsonObject) -> Unit): Int {
        val id = ids.getAndIncrement()
        events[id] = onEvent
        request(message, id)
        return id
    }

    override suspend fun call(
        domain: String,
        service: String,
        entity: String,
        data: Map<String, JsonElement>,
    ) {
        request(
            buildJsonObject {
                put("type", "call_service")
                put("domain", domain)
                put("service", service)
                put("service_data", JsonObject(data))
                putJsonObject("target") { put("entity_id", entity) }
            },
        )
    }

    override suspend fun history(entity: String, hours: Long): List<Point> {
        val now = Instant.now()
        val from = now.minusSeconds(hours * 3600)
        val result =
            request(
                buildJsonObject {
                    put("type", "history/history_during_period")
                    put("start_time", from.toString())
                    put("minimal_response", true)
                    put("no_attributes", true)
                    putJsonArray("entity_ids") { add(entity) }
                },
            )
        val changes =
            (result as JsonObject).objects(entity).map { o ->
                instant(o.num("lu") ?: o.num("lc")) to
                    o.str("s")?.toDoubleOrNull()?.takeIf { v -> v.isFinite() }
            }
        return if (changes.isEmpty()) emptyList() else average(changes, from, now)
    }

    /** Fetches a picture by the path an entity gives, which carries its own access. */
    override suspend fun image(path: String): ByteArray? =
        withContext(Dispatchers.IO) {
            runCatching {
                val url = if (path.startsWith("http")) path else base + path
                http.newCall(Request.Builder().url(url).build()).execute().use {
                    if (it.isSuccessful) it.body?.bytes() else null
                }
            }
                .getOrNull()
        }
}
