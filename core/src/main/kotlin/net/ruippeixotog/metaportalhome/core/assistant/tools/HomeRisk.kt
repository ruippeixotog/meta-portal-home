package net.ruippeixotog.metaportalhome.core.assistant.tools

import kotlinx.serialization.json.*
import net.ruippeixotog.metaportalhome.core.str
import net.ruippeixotog.metaportalhome.core.strings

/**
 * Decides which of Home Assistant's actions need a person's approval: anything not known to be
 * harmless.
 *
 * Home Assistant names its tools after the integration they belong to, as in
 * `todo__HassListAddItem`. Older versions leave out the prefix.
 */
object HomeRisk {
    private const val SEPARATOR = "__"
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
    /** Integrations whose tools act on any kind of device, so say nothing of the risk. */
    private val general = setOf("intent", "homeassistant")
    /** Tools without the prefix of an everyday kind of device. */
    private val harmless =
        Regex(
            "GetLiveContext|GetDateTime|HassGet.*|HassList.*|HassLightSet|HassMedia.*|HassSetVolume.*|HassClimate.*|HassHumidifier.*|HassFan.*|HassVacuum.*|HassStartTimer|HassCancel.*Timer.*|HassTimerStatus|HassPauseTimer|HassUnpauseTimer|HassIncreaseTimer|HassDecreaseTimer|HassNevermind|todo_get_items|calendar_get_events",
        )
    private val switching = setOf("HassTurnOn", "HassTurnOff", "HassToggle")

    fun asks(tool: String, args: JsonObject, domains: Map<String, String>): Boolean {
        val action = actionOf(tool)
        if (action !in switching) {
            val kind = tool.substringBefore(SEPARATOR, "")
            if (kind.isEmpty() || kind in general) return !harmless.matches(action)
            return kind !in everyday
        }
        val given = args.strings("domain") + listOfNotNull(args.str("domain"))
        if (given.isNotEmpty()) return given.any { it !in everyday }
        return domains.of(args.str("name")) !in everyday
    }

    fun asks(domain: String) = domain !in everyday

    /** The name of a tool without its integration. */
    fun actionOf(tool: String) = tool.substringAfter(SEPARATOR)

    private fun Map<String, String>.of(name: String?) = this[name?.trim()?.lowercase()]

    fun question(tool: String, args: JsonObject, domains: Map<String, String>): String {
        val name = args.str("name")
        val domain = args.strings("domain").firstOrNull() ?: args.str("domain") ?: domains.of(name)
        val action = actionOf(tool)
        val on = action == "HassTurnOn"
        val verb =
            when {
                action !in switching || action == "HassToggle" -> null
                domain == "lock" -> if (on) "Lock" else "Unlock"
                domain == "cover" || domain == "valve" -> if (on) "Open" else "Close"
                domain == "script" || domain == "scene" -> "Run"
                else -> if (on) "Turn on" else "Turn off"
            }
                ?: action
                    .removePrefix("Hass")
                    .replace('_', ' ')
                    .replace(Regex("(?<=[a-z])(?=[A-Z])"), " ")
                    .lowercase()
                    .replaceFirstChar { it.uppercase() }
        return "$verb ${listOfNotNull(name ?: domain?.replace('_', ' '), args.str("area")).joinToString(", ")}"
            .trim() + "?"
    }
}
