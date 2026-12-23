package net.ruippeixotog.metaportalhome.core

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.add
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject

/** Something shown next to a spoken answer. */
sealed interface Card {
    data class Hours(val hours: List<WeatherReport.Hour>) : Card

    data class Days(val days: List<WeatherReport.Day>) : Card

    data class Events(val events: List<CalendarEvent>) : Card

    data class Prices(val quotes: List<Quote>) : Card
}

/**
 * What a tool did. [answer] goes to the assistant and the rest to the screen. With [ends], the
 * conversation is over.
 */
class ToolResult(
    val answer: JsonElement,
    val card: Card? = null,
    val undo: (suspend () -> Unit)? = null,
    val ends: Boolean = false,
)

/** Asks the person at the screen to allow something, and waits for the answer. */
fun interface Ask {
    suspend fun allowed(question: String): Boolean
}

/**
 * Something the assistant can do or look up. [parameters] is an OpenAPI object schema, or null when
 * it takes none. [doing] is shown while it runs, for tools that take a while.
 */
class Tool(
    val name: String,
    val description: String,
    val parameters: JsonObject? = null,
    val doing: String? = null,
    val run: suspend (args: JsonObject, ask: Ask) -> ToolResult,
)

fun failure(message: String) = ToolResult(buildJsonObject { put("error", message) })

fun parameters(vararg fields: Pair<String, JsonObject>, required: List<String> = emptyList()) =
    buildJsonObject {
        put("type", "object")
        putJsonObject("properties") { fields.forEach { (name, schema) -> put(name, schema) } }
        if (required.isNotEmpty()) putJsonArray("required") { required.forEach { add(it) } }
    }

fun field(type: String, description: String, options: Collection<String> = emptyList()) =
    buildJsonObject {
        put("type", type)
        put("description", description)
        if (options.isNotEmpty()) putJsonArray("enum") { options.forEach { add(it) } }
    }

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

fun calendarTool(zone: ZoneId = ZoneId.systemDefault(), events: () -> List<CalendarEvent>?) =
    Tool(
        "get_calendar",
        "The events in the family's calendars, from one date to another. Only the next few weeks are known. Events can't be added or changed.",
        parameters(
            "from" to field("string", "First date, as YYYY-MM-DD"),
            "to" to field("string", "Last date, as YYYY-MM-DD"),
            required = listOf("from", "to"),
        ),
    ) { args, _ ->
        val all =
            events()
                ?: return@Tool failure(
                    "The calendar isn't available. It may need signing in, in the settings",
                )
        val from =
            runCatching { LocalDate.parse(args.str("from")) }.getOrNull()
                ?: return@Tool failure("from must be a date such as 2026-01-31")
        val to = runCatching { LocalDate.parse(args.str("to")) }.getOrNull() ?: from
        val start = from.atStartOfDay(zone).toInstant()
        val end = to.plusDays(1).atStartOfDay(zone).toInstant()
        val found = all.filter { it.start < end && it.end > start }.sortedBy { it.start }.take(40)
        ToolResult(
            buildJsonArray {
                found.forEach { e ->
                    addJsonObject {
                        put("title", e.title)
                        put("calendar", e.calendar)
                        put("all_day", e.allDay)
                        put("location", e.location)
                        put("start", local(e.start, e.allDay, zone))
                        put("end", local(e.end, e.allDay, zone))
                    }
                }
            },
            Card.Events(found).takeIf { found.isNotEmpty() },
        )
    }

private fun local(time: Instant, dateOnly: Boolean, zone: ZoneId) =
    time.atZone(zone).let {
        if (dateOnly) it.toLocalDate().toString() else it.toLocalDateTime().toString()
    }

fun stocksTool(quotes: () -> List<Quote>) =
    Tool("get_stock_prices", "Today's prices of the stocks and funds on the dashboard.") { _, _ ->
        val found =
            quotes().ifEmpty {
                return@Tool failure("Prices aren't available right now")
            }
        ToolResult(
            buildJsonArray {
                found.forEach {
                    addJsonObject {
                        put("symbol", it.symbol)
                        put("name", it.name)
                        put("price", it.price)
                        put("currency", it.currency)
                        put("change_percent", it.percent)
                    }
                }
            },
            Card.Prices(found),
        )
    }

val endTool =
    Tool(
        "end_conversation",
        "Ends the conversation. Use it when the person says goodbye, thanks you, asks you to stop, or was not talking to you.",
    ) { _, _ ->
        ToolResult(buildJsonObject { put("result", "done") }, ends = true)
    }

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
