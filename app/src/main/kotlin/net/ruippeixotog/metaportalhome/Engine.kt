package net.ruippeixotog.metaportalhome

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import net.ruippeixotog.metaportalhome.core.DashboardConfig
import net.ruippeixotog.metaportalhome.core.Place
import net.ruippeixotog.metaportalhome.core.SourceConfig
import net.ruippeixotog.metaportalhome.core.TokenStore
import net.ruippeixotog.metaportalhome.core.WidgetConfig
import net.ruippeixotog.metaportalhome.core.assistant.tools.HomeTools
import net.ruippeixotog.metaportalhome.core.calendarKey
import net.ruippeixotog.metaportalhome.core.num
import net.ruippeixotog.metaportalhome.core.sources.CalendarChoice
import net.ruippeixotog.metaportalhome.core.sources.CastScreen
import net.ruippeixotog.metaportalhome.core.sources.DemoCalendar
import net.ruippeixotog.metaportalhome.core.sources.DemoDirections
import net.ruippeixotog.metaportalhome.core.sources.DemoEnergy
import net.ruippeixotog.metaportalhome.core.sources.DemoHome
import net.ruippeixotog.metaportalhome.core.sources.DemoMusic
import net.ruippeixotog.metaportalhome.core.sources.DemoScreen
import net.ruippeixotog.metaportalhome.core.sources.DemoStocks
import net.ruippeixotog.metaportalhome.core.sources.DemoVideos
import net.ruippeixotog.metaportalhome.core.sources.DemoWeather
import net.ruippeixotog.metaportalhome.core.sources.DirectionsSource
import net.ruippeixotog.metaportalhome.core.sources.GoogleCalendar
import net.ruippeixotog.metaportalhome.core.sources.HomeAssistant
import net.ruippeixotog.metaportalhome.core.sources.HomeSource
import net.ruippeixotog.metaportalhome.core.sources.Octopus
import net.ruippeixotog.metaportalhome.core.sources.OpenMeteo
import net.ruippeixotog.metaportalhome.core.sources.Source
import net.ruippeixotog.metaportalhome.core.sources.Spotify
import net.ruippeixotog.metaportalhome.core.sources.StockBoard
import net.ruippeixotog.metaportalhome.core.sources.Tfl
import net.ruippeixotog.metaportalhome.core.sources.VideoScreen
import net.ruippeixotog.metaportalhome.core.sources.Videos
import net.ruippeixotog.metaportalhome.core.sources.VolumeScale
import net.ruippeixotog.metaportalhome.core.sources.YahooStocks
import net.ruippeixotog.metaportalhome.core.sources.YouTube
import okhttp3.OkHttpClient

private const val HOUSE_ZONE = "zone.home"

/** The calendars picked on this device, by widget and then by calendar. */
typealias CalendarPicks = Map<String, Map<String, Boolean>>

/** The running sources of one layout. */
class Engine(
    val config: DashboardConfig,
    private val http: OkHttpClient,
    tokens: TokenStore,
    private val settings: Settings,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    val login = Login(config, http, tokens, scope)

    /**
     * The first Home Assistant. The assistant controls it, and its home is where the sun is seen
     * from.
     */
    val house: String? =
        config.sources.entries.firstOrNull { it.value is SourceConfig.HomeAssistant }?.key

    /** By their names in the layout. */
    val sources: Map<String, Source> =
        config.sources.mapValuesTo(HashMap()) { (key, source) -> create(key, source) }

    val houseSource: HomeSource? = house?.let { source(it) }

    /** The first source of directions. The assistant uses it, and so do events with a location. */
    val directions: String? = sourcesOf<DirectionsSource>().keys.firstOrNull()

    val assistantTools = AssistantTools(this, settings, houseTools(), scope)

    private val live = HashMap<String, Channel<suspend () -> Unit>>()

    init {
        for (source in sources.values) scope.launch { source.run() }
        if (houseSource != null && !config.demo) scope.launch { followPlace(houseSource) }
    }

    private fun create(key: String, source: SourceConfig): Source =
        when (source) {
            is SourceConfig.HomeAssistant ->
                if (config.demo) DemoHome(config)
                else {
                    val entities = config.widgetsOf<WidgetConfig>(key).flatMap { it.entities }
                    val screens =
                        config.sources.values
                            .filterIsInstance<SourceConfig.YouTube>()
                            .flatMap { it.screens }
                            .takeIf { key == house }
                            .orEmpty()
                    val followed =
                        entities.toSet() + screens + source.cleanTwice.values + HOUSE_ZONE
                    HomeAssistant(
                        http,
                        source.url,
                        login.session(key),
                        followed,
                        source.cleanTwice,
                    )
                }
            is SourceConfig.GoogleCalendar ->
                if (config.demo) DemoCalendar()
                else
                    GoogleCalendar(
                        http,
                        login.session(key),
                        defaults = settings.calendarDefaults,
                        choices =
                            settings.calendars
                                .map { calendarChoices(key, it) }
                                .stateIn(
                                    scope,
                                    SharingStarted.Eagerly,
                                    calendarChoices(key, settings.calendars.value),
                                ),
                    )
            is SourceConfig.Stocks -> {
                val shown = config.widgetsOf<WidgetConfig.Stocks>(key).flatMap { it.symbols }
                StockBoard(
                    if (config.demo) DemoStocks() else YahooStocks(http),
                    shown.map { it.symbol }.toSet(),
                )
            }
            is SourceConfig.Spotify ->
                if (config.demo) DemoMusic()
                else Spotify(http, login.session(key), source.speaker, source.maxVolume)
            is SourceConfig.Octopus ->
                if (config.demo) DemoEnergy()
                else Octopus(http, source.apiKey, source.accountNumber, source.tariff)
            is SourceConfig.OpenMeteo ->
                if (config.demo) DemoWeather()
                else OpenMeteo(http, Place(source.latitude, source.longitude))
            is SourceConfig.Tfl ->
                if (config.demo) DemoDirections(source.places.keys)
                else
                    Tfl(
                        http,
                        { source.home ?: settings.place.value?.run { "$latitude,$longitude" } },
                        source.places,
                        config
                            .widgetsOf<WidgetConfig.Directions>(key)
                            .flatMap { it.shown(source.places.keys) }
                            .toSet(),
                    )
            is SourceConfig.YouTube ->
                Videos(
                    if (config.demo) DemoVideos() else YouTube(http, source.apiKey),
                    lazy { screens(source) },
                )
        }

    private fun screens(source: SourceConfig.YouTube): List<VideoScreen> =
        if (config.demo) listOf(DemoScreen("Living room TV"), DemoScreen("Bedroom TV"))
        else
            source.screens.map {
                val scale = source.maxVolume[it]?.let(::VolumeScale) ?: VolumeScale()
                CastScreen(checkNotNull(houseSource), it, scale)
            }

    inline fun <reified S : Source> source(key: String): S = sources.getValue(key) as S

    inline fun <reified S : Source> sourcesOf(): Map<String, S> = buildMap {
        for ((key, source) in sources) if (source is S) put(key, source)
    }

    private fun houseTools(): HomeTools? {
        val key = house?.takeIf { !config.demo } ?: return null
        val source = config.sources.getValue(key) as SourceConfig.HomeAssistant
        return HomeTools(http, source.url, source<HomeSource>(key), login.session(key)::access)
    }

    private suspend fun followPlace(home: HomeSource) {
        home.states.collect { states ->
            val at = states[HOUSE_ZONE]?.attributes
            val latitude = at?.num("latitude")
            val longitude = at?.num("longitude")
            if (latitude != null && longitude != null) settings.setPlace(Place(latitude, longitude))
        }
    }

    /** What a calendar widget shows, given the [picks] made on this device. */
    fun calendarChoice(widget: WidgetConfig.Calendar, picks: CalendarPicks) =
        CalendarChoice(widget.calendars, picks[config.calendarKey(widget)].orEmpty())

    /**
     * What all of a source's widgets show. Without any, the idle clock still shows the next event.
     */
    fun calendarChoices(source: String, picks: CalendarPicks): List<CalendarChoice> =
        config
            .widgetsOf<WidgetConfig.Calendar>(source)
            .map { calendarChoice(it, picks) }
            .ifEmpty { listOf(CalendarChoice()) }

    /** Runs a control's request, which keeps going if the control leaves the screen. */
    fun act(block: suspend () -> Unit) {
        scope.launch { runCatching { block() } }
    }

    /**
     * Runs a stream of requests for one control, such as those of a drag. A request waits for the
     * one before it, and only the newest is kept waiting, so a slow device is never behind by more
     * than one.
     */
    fun actLive(control: String, block: suspend () -> Unit) {
        live
            .getOrPut(control) {
                Channel<suspend () -> Unit>(Channel.CONFLATED).also { waiting ->
                    scope.launch {
                        for (request in waiting) {
                            withTimeoutOrNull(1_500) { runCatching { request() } }
                            delay(120)
                        }
                    }
                }
            }
            .trySend(block)
    }

    fun close() = scope.cancel()
}
