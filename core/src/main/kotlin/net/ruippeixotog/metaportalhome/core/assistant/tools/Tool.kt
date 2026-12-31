package net.ruippeixotog.metaportalhome.core.assistant.tools

import kotlinx.serialization.json.*
import net.ruippeixotog.metaportalhome.core.sources.CalendarEvent
import net.ruippeixotog.metaportalhome.core.sources.Directions
import net.ruippeixotog.metaportalhome.core.sources.Quote
import net.ruippeixotog.metaportalhome.core.sources.Video
import net.ruippeixotog.metaportalhome.core.sources.VideoFinder
import net.ruippeixotog.metaportalhome.core.sources.WeatherReport

/** Something shown next to a spoken answer. */
sealed interface Card {
    data class Hours(val hours: List<WeatherReport.Hour>) : Card

    data class Days(val days: List<WeatherReport.Day>) : Card

    data class Events(val events: List<CalendarEvent>) : Card

    /** A video that started on a [screen]. */
    data class Watching(val video: Video, val screen: String, val finder: VideoFinder) : Card

    data class Prices(val quotes: List<Quote>) : Card

    data class Way(val directions: Directions) : Card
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

/**
 * Something that needs approval. [kinds] are the kinds of device it acts on, as Home Assistant
 * names them, or empty when unknown.
 */
class Risk(val question: String, val kinds: Set<String> = emptySet())

/** Asks the person to allow something, and waits for the answer. */
fun interface Ask {
    suspend fun allowed(risk: Risk): Boolean
}

/**
 * Something the assistant can do or look up. To add one, write a function that makes it, like the
 * others in this package, and list it in the app's `AssistantTools`. [parameters] is an OpenAPI
 * object schema, or null when it takes none. [doing] is shown while it runs, for tools that take a
 * while.
 */
class Tool(
    val name: String,
    val description: String,
    val parameters: JsonObject? = null,
    val doing: String? = null,
    val run: suspend (args: JsonObject, ask: Ask) -> ToolResult,
)

fun success(message: String, undo: (suspend () -> Unit)? = null, ends: Boolean = false) =
    ToolResult(buildJsonObject { put("result", message) }, undo = undo, ends = ends)

/** Tells the assistant what went wrong, so that it can say so. */
fun failure(message: String, undo: (suspend () -> Unit)? = null) =
    ToolResult(buildJsonObject { put("error", message) }, undo = undo)

/** Tells the assistant that the person said no. */
fun refused() = failure("Not done, as they said no")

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

/** Any number of [items]. */
fun listField(description: String, items: JsonObject) = buildJsonObject {
    put("type", "array")
    put("description", description)
    put("items", items)
}
