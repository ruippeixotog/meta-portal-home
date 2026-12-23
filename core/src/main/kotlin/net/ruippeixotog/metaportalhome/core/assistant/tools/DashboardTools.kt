package net.ruippeixotog.metaportalhome.core.assistant.tools

import java.io.IOException
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.put
import net.ruippeixotog.metaportalhome.core.num
import net.ruippeixotog.metaportalhome.core.sources.Entity
import net.ruippeixotog.metaportalhome.core.sources.HomeSource
import net.ruippeixotog.metaportalhome.core.str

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
                            mapOf("brightness_pct" to JsonPrimitive(value.coerceIn(0.0, 100.0)))
                    action == "set_temperature" && e.domain == "climate" && value != null ->
                        "set_temperature" to mapOf("temperature" to JsonPrimitive(value))
                    action == "play_pause" && e.domain == "media_player" ->
                        "media_play_pause" to emptyMap()
                    action == "turn_on" || action == "turn_off" -> action to emptyMap()
                    else -> return@Tool failure("${e.name} can't do that")
                }
            if (HomeRisk.asks(e.domain) && !ask.allowed("Run ${e.name}?"))
                return@Tool failure("The person did not allow it")
            try {
                val (_, undo) = undoable(home) { home.call(e.domain, service, e.id, data) }
                success("done", undo)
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
internal suspend fun <T> undoable(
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
