package net.ruippeixotog.metaportalhome.core.assistant.tools

import java.time.ZoneId
import kotlinx.serialization.json.*
import net.ruippeixotog.metaportalhome.core.sources.WeatherSource
import net.ruippeixotog.metaportalhome.core.str

fun weatherTool(source: WeatherSource, zone: ZoneId = ZoneId.systemDefault()) =
    Tool(
        "get_weather",
        "The weather at home: now, each hour of the next day, and each of the next seven days. Use it for any question about the weather at home.",
        parameters(
            "view" to
                field(
                    "string",
                    "What to show on the screen: hours for today, or days for tomorrow and later",
                    listOf("hours", "days"),
                ),
            required = listOf("view"),
        ),
    ) { args, _ ->
        val report =
            source.report.value ?: return@Tool failure("The weather isn't available right now")
        ToolResult(
            buildJsonObject {
                putJsonObject("now") {
                    put("sky", report.now.sky.label)
                    put("temperature_c", report.now.temperature)
                    put("feels_like_c", report.now.feelsLike)
                    put("humidity_percent", report.now.humidity)
                    put("wind_kmh", report.now.wind)
                }
                putJsonArray("hours") {
                    report.hours.forEach {
                        addJsonObject {
                            put("time", it.time.atZone(zone).toLocalDateTime().toString())
                            put("sky", it.sky.label)
                            put("temperature_c", it.temperature)
                            put("rain_percent", it.rainChance)
                        }
                    }
                }
                putJsonArray("days") {
                    report.days.forEach {
                        addJsonObject {
                            put("date", it.date.toString())
                            put("sky", it.sky.label)
                            put("high_c", it.high)
                            put("low_c", it.low)
                            put("rain_percent", it.rainChance)
                        }
                    }
                }
            },
            if (args.str("view") == "days") Card.Days(report.days) else Card.Hours(report.hours),
        )
    }
