package net.ruippeixotog.metaportalhome

import java.io.IOException
import java.time.Instant
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import net.ruippeixotog.metaportalhome.core.AccountType
import net.ruippeixotog.metaportalhome.core.PriceLimits
import net.ruippeixotog.metaportalhome.core.WidgetConfig
import net.ruippeixotog.metaportalhome.core.assistant.tools.Accounts
import net.ruippeixotog.metaportalhome.core.assistant.tools.HomeTools
import net.ruippeixotog.metaportalhome.core.assistant.tools.Tariff
import net.ruippeixotog.metaportalhome.core.assistant.tools.Tool
import net.ruippeixotog.metaportalhome.core.assistant.tools.calendarTool
import net.ruippeixotog.metaportalhome.core.assistant.tools.dashboardTools
import net.ruippeixotog.metaportalhome.core.assistant.tools.directionsTool
import net.ruippeixotog.metaportalhome.core.assistant.tools.electricityTool
import net.ruippeixotog.metaportalhome.core.assistant.tools.energyTools
import net.ruippeixotog.metaportalhome.core.assistant.tools.locationTool
import net.ruippeixotog.metaportalhome.core.assistant.tools.stocksTool
import net.ruippeixotog.metaportalhome.core.assistant.tools.vacuumTool
import net.ruippeixotog.metaportalhome.core.assistant.tools.videoTools
import net.ruippeixotog.metaportalhome.core.assistant.tools.weatherTool
import net.ruippeixotog.metaportalhome.core.sources.CalendarEvent
import net.ruippeixotog.metaportalhome.core.sources.CalendarSource
import net.ruippeixotog.metaportalhome.core.sources.EnergySource
import net.ruippeixotog.metaportalhome.core.sources.HomeSource
import net.ruippeixotog.metaportalhome.core.sources.StockBoard
import net.ruippeixotog.metaportalhome.core.sources.Videos
import net.ruippeixotog.metaportalhome.core.sources.WeatherSource
import net.ruippeixotog.metaportalhome.core.sources.ahead
import net.ruippeixotog.metaportalhome.core.sources.rates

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
    private val scope: CoroutineScope,
) {
    /** The house's tools as last read, or null until then. */
    @Volatile private var known: List<Tool>? = null

    /** Controls the house's vacuums, as last read. */
    @Volatile private var vacuum: Tool? = null

    /**
     * Whether the assistant has Home Assistant's own tools, or only the dashboard's devices. Null
     * until known, or without a Home Assistant.
     */
    val houseFull = MutableStateFlow<Boolean?>(null)

    /** Reads again what the assistant can do in the first Home Assistant. */
    suspend fun refresh() {
        try {
            vacuum = engine.houseSource?.let { vacuumTool(it) }
        } catch (_: IOException) {}
        if (house == null) return
        known = house.load()
        houseFull.value = house.full
    }

    /**
     * What the assistant can do now. When Home Assistant is slow to answer, its tools are the ones
     * last read, and the new ones serve the next conversation.
     */
    suspend fun all(): List<Tool> {
        val reading = scope.launch { refresh() }
        withTimeoutOrNull(if (houseFull.value == true) 1_000 else 2_500) { reading.join() }
        return house() +
            video() +
            listOfNotNull(
                location(),
                weather(),
                calendar(),
                stocks(),
                electricity(),
                directions(),
            ) +
            energy()
    }

    private fun house(): List<Tool> =
        engine.houseSource?.let { known ?: dashboardTools(it) }.orEmpty() + listOfNotNull(vacuum)

    private fun location(): Tool? =
        if (engine.config.demo) null else locationTool { settings.place.value }

    private fun weather(): Tool? =
        engine.sourcesOf<WeatherSource>().values.firstOrNull()?.let { weatherTool(it) }

    private fun calendar(): Tool? {
        val calendars =
            Accounts.of(engine.config, AccountType.GOOGLE_CALENDAR) { key -> { events(key) } }
        return if (calendars.all.isEmpty()) null else calendarTool(calendars)
    }

    private fun stocks(): Tool? {
        val boards = engine.sourcesOf<StockBoard>().values
        return if (boards.isEmpty()) null
        else stocksTool { boards.flatMap { it.quotes.value.values }.distinctBy { it.symbol } }
    }

    private fun electricity(): Tool? {
        val tariffs =
            engine.config.widgets
                .filterIsInstance<WidgetConfig.EnergyRates>()
                .distinctBy { it.source to it.today }
                .map { w ->
                    Tariff(w.title, w.limits) {
                        when (val source = engine.sources[w.source]) {
                            is EnergySource -> source.rates.value
                            is HomeSource ->
                                w.entities.mapNotNull(source.states.value::get).flatMap {
                                    it.rates()
                                }
                            else -> emptyList()
                        }.ahead(Instant.now())
                    }
                }
        val unseen =
            engine.sourcesOf<EnergySource>().filterKeys {
                engine.config.widgetsOf<WidgetConfig.EnergyRates>(it).isEmpty()
            }
        val all =
            tariffs +
                unseen.map { (key, source) ->
                    Tariff(engine.config.sources.getValue(key).title, PriceLimits()) {
                        source.rates.value.ahead(Instant.now())
                    }
                }
        return if (all.isEmpty()) null else electricityTool(all)
    }

    private fun directions(): Tool? = engine.directions?.let { directionsTool(engine.source(it)) }

    private suspend fun video(): List<Tool> =
        engine.sourcesOf<Videos>().values.firstOrNull()?.let { videoTools(it) }.orEmpty()

    /** What the first energy account can tell. */
    private fun energy(): List<Tool> =
        engine
            .sourcesOf<EnergySource>()
            .values
            .firstNotNullOfOrNull { it.account }
            ?.let { energyTools(it) }
            .orEmpty()

    /** The events of a source that some widget shows, or null until they are read. */
    private fun events(key: String): List<CalendarEvent>? {
        val source = engine.source<CalendarSource>(key)
        val events = source.events.value ?: return null
        return engine.calendarChoices(key, settings.calendars.value).flatMap {
            it.filter(events, source.calendars.value)
        }
    }
}
