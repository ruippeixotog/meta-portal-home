package net.ruippeixotog.metaportalhome

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import net.ruippeixotog.metaportalhome.core.AuthException
import net.ruippeixotog.metaportalhome.core.CalendarChoice
import net.ruippeixotog.metaportalhome.core.CalendarSource
import net.ruippeixotog.metaportalhome.core.DashboardConfig
import net.ruippeixotog.metaportalhome.core.DemoCalendar
import net.ruippeixotog.metaportalhome.core.DemoHome
import net.ruippeixotog.metaportalhome.core.DemoStocks
import net.ruippeixotog.metaportalhome.core.DemoWeather
import net.ruippeixotog.metaportalhome.core.DeviceCode
import net.ruippeixotog.metaportalhome.core.DeviceLogin
import net.ruippeixotog.metaportalhome.core.GoogleCalendar
import net.ruippeixotog.metaportalhome.core.HomeAssistant
import net.ruippeixotog.metaportalhome.core.HomeAssistantLogin
import net.ruippeixotog.metaportalhome.core.HomeSource
import net.ruippeixotog.metaportalhome.core.HomeTools
import net.ruippeixotog.metaportalhome.core.LoginStep
import net.ruippeixotog.metaportalhome.core.NoNativeLogin
import net.ruippeixotog.metaportalhome.core.NotADeviceClient
import net.ruippeixotog.metaportalhome.core.OAuthLogin
import net.ruippeixotog.metaportalhome.core.OAuthService
import net.ruippeixotog.metaportalhome.core.OpenMeteo
import net.ruippeixotog.metaportalhome.core.Place
import net.ruippeixotog.metaportalhome.core.Quote
import net.ruippeixotog.metaportalhome.core.Session
import net.ruippeixotog.metaportalhome.core.SourceConfig
import net.ruippeixotog.metaportalhome.core.Status
import net.ruippeixotog.metaportalhome.core.StockRange
import net.ruippeixotog.metaportalhome.core.StockSource
import net.ruippeixotog.metaportalhome.core.Token
import net.ruippeixotog.metaportalhome.core.TokenStore
import net.ruippeixotog.metaportalhome.core.Tool
import net.ruippeixotog.metaportalhome.core.WeatherSource
import net.ruippeixotog.metaportalhome.core.WidgetConfig
import net.ruippeixotog.metaportalhome.core.YahooStocks
import net.ruippeixotog.metaportalhome.core.calendarKey
import net.ruippeixotog.metaportalhome.core.calendarTool
import net.ruippeixotog.metaportalhome.core.dashboardTools
import net.ruippeixotog.metaportalhome.core.locationTool
import net.ruippeixotog.metaportalhome.core.num
import net.ruippeixotog.metaportalhome.core.stocksTool
import net.ruippeixotog.metaportalhome.core.weatherTool
import okhttp3.OkHttpClient

/** The prices the page shows, read again every minute. */
class StockBoard(private val source: StockSource, private val symbols: Set<String>) :
    StockSource by source {
    val quotes = MutableStateFlow<Map<String, Quote>>(emptyMap())

    suspend fun run() {
        while (true) {
            for (symbol in symbols) {
                try {
                    val quote = source.quote(symbol, StockRange.DAY)
                    quotes.update { it + (symbol to quote) }
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {}
            }
            delay(60_000)
        }
    }
}

data class LoginPage(val name: String, val url: String)

/** A sign-in form drawn by the dashboard. It waits for an answer unless [busy]. */
data class LoginForm(val name: String, val step: LoginStep, val busy: Boolean = false)

private const val HOUSE = "zone.home"

/** The running sources of one layout. */
class Engine(
    val config: DashboardConfig,
    private val http: OkHttpClient,
    private val tokens: TokenStore,
    private val settings: Settings,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    val homes = HashMap<String, HomeSource>()
    val calendars = HashMap<String, CalendarSource>()
    val stocks = HashMap<String, StockBoard>()
    val weather = HashMap<String, WeatherSource>()
    private val services = HashMap<String, OAuthService>()
    private var login: Job? = null
    val loginError = MutableStateFlow<Pair<String, String>?>(null)
    /** Shown while waiting for the user to enter it on another device. */
    val loginCode = MutableStateFlow<DeviceCode?>(null)

    /** A sign-in page to show inside the dashboard, with the name of its source. */
    val loginPage = MutableStateFlow<LoginPage?>(null)
    val loginForm = MutableStateFlow<LoginForm?>(null)
    private val live = HashMap<String, Channel<suspend () -> Unit>>()
    private val answers = Channel<Map<String, String>>(Channel.CONFLATED)

    init {
        val widgets = config.pages.flatMap { it.widgets }
        for ((key, source) in config.sources) when (source) {
            is SourceConfig.HomeAssistant -> {
                val service = OAuthService.homeAssistant(source.url).also { services[key] = it }
                homes[key] =
                    if (config.demo) DemoHome(config)
                    else
                        HomeAssistant(
                                http,
                                source.url,
                                Session(http, service, tokenKey(key), tokens),
                                widgets
                                    .filter { it.source == key }
                                    .flatMap { it.entities }
                                    .toSet() + HOUSE,
                            )
                            .also { scope.launch { it.run() } }
            }
            is SourceConfig.GoogleCalendar -> {
                val service =
                    OAuthService.google(source.clientId, source.clientSecret).also {
                        services[key] = it
                    }
                val shown =
                    widgets.filterIsInstance<WidgetConfig.Calendar>().filter { it.source == key }
                // Without a widget, the idle clock still shows the next event.
                fun choices(picks: Map<String, Map<String, Boolean>>) =
                    shown.map { calendarChoice(it, picks) }.ifEmpty { listOf(CalendarChoice()) }
                calendars[key] =
                    if (config.demo) DemoCalendar()
                    else
                        GoogleCalendar(
                                http,
                                Session(http, service, tokenKey(key), tokens),
                                defaults = settings.calendarDefaults,
                                choices =
                                    settings.calendars
                                        .map(::choices)
                                        .stateIn(
                                            scope,
                                            SharingStarted.Eagerly,
                                            choices(settings.calendars.value),
                                        ),
                            )
                            .also { scope.launch { it.run() } }
            }
            is SourceConfig.Stocks -> {
                val symbols =
                    widgets
                        .filterIsInstance<WidgetConfig.Stocks>()
                        .filter { it.source == key }
                        .flatMap { w -> w.symbols.map { it.symbol } }
                        .toSet()
                stocks[key] =
                    StockBoard(if (config.demo) DemoStocks() else YahooStocks(http), symbols).also {
                        scope.launch { it.run() }
                    }
            }
            is SourceConfig.OpenMeteo ->
                weather[key] =
                    if (config.demo) DemoWeather()
                    else
                        OpenMeteo(http, Place(source.latitude, source.longitude)).also {
                            scope.launch { it.run() }
                        }
        }
    }

    init {
        // The first Home Assistant says where the sun is seen from.
        if (!config.demo)
            config.sources.keys
                .firstOrNull { it in homes }
                ?.let { key ->
                    scope.launch {
                        homes.getValue(key).states.collect { states ->
                            val at = states[HOUSE]?.attributes
                            val latitude = at?.num("latitude")
                            val longitude = at?.num("longitude")
                            if (latitude != null && longitude != null)
                                settings.setPlace(Place(latitude, longitude))
                        }
                    }
                }
    }

    /** What a calendar widget shows, given the [picks] made on this device. */
    fun calendarChoice(widget: WidgetConfig.Calendar, picks: Map<String, Map<String, Boolean>>) =
        CalendarChoice(widget.calendars, picks[config.calendarKey(widget)].orEmpty())

    private val house =
        config.sources.entries.firstNotNullOfOrNull { (key, source) ->
            (source as? SourceConfig.HomeAssistant)?.let { key to it }
        }
    private val houseTools =
        house
            ?.takeIf { !config.demo }
            ?.let { (key, source) ->
                HomeTools(
                    http,
                    source.url,
                    homes.getValue(key),
                    Session(http, services.getValue(key), tokenKey(key), tokens)::access,
                )
            }
    @Volatile private var houseKnown: List<Tool>? = null

    /**
     * Whether the assistant has Home Assistant's own tools, or only the dashboard's devices. Null
     * until known, or without a Home Assistant.
     */
    val houseFull = MutableStateFlow<Boolean?>(null)

    /** Reads again what the assistant can do in the first Home Assistant. */
    suspend fun refreshAssistant() {
        val tools = houseTools ?: return
        houseKnown = tools.load()
        houseFull.value = tools.full
    }

    /** What the assistant can do with this layout's sources. */
    suspend fun assistantTools(): List<Tool> {
        if (houseKnown == null || houseFull.value != true)
            withTimeoutOrNull(2_500) { refreshAssistant() }
        val widgets = config.pages.flatMap { it.widgets }.filterIsInstance<WidgetConfig.Calendar>()
        return buildList {
            house?.let { (key, _) -> addAll(houseKnown ?: dashboardTools(homes.getValue(key))) }
            if (!config.demo) add(locationTool { settings.place.value })
            weather.values.firstOrNull()?.let { add(weatherTool(it)) }
            if (calendars.isNotEmpty())
                add(
                    calendarTool {
                        calendars
                            .flatMap { (key, source) ->
                                val events = source.events.value ?: return@flatMap emptyList()
                                val choices =
                                    widgets
                                        .filter { it.source == key }
                                        .map { calendarChoice(it, settings.calendars.value) }
                                        .ifEmpty { listOf(CalendarChoice()) }
                                choices.flatMap { it.filter(events, source.calendars.value) }
                            }
                            .distinctBy { it.id }
                            .takeIf { calendars.values.any { it.events.value != null } }
                    },
                )
            if (stocks.isNotEmpty())
                add(
                    stocksTool {
                        stocks.values.flatMap { it.quotes.value.values }.distinctBy { it.symbol }
                    },
                )
        }
    }

    /** Tokens belong to an address, so that pointing a source elsewhere asks for a new sign-in. */
    private fun tokenKey(key: String) =
        when (val s = config.sources.getValue(key)) {
            is SourceConfig.HomeAssistant -> "homeassistant:${s.url.trimEnd('/')}"
            is SourceConfig.GoogleCalendar -> "google:$key:${s.clientId}"
            is SourceConfig.Stocks,
            is SourceConfig.OpenMeteo -> key
        }

    fun name(key: String) =
        when (val s = config.sources[key]) {
            is SourceConfig.HomeAssistant ->
                listOfNotNull("Home Assistant", s.name).joinToString(" - ")
            is SourceConfig.GoogleCalendar ->
                listOfNotNull("Google Calendar", s.name).joinToString(" - ")
            is SourceConfig.Stocks -> s.name ?: "Stocks"
            is SourceConfig.OpenMeteo -> s.name ?: "Weather"
            null -> key
        }

    fun status(key: String): StateFlow<Status>? = homes[key]?.status ?: calendars[key]?.status

    fun signIn(key: String, open: (String) -> Unit) {
        val source = config.sources[key]
        if (source is SourceConfig.GoogleCalendar && source.clientId.isEmpty()) {
            loginError.value = key to "The layout file needs a client_id for Google"
            return
        }
        login?.cancel()
        val previous = login
        login = scope.launch {
            previous?.join()
            loginError.value = null
            try {
                tokens.put(tokenKey(key), signInWith(key, open))
            } catch (e: CancellationException) {
                throw e
            } catch (e: AuthException) {
                loginError.value = key to e.message.orEmpty()
            } catch (_: Exception) {
                loginError.value = key to "Sign-in could not be completed"
            } finally {
                loginCode.value = null
                loginPage.value = null
                loginForm.value = null
            }
        }
    }

    /**
     * Home Assistant gets a form of the dashboard's own, or its web page when it asks for something
     * else. Google refuses to be shown inside an app, so it uses a code entered on a phone, or the
     * Portal's browser when the client is of the desktop type.
     */
    private suspend fun signInWith(key: String, open: (String) -> Unit): Token {
        val service = services.getValue(key)
        val source = config.sources[key]
        if (source is SourceConfig.HomeAssistant)
            return try {
                HomeAssistantLogin(http, source.url).run { step ->
                    answers.tryReceive()
                    loginForm.value = LoginForm(name(key), step)
                    answers.receive().also {
                        loginForm.value = LoginForm(name(key), step.copy(error = null), busy = true)
                    }
                }
            } catch (_: NoNativeLogin) {
                loginForm.value = null
                OAuthLogin(http, service).run { loginPage.value = LoginPage(name(key), it) }
            }
        if (service.deviceUrl != null)
            try {
                return DeviceLogin(http, service).run { loginCode.value = it }
            } catch (_: NotADeviceClient) {}
        return OAuthLogin(http, service).run { open(it) }
    }

    fun answer(values: Map<String, String>) {
        answers.trySend(values)
    }

    fun cancelSignIn() {
        login?.cancel()
    }

    fun signOut(key: String) = tokens.put(tokenKey(key), null)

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
