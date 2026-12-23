package net.ruippeixotog.metaportalhome.core.assistant.tools

import kotlinx.serialization.json.*
import net.ruippeixotog.metaportalhome.core.str
import net.ruippeixotog.metaportalhome.core.strings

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
        return domains.of(args.str("name")) !in everyday
    }

    fun asks(domain: String) = domain !in everyday

    private fun Map<String, String>.of(name: String?) = this[name?.trim()?.lowercase()]

    fun question(tool: String, args: JsonObject, domains: Map<String, String>): String {
        val name = args.str("name")
        val domain = args.strings("domain").firstOrNull() ?: args.str("domain") ?: domains.of(name)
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
