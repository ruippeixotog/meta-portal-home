package net.ruippeixotog.metaportalhome.core

import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody

/**
 * What the assistant can do in the house. Home Assistant's Model Context Protocol server gives the
 * list, and limits it to the devices exposed to voice assistants. Without that server, the
 * assistant gets the devices on the dashboard.
 */
class HomeTools(
    http: OkHttpClient,
    url: String,
    private val home: HomeSource,
    private val access: suspend () -> String,
) {
    private val http = http.newBuilder().callTimeout(20, TimeUnit.SECONDS).build()
    private val endpoint = "${url.trimEnd('/')}/api/mcp/assist"
    @Volatile private var domains = emptyMap<String, String>()

    /** Whether [load] last found Home Assistant's own tools. */
    @Volatile
    var full = false
        private set

    suspend fun load(): List<Tool> {
        val listed =
            try {
                request("tools/list")?.arr("tools")?.mapNotNull { it as? JsonObject }
            } catch (_: IOException) {
                null
            } catch (_: AuthException) {
                null
            }
        full = listed != null
        if (listed == null) return dashboardTools(home)
        if (listed.any { it.str("name") == LIVE_CONTEXT })
            runCatching { domains = domainsIn(text(request("tools/call", call(LIVE_CONTEXT)))) }
        return listed.mapNotNull { t ->
            val name = t.str("name") ?: return@mapNotNull null
            val reads = t.obj("annotations")?.str("readOnlyHint") == "true"
            Tool(name, t.str("description") ?: name, t.obj("inputSchema")?.let(::geminiSchema)) {
                args,
                ask ->
                if (
                    !reads &&
                        HomeRisk.asks(name, args, domains) &&
                        !ask.allowed(HomeRisk.question(name, args, domains))
                )
                    return@Tool failure("The person did not allow it")
                val result =
                    try {
                        undoable(home) { request("tools/call", call(name, args)) }
                    } catch (_: IOException) {
                        return@Tool failure("Home Assistant can't be reached")
                    } catch (_: AuthException) {
                        return@Tool failure("Home Assistant needs signing in, in the settings")
                    }
                ToolResult(
                    buildJsonObject {
                        put(
                            if (result.first?.str("isError") == "true") "error" else "result",
                            text(result.first),
                        )
                    },
                    undo = result.second,
                )
            }
        }
    }

    private fun call(name: String, args: JsonObject = JsonObject(emptyMap())) = buildJsonObject {
        put("name", name)
        put("arguments", args)
    }

    private fun text(result: JsonObject?) =
        result
            ?.arr("content")
            .orEmpty()
            .mapNotNull { (it as? JsonObject)?.str("text") }
            .joinToString("\n")

    /** Null when this Home Assistant has no such server, or keeps it from this user. */
    private suspend fun request(method: String, params: JsonObject? = null): JsonObject? {
        val token = access()
        val body = buildJsonObject {
            put("jsonrpc", "2.0")
            put("id", 1)
            put("method", method)
            params?.let { put("params", it) }
        }
            .toString()
        val request =
            Request.Builder()
                .url(endpoint)
                .header("Authorization", "Bearer $token")
                .header("Accept", "application/json")
                .post(body.toRequestBody("application/json".toMediaType()))
                .build()
        return withContext(Dispatchers.IO) {
            http.newCall(request).execute().use { response ->
                if (response.code in setOf(401, 403, 404, 405)) return@use null
                if (!response.isSuccessful)
                    throw IOException("Home Assistant returned ${response.code}")
                val answer = runCatching {
                    json.parseToJsonElement(response.body!!.string()).jsonObject
                }
                    .getOrElse { throw IOException("Unexpected answer") }
                answer.obj("error")?.let { throw IOException(it.str("message")) }
                answer.obj("result") ?: JsonObject(emptyMap())
            }
        }
    }

    companion object {
        private const val LIVE_CONTEXT = "GetLiveContext"

        /**
         * Each device's kind by its lower-case name, from the text of Home Assistant's live
         * context.
         */
        fun domainsIn(context: String): Map<String, String> {
            val text =
                runCatching { json.parseToJsonElement(context).jsonObject.str("result") }
                    .getOrNull() ?: context
            return Regex("""names:\s*(.+)\n\s*domain:\s*'?(\w+)""")
                .findAll(text)
                .flatMap { m ->
                    val names = m.groupValues[1].trim().trim('\'', '"')
                    (names.split(',') + names).map { it.trim().lowercase() to m.groupValues[2] }
                }
                .toMap()
        }
    }
}

/**
 * Decides which of Home Assistant's actions need a person's approval: anything not known to be
 * harmless.
 */
object HomeRisk {
    private val everyday =
        setOf(
            "light",
            "switch",
            "fan",
            "media_player",
            "climate",
            "humidifier",
            "vacuum",
            "input_boolean",
            "todo",
            "water_heater",
        )
    private val harmless =
        Regex(
            "GetLiveContext|GetDateTime|HassGet.*|HassList.*|HassLightSet|HassMedia.*|HassSetVolume.*|HassClimate.*|HassHumidifier.*|HassFan.*|HassVacuum.*|HassStartTimer|HassCancel.*Timer.*|HassTimerStatus|HassPauseTimer|HassUnpauseTimer|HassIncreaseTimer|HassDecreaseTimer|HassNevermind|todo_get_items|calendar_get_events",
        )
    private val switching = setOf("HassTurnOn", "HassTurnOff", "HassToggle")

    fun asks(tool: String, args: JsonObject, domains: Map<String, String>): Boolean {
        if (harmless.matches(tool)) return false
        if (tool !in switching) return true
        val given = args.strings("domain") + listOfNotNull(args.str("domain"))
        if (given.isNotEmpty()) return given.any { it !in everyday }
        return domains[args.str("name")?.trim()?.lowercase()] !in everyday
    }

    fun asks(domain: String) = domain !in everyday

    fun question(tool: String, args: JsonObject, domains: Map<String, String>): String {
        val name = args.str("name")
        val domain =
            args.strings("domain").firstOrNull()
                ?: args.str("domain")
                ?: domains[name?.trim()?.lowercase()]
        val on = tool == "HassTurnOn"
        val verb =
            when {
                tool !in switching || tool == "HassToggle" -> null
                domain == "lock" -> if (on) "Lock" else "Unlock"
                domain == "cover" || domain == "valve" -> if (on) "Open" else "Close"
                domain == "script" || domain == "scene" -> "Run"
                else -> if (on) "Turn on" else "Turn off"
            }
                ?: tool
                    .removePrefix("Hass")
                    .replace('_', ' ')
                    .replace(Regex("(?<=[a-z])(?=[A-Z])"), " ")
                    .lowercase()
                    .replaceFirstChar { it.uppercase() }
        return "$verb ${listOfNotNull(name ?: domain?.replace('_', ' '), args.str("area")).joinToString(", ")}"
            .trim() + "?"
    }
}

/** Tools for the devices a dashboard follows. */
fun dashboardTools(home: HomeSource): List<Tool> {
    val kinds =
        setOf("light", "switch", "climate", "media_player", "scene", "script", "button", "fan")
    val devices = home.states.value.values.filter { it.domain in kinds }.sortedBy { it.id }
    val state =
        Tool(
            "get_home_state",
            "The devices and sensors at home, with their names, IDs and present states.",
        ) { _, _ ->
            ToolResult(
                buildJsonArray {
                    home.states.value.values
                        .filter { it.domain != "zone" }
                        .forEach { e ->
                            addJsonObject {
                                put("entity", e.id)
                                put("name", e.name)
                                put("state", e.state)
                                put("unit", e.attributes.str("unit_of_measurement"))
                                put(
                                    "brightness_percent",
                                    e.attributes.num("brightness")?.let { Math.round(it / 2.55) },
                                )
                                put("temperature", e.attributes.num("temperature"))
                                put("current_temperature", e.attributes.num("current_temperature"))
                                put("playing", e.attributes.str("media_title"))
                            }
                        }
                },
            )
        }
    if (devices.isEmpty()) return listOf(state)
    val control =
        Tool(
            "control_device",
            "Controls one device at home. Devices: ${devices.joinToString("; ") { "${it.id} is ${it.name}" }}",
            parameters(
                "entity" to field("string", "The device", devices.map { it.id }),
                "action" to
                    field(
                        "string",
                        "What to do. run is for scenes, scripts and buttons",
                        listOf(
                            "turn_on",
                            "turn_off",
                            "set_brightness",
                            "set_temperature",
                            "play_pause",
                            "run",
                        ),
                    ),
                "value" to field("number", "The brightness in percent, or the temperature"),
                required = listOf("entity", "action"),
            ),
        ) { args, ask ->
            val e =
                home.states.value[args.str("entity")]?.takeIf { it.domain in kinds }
                    ?: return@Tool failure("There is no such device")
            val value = args.num("value")
            val action = args.str("action")
            val (service, data) =
                when {
                    action == "run" || e.domain in setOf("scene", "script", "button") ->
                        (if (e.domain == "button") "press" else "turn_on") to emptyMap()
                    action == "set_brightness" && e.domain == "light" && value != null ->
                        "turn_on" to
                            mapOf<String, JsonElement>(
                                "brightness_pct" to JsonPrimitive(value.coerceIn(0.0, 100.0)),
                            )
                    action == "set_temperature" && e.domain == "climate" && value != null ->
                        "set_temperature" to
                            mapOf<String, JsonElement>("temperature" to JsonPrimitive(value))
                    action == "play_pause" && e.domain == "media_player" ->
                        "media_play_pause" to emptyMap()
                    action == "turn_on" || action == "turn_off" -> action to emptyMap()
                    else -> return@Tool failure("${e.name} can't do that")
                }
            if (HomeRisk.asks(e.domain) && !ask.allowed("Run ${e.name}?"))
                return@Tool failure("The person did not allow it")
            try {
                val (_, undo) = undoable(home) { home.call(e.domain, service, e.id, data) }
                ToolResult(buildJsonObject { put("result", "done") }, undo = undo)
            } catch (error: IOException) {
                failure(error.message ?: "Home Assistant can't be reached")
            }
        }
    return listOf(state, control)
}

/**
 * Runs [action], and gives a way to put back the lights and switches of the dashboard that it
 * changed.
 */
private suspend fun <T> undoable(
    home: HomeSource,
    action: suspend () -> T,
): Pair<T, (suspend () -> Unit)?> {
    fun Entity.setting() = state to attributes.num("brightness")
    fun changed(before: Map<String, Entity>) =
        home.states.value.values.mapNotNull { now ->
            before[now.id]?.takeIf {
                it.available &&
                    it.domain in setOf("light", "switch") &&
                    it.setting() != now.setting()
            }
        }
    val before = home.states.value
    val result = action()
    withTimeoutOrNull(1_200) { home.states.first { changed(before).isNotEmpty() } }
    val old =
        changed(before).ifEmpty {
            return result to null
        }
    return result to
        {
            old.forEach { e ->
                val level =
                    e.attributes.num("brightness")?.takeIf {
                        e.domain == "light" && e.state == "on"
                    }
                home.call(
                    e.domain,
                    if (e.state == "on") "turn_on" else "turn_off",
                    e.id,
                    if (level == null) emptyMap()
                    else mapOf("brightness" to JsonPrimitive(level.toInt())),
                )
            }
        }
}
