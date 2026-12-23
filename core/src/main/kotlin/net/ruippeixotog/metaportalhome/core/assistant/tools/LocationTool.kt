package net.ruippeixotog.metaportalhome.core.assistant.tools

import kotlinx.serialization.json.*
import net.ruippeixotog.metaportalhome.core.Place

fun locationTool(home: () -> Place?) =
    Tool("get_location", "The coordinates of this home, where the people speaking to you are.") {
        _,
        _ ->
        val at =
            home()
                ?: return@Tool failure(
                    "The home's location isn't known. It comes from the Home zone in Home Assistant",
                )
        ToolResult(
            buildJsonObject {
                put("latitude", at.latitude)
                put("longitude", at.longitude)
            },
        )
    }
