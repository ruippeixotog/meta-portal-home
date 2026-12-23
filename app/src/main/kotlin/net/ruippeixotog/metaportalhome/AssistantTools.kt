package net.ruippeixotog.metaportalhome

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.withTimeoutOrNull
import net.ruippeixotog.metaportalhome.core.assistant.tools.HomeTools
import net.ruippeixotog.metaportalhome.core.assistant.tools.Tool
import net.ruippeixotog.metaportalhome.core.assistant.tools.calendarTool
import net.ruippeixotog.metaportalhome.core.assistant.tools.dashboardTools
import net.ruippeixotog.metaportalhome.core.assistant.tools.locationTool
import net.ruippeixotog.metaportalhome.core.assistant.tools.stocksTool
import net.ruippeixotog.metaportalhome.core.assistant.tools.weatherTool
import net.ruippeixotog.metaportalhome.core.sources.CalendarEvent
import net.ruippeixotog.metaportalhome.core.sources.CalendarSource
import net.ruippeixotog.metaportalhome.core.sources.StockBoard
import net.ruippeixotog.metaportalhome.core.sources.WeatherSource

/**
 * What the assistant can do with a layout. To add a tool:
 * 1. Write a function that makes it in core's `assistant.tools` package, like [weatherTool].
 * 2. List it in [all], leaving it out of layouts without the source it needs.
 * 3. To show something next to the spoken answer, add a `Card` and draw it in `CardRow`.
 *
 * Gemini picks tools by their descriptions alone, so nothing else has to know about a new one.
 */
class AssistantTools(
    private val engine: Engine,
    private val settings: Settings,
    private val house: HomeTools?,
) {
    /** The house's tools as last read, or null until then. */
    @Volatile private var known: List<Tool>? = null

    /**
     * Whether the assistant has Home Assistant's own tools, or only the dashboard's devices. Null
     * until known, or without a Home Assistant.
     */
    val houseFull = MutableStateFlow<Boolean?>(null)

    /** Reads again what the assistant can do in the first Home Assistant. */
    suspend fun refresh() {
        if (house == null) return
        known = house.load()
        houseFull.value = house.full
    }

    suspend fun all(): List<Tool> {
        if (known == null || houseFull.value != true) withTimeoutOrNull(2_500) { refresh() }
        return house() + listOfNotNull(location(), weather(), calendar(), stocks())
    }

    private fun house(): List<Tool> =
        engine.house?.let { known ?: dashboardTools(engine.source(it)) }.orEmpty()

    private fun location(): Tool? =
        if (engine.config.demo) null else locationTool { settings.place.value }

    private fun weather(): Tool? =
        engine.sourcesOf<WeatherSource>().values.firstOrNull()?.let { weatherTool(it) }

    private fun calendar(): Tool? {
        val calendars = engine.sourcesOf<CalendarSource>()
        return if (calendars.isEmpty()) null else calendarTool { events(calendars) }
    }

    private fun stocks(): Tool? {
        val boards = engine.sourcesOf<StockBoard>().values
        return if (boards.isEmpty()) null
        else stocksTool { boards.flatMap { it.quotes.value.values }.distinctBy { it.symbol } }
    }

    /** The events that some widget shows, or null until any are read. */
    private fun events(calendars: Map<String, CalendarSource>): List<CalendarEvent>? {
        if (calendars.values.all { it.events.value == null }) return null
        return calendars
            .flatMap { (key, source) ->
                val events = source.events.value.orEmpty()
                engine.calendarChoices(key, settings.calendars.value).flatMap {
                    it.filter(events, source.calendars.value)
                }
            }
            .distinctBy { it.id }
    }
}
