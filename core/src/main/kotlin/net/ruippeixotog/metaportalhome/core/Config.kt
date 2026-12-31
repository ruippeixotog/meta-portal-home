package net.ruippeixotog.metaportalhome.core

import com.charleskorn.kaml.PolymorphismStyle
import com.charleskorn.kaml.Yaml
import com.charleskorn.kaml.YamlConfiguration
import com.charleskorn.kaml.YamlException
import java.time.LocalTime
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import net.ruippeixotog.metaportalhome.core.assistant.Accent
import net.ruippeixotog.metaportalhome.core.assistant.Voices
import net.ruippeixotog.metaportalhome.core.assistant.WakePhrases
import net.ruippeixotog.metaportalhome.core.assistant.tools.HomeRisk
import net.ruippeixotog.metaportalhome.core.sources.GoogleCalendar
import net.ruippeixotog.metaportalhome.core.sources.HomeAssistant
import net.ruippeixotog.metaportalhome.core.sources.Octopus
import net.ruippeixotog.metaportalhome.core.sources.OpenMeteo

/**
 * The dashboard as written in YAML. Independent of any device: each backend decides how to draw it.
 */
@Serializable
data class DashboardConfig(
    val theme: ThemeMode = ThemeMode.AUTO,
    val background: Background = Background.MIRAMAR,
    val idle: IdleConfig = IdleConfig(),
    /** Shows sample data for every source, without connecting to anything. */
    val demo: Boolean = false,
    val assistant: AssistantConfig = AssistantConfig(),
    val sources: Map<String, SourceConfig> = emptyMap(),
    val pages: List<PageConfig>,
) {
    val widgets: List<WidgetConfig>
        get() = pages.flatMap { it.widgets }

    /** The sources that are accounts of a [type], by key. */
    fun accounts(type: AccountType): Map<String, SourceConfig> = sources.filterValues {
        it.account == type
    }

    /** The key of the source of one type, or none when there are several. */
    private inline fun <reified S : SourceConfig> onlySource(): List<String> =
        listOfNotNull(sources.filterValues { it is S }.keys.singleOrNull())

    /** The idle clock shows the weather of the first of these that knows it. */
    val idleWeather: List<String>
        get() = idle.weather ?: onlySource<SourceConfig.OpenMeteo>()

    /** The idle clock shows the earliest of the next events of these. */
    val idleNextEvent: List<String>
        get() = idle.nextEvent ?: onlySource<SourceConfig.GoogleCalendar>()

    /** The idle clock shows the song of the first of these that is playing. */
    val idleNowPlaying: List<String>
        get() = idle.nowPlaying ?: onlySource<SourceConfig.Spotify>()

    /** The widgets of one kind that read from a source. */
    inline fun <reified W : WidgetConfig> widgetsOf(source: String): List<W> =
        widgets.filterIsInstance<W>().filter { it.source == source }
}

@Serializable
enum class ThemeMode {
    @SerialName("auto") AUTO,
    @SerialName("light") LIGHT,
    @SerialName("dark") DARK,
}

@Serializable
enum class Background {
    @SerialName("miramar") MIRAMAR,
    @SerialName("london") LONDON,
    @SerialName("plain") PLAIN,
}

/**
 * The idle clock appears after [after] minutes without a touch; the screen is dimmed from
 * [nightFrom] to [nightTo]. [weather], [nextEvent] and [nowPlaying] are the keys of the sources for
 * what it shows under the time. Null stands for the only source of the right type, or for none if
 * there are several.
 */
@Serializable
data class IdleConfig(
    val after: Int = 5,
    @SerialName("night_from") val nightFrom: String = "22:30",
    @SerialName("night_to") val nightTo: String = "07:00",
    val weather: List<String>? = null,
    @SerialName("next_event") val nextEvent: List<String>? = null,
    @SerialName("now_playing") val nowPlaying: List<String>? = null,
)

/** How a person can approve a risky action of the assistant. */
@Serializable
enum class Approval {
    /** Only by pressing Yes on the screen. */
    @SerialName("touch") TOUCH,
    /** Aloud, or by touch. */
    @SerialName("voice") VOICE,
}

/** The types of source that belong to a person, named as in the layout. */
@Serializable
enum class AccountType {
    @SerialName("google_calendar") GOOGLE_CALENDAR,
    @SerialName("spotify") SPOTIFY,
}

/**
 * The voice assistant. A key entered on the device wins over [geminiKey]. Any of [wakePhrases]
 * starts a conversation, and any of [stopPhrases] ends it. What was said in the last [remember]
 * minutes is known to a new conversation. [searchModel] answers web questions when the key doesn't
 * let [model] search. Both must be models of the Gemini Live API. [approval] is how risky actions
 * are approved, except on the kinds of device in [approvalOverrides], which are named as in Home
 * Assistant. [defaultAccounts] are the keys of the sources to use when a request doesn't say whose.
 * [voice] is one of the [Voices], and [accent] is how it speaks English.
 */
@Serializable
data class AssistantConfig(
    @SerialName("gemini_key") val geminiKey: String = "",
    @SerialName("wake_phrases") val wakePhrases: List<String> = listOf("Hey Portal"),
    @SerialName("stop_phrases")
    val stopPhrases: List<String> = listOf("Thank you", "Thanks", "OK", "Obrigado", "Obrigada"),
    val remember: Int = 5,
    val model: String = "gemini-4-live",
    @SerialName("search_model") val searchModel: String = "gemini-live-1",
    val approval: Approval = Approval.TOUCH,
    @SerialName("approval_overrides") val approvalOverrides: Map<String, Approval> = emptyMap(),
    @SerialName("default_accounts") val defaultAccounts: Map<AccountType, String> = emptyMap(),
    val voice: String = "Zephyr",
    val accent: Accent = Accent.BRITISH,
) {
    /**
     * How to approve an action on some [kinds] of device: by touch if any of them needs it. An
     * action on unknown kinds could be on any, so every override counts.
     */
    fun approvalOf(kinds: Set<String>): Approval {
        val ways =
            if (kinds.isEmpty()) approvalOverrides.values + approval
            else kinds.map { approvalOverrides[it] ?: approval }
        return if (Approval.TOUCH in ways) Approval.TOUCH else Approval.VOICE
    }
}

@Serializable
sealed interface SourceConfig {
    /** Tells apart sources of the same kind. */
    val name: String?

    /** What the screen calls the source. */
    val title: String

    /** Null for sources that belong to nobody in particular. */
    val account: AccountType?
        get() = null

    @Serializable
    @SerialName("homeassistant")
    data class HomeAssistant(
        override val name: String? = null,
        val url: String,
        /** The switch that makes each vacuum go over everything twice, by the vacuum's entity. */
        @SerialName("clean_twice") val cleanTwice: Map<String, String> = emptyMap(),
    ) : SourceConfig {
        override val title
            get() = listOfNotNull("Home Assistant", name).joinToString(" - ")
    }

    @Serializable
    @SerialName("google_calendar")
    data class GoogleCalendar(
        override val name: String? = null,
        @SerialName("client_id") val clientId: String = "",
        @SerialName("client_secret") val clientSecret: String = "",
    ) : SourceConfig {
        override val title
            get() = listOfNotNull("Google Calendar", name).joinToString(" - ")

        override val account
            get() = AccountType.GOOGLE_CALENDAR
    }

    @Serializable
    @SerialName("stocks")
    data class Stocks(override val name: String? = null) : SourceConfig {
        override val title
            get() = name ?: "Stocks"
    }

    /**
     * Music starts on [speaker] when nothing has played yet. [maxVolume] is the loudest that
     * speakers may go, by their names. [phonePage] is the address of a copy of `docs/sign-in.html`,
     * for signing in on a phone.
     */
    @Serializable
    @SerialName("spotify")
    data class Spotify(
        override val name: String? = null,
        @SerialName("client_id") val clientId: String = "",
        val speaker: String? = null,
        @SerialName("max_volume") val maxVolume: Map<String, Int> = emptyMap(),
        @SerialName("phone_page") val phonePage: String? = null,
    ) : SourceConfig {
        override val title
            get() = listOfNotNull("Spotify", name).joinToString(" - ")

        override val account
            get() = AccountType.SPOTIFY
    }

    /**
     * Octopus Energy. The [apiKey] opens the customer's account, which is their first unless
     * [accountNumber] says which. Without a key, only the prices of a [tariff] are known.
     */
    @Serializable
    @SerialName("octopus")
    data class Octopus(
        override val name: String? = null,
        @SerialName("api_key") val apiKey: String = "",
        @SerialName("account") val accountNumber: String? = null,
        val tariff: String? = null,
    ) : SourceConfig {
        override val title
            get() = listOfNotNull("Octopus Energy", name).joinToString(" - ")
    }

    /** Weather forecasts for one place. */
    @Serializable
    @SerialName("open_meteo")
    data class OpenMeteo(
        override val name: String? = null,
        val latitude: Double,
        val longitude: Double,
    ) : SourceConfig {
        override val title
            get() = name ?: "Weather"
    }

    /**
     * Public transport in London. [home] and each of the [places], by their names, are an address,
     * a postcode, a station, or a latitude and longitude. Without [home], it is where the first
     * Home Assistant says.
     */
    @Serializable
    @SerialName("tfl")
    data class Tfl(
        override val name: String? = null,
        val home: String? = null,
        val places: Map<String, String> = emptyMap(),
    ) : SourceConfig {
        override val title
            get() = name ?: "Transport for London"
    }

    /**
     * Videos from YouTube, found with a key for its Data API. They play on [screens], which are
     * Google Cast devices of the first Home Assistant, by their entities. [maxVolume] is the
     * loudest that some of them may go.
     */
    @Serializable
    @SerialName("youtube")
    data class YouTube(
        override val name: String? = null,
        @SerialName("api_key") val apiKey: String = "",
        val screens: List<String> = emptyList(),
        @SerialName("max_volume") val maxVolume: Map<String, Int> = emptyMap(),
    ) : SourceConfig {
        override val title
            get() = listOfNotNull("YouTube", name).joinToString(" - ")
    }
}

@Serializable
data class PageConfig(
    val title: String,
    val grid: GridSize = GridSize(),
    val widgets: List<WidgetConfig>,
)

@Serializable data class GridSize(val columns: Int = 12, val rows: Int = 8)

@Serializable data class EntityRef(val entity: String, val name: String? = null)

@Serializable data class StockRef(val symbol: String, val name: String? = null)

@Serializable
enum class CalendarView {
    @SerialName("today") TODAY,
    @SerialName("week") WEEK,
    /** The next seven days as one list. */
    @SerialName("agenda") AGENDA,
}

/** How expensive electricity is. */
enum class PriceLevel {
    /** Free, or paid to use it. */
    NEGATIVE,
    LOW,
    MEDIUM,
    HIGH,
}

/** The prices, in pence per kWh, above which electricity is [medium] and [high]. */
@Serializable
data class PriceLimits(val medium: Double = 20.0, val high: Double = 30.0) {
    fun levelOf(pence: Double): PriceLevel =
        when {
            pence <= 0 -> PriceLevel.NEGATIVE
            pence > high -> PriceLevel.HIGH
            pence > medium -> PriceLevel.MEDIUM
            else -> PriceLevel.LOW
        }
}

@Serializable
sealed interface WidgetConfig {
    /** Column and row of the top left cell. */
    val at: List<Int>
    /** Columns and rows covered. */
    val size: List<Int>
    val source: String?
    val entities: List<String>
        get() = emptyList()

    @Serializable
    @SerialName("clock")
    data class Clock(override val at: List<Int>, override val size: List<Int>) : WidgetConfig {
        override val source: String?
            get() = null
    }

    @Serializable
    @SerialName("weather")
    data class Weather(
        override val at: List<Int>,
        override val size: List<Int>,
        override val source: String,
        val name: String? = null,
    ) : WidgetConfig

    @Serializable
    @SerialName("light")
    data class Light(
        override val at: List<Int>,
        override val size: List<Int>,
        override val source: String,
        val entity: String,
        val name: String? = null,
    ) : WidgetConfig {
        override val entities
            get() = listOf(entity)
    }

    @Serializable
    @SerialName("switch")
    data class Switch(
        override val at: List<Int>,
        override val size: List<Int>,
        override val source: String,
        val entity: String,
        val name: String? = null,
        val icon: String? = null,
        /** A power sensor shown under the name. */
        val power: String? = null,
    ) : WidgetConfig {
        override val entities
            get() = listOfNotNull(entity, power)
    }

    @Serializable
    @SerialName("sensors")
    data class Sensors(
        override val at: List<Int>,
        override val size: List<Int>,
        override val source: String,
        val title: String,
        val items: List<EntityRef>,
    ) : WidgetConfig {
        override val entities
            get() = items.map { it.entity }
    }

    @Serializable
    @SerialName("climate")
    data class Climate(
        override val at: List<Int>,
        override val size: List<Int>,
        override val source: String,
        val entity: String,
        val name: String? = null,
    ) : WidgetConfig {
        override val entities
            get() = listOf(entity)
    }

    @Serializable
    @SerialName("media")
    data class Media(
        override val at: List<Int>,
        override val size: List<Int>,
        override val source: String,
        val entity: String,
        val name: String? = null,
    ) : WidgetConfig {
        override val entities
            get() = listOf(entity)
    }

    /** A robot vacuum. [map] is an image of the home, and [battery] a sensor with its charge. */
    @Serializable
    @SerialName("vacuum")
    data class Vacuum(
        override val at: List<Int>,
        override val size: List<Int>,
        override val source: String,
        val entity: String,
        val name: String? = null,
        val map: String? = null,
        val battery: String? = null,
    ) : WidgetConfig {
        override val entities
            get() = listOfNotNull(entity, map, battery)
    }

    /** A button that runs a scene, script or button entity. */
    @Serializable
    @SerialName("action")
    data class Action(
        override val at: List<Int>,
        override val size: List<Int>,
        override val source: String,
        val entity: String,
        val name: String? = null,
        val icon: String? = null,
    ) : WidgetConfig {
        override val entities
            get() = listOf(entity)
    }

    /**
     * Half-hourly electricity prices, from an Octopus Energy source. From Home Assistant, they are
     * those of its Octopus Energy integration's rate events, [today] and [tomorrow].
     */
    @Serializable
    @SerialName("energy_rates")
    data class EnergyRates(
        override val at: List<Int>,
        override val size: List<Int>,
        override val source: String,
        val today: String? = null,
        val tomorrow: String? = null,
        val title: String = "Electricity",
        val limits: PriceLimits = PriceLimits(),
    ) : WidgetConfig {
        override val entities
            get() = listOfNotNull(today, tomorrow)
    }

    @Serializable
    @SerialName("calendar")
    data class Calendar(
        override val at: List<Int>,
        override val size: List<Int>,
        override val source: String,
        val view: CalendarView = CalendarView.TODAY,
        /**
         * Names of the calendars to start with; every calendar ticked in Google Calendar when
         * empty.
         */
        val calendars: List<String> = emptyList(),
    ) : WidgetConfig

    @Serializable
    @SerialName("stocks")
    data class Stocks(
        override val at: List<Int>,
        override val size: List<Int>,
        override val source: String,
        val symbols: List<StockRef>,
        val title: String = "Markets",
    ) : WidgetConfig

    /** The YouTube video on one of the source's screens, and a way to find others. */
    @Serializable
    @SerialName("videos")
    data class Videos(
        override val at: List<Int>,
        override val size: List<Int>,
        override val source: String,
    ) : WidgetConfig

    /** The ways from home to some of the source's [places], by name, or to all when empty. */
    @Serializable
    @SerialName("directions")
    data class Directions(
        override val at: List<Int>,
        override val size: List<Int>,
        override val source: String,
        val places: List<String> = emptyList(),
    ) : WidgetConfig {
        /** The names it shows, out of [all] those of its source. */
        fun shown(all: Collection<String>): Collection<String> = places.ifEmpty { all }
    }

    @Serializable
    @SerialName("music")
    data class Music(
        override val at: List<Int>,
        override val size: List<Int>,
        override val source: String,
    ) : WidgetConfig
}

/**
 * Names a calendar widget in the device's settings: by source, view, and its place among the
 * widgets that share both. Moving or resizing the widget keeps the name. Widgets are compared by
 * identity, as those on different pages can be equal.
 */
fun DashboardConfig.calendarKey(widget: WidgetConfig.Calendar): String {
    val alike = widgetsOf<WidgetConfig.Calendar>(widget.source).filter { it.view == widget.view }
    return "${widget.source}/${widget.view.name.lowercase()}/${alike.indexOfFirst { it === widget }}"
}

class ConfigException(message: String) : Exception(message)

object ConfigParser {
    private val yaml =
        Yaml(
            configuration =
                YamlConfiguration(
                    polymorphismStyle = PolymorphismStyle.Property,
                    strictMode = true,
                ),
        )

    /**
     * Parses and checks a dashboard. Throws [ConfigException] with a message fit to show on screen.
     */
    fun parse(text: String): DashboardConfig {
        val config =
            try {
                yaml.decodeFromString(DashboardConfig.serializer(), text)
            } catch (e: YamlException) {
                throw ConfigException("Line ${e.line}: ${e.message}")
            } catch (e: IllegalArgumentException) {
                throw ConfigException(e.message ?: "The file could not be read")
            }
        check(config)
        return config
    }

    private fun fail(message: String): Nothing = throw ConfigException(message)

    private fun check(config: DashboardConfig) {
        if (config.pages.isEmpty()) fail("pages: at least one page is needed")
        if (config.idle.after < 0) fail("idle.after: must be 0 or more minutes")
        for ((key, time) in
            listOf("night_from" to config.idle.nightFrom, "night_to" to config.idle.nightTo)) {
            if (runCatching { LocalTime.parse(time) }.isFailure)
                fail("idle.$key: '$time' is not a time such as \"22:30\"")
        }
        checkSlot<SourceConfig.OpenMeteo>("weather", config.idle.weather, config)
        checkSlot<SourceConfig.GoogleCalendar>("next_event", config.idle.nextEvent, config)
        checkSlot<SourceConfig.Spotify>("now_playing", config.idle.nowPlaying, config)
        if (config.assistant.wakePhrases.isEmpty())
            fail("assistant.wake_phrases: at least one phrase is needed")
        for ((key, model) in
            listOf(
                "model" to config.assistant.model,
                "search_model" to config.assistant.searchModel,
            )) {
            if (!model.matches(Regex("[\\w.-]+")))
                fail("assistant.$key: '$model' is not a model's name, such as gemini-4-live")
        }
        if (config.assistant.voice !in Voices.all)
            fail("assistant.voice: '${config.assistant.voice}' is not a voice, such as Kore")
        for (kind in config.assistant.approvalOverrides.keys) {
            if (!kind.matches(Regex("[a-z_]+")))
                fail("assistant.approval_overrides: '$kind' is not a kind of device, such as lock")
            if (!HomeRisk.asks(kind))
                fail(
                    "assistant.approval_overrides: '$kind' has no effect, as it never needs approval",
                )
        }
        for (phrase in config.assistant.wakePhrases) {
            if (WakePhrases.words(phrase).size !in 2..4)
                fail(
                    "assistant.wake_phrases: '$phrase' must have two to four words, as a single word is too easily heard by mistake",
                )
        }
        for (phrase in config.assistant.stopPhrases) {
            if (WakePhrases.words(phrase).isEmpty())
                fail("assistant.stop_phrases: '$phrase' has no words")
        }
        if (config.assistant.remember < 0) fail("assistant.remember: must be 0 or more minutes")
        for ((key, source) in config.sources) {
            if (source !is SourceConfig.HomeAssistant) continue
            if (!source.url.matches(Regex("https?://[^/\\s]+/?")))
                fail(
                    "sources.$key.url: '${source.url}' is not an address such as http://192.168.1.10:8123",
                )
            for (vacuum in source.cleanTwice.keys) {
                if (!vacuum.startsWith("vacuum."))
                    fail("sources.$key.clean_twice: '$vacuum' is not a vacuum")
            }
        }
        for ((key, source) in config.sources) {
            if (
                source is SourceConfig.OpenMeteo &&
                    (source.latitude !in -90.0..90.0 || source.longitude !in -180.0..180.0)
            )
                fail(
                    "sources.$key: latitude must be from -90 to 90, and longitude from -180 to 180",
                )
        }
        for ((key, source) in config.sources) {
            if (source !is SourceConfig.Spotify) continue
            if (source.phonePage?.matches(Regex("https://\\S+")) == false)
                fail("sources.$key.phone_page: '${source.phonePage}' must start with https://")
            checkVolumes(key, source.maxVolume)
        }
        for ((key, source) in config.sources) {
            if (source !is SourceConfig.Octopus) continue
            if (source.apiKey.isEmpty() == (source.tariff == null))
                fail("sources.$key: needs either an api_key or a tariff")
            if (source.accountNumber != null && source.apiKey.isEmpty())
                fail("sources.$key.account: needs an api_key")
            if (source.accountNumber?.matches(Regex("[A-Z0-9]+-[A-Z0-9]+")) == false)
                fail(
                    "sources.$key.account: '${source.accountNumber}' is not an account number such as A-1234ABCD",
                )
            if (source.tariff != null && Octopus.productOf(source.tariff) == null)
                fail(
                    "sources.$key.tariff: '${source.tariff}' is not a tariff's code, such as E-1R-AGILE-24-10-01-C",
                )
        }
        for ((key, source) in config.sources) {
            if (source !is SourceConfig.Tfl) continue
            if (
                source.home == null &&
                    config.sources.values.none { it is SourceConfig.HomeAssistant }
            )
                fail("sources.$key.home: is needed without a Home Assistant")
            if (source.home?.isBlank() == true) fail("sources.$key.home: is empty")
            if (source.places.any { (name, where) -> name.isBlank() || where.isBlank() })
                fail("sources.$key.places: each needs a name and an address")
        }
        for ((key, source) in config.sources) {
            if (source !is SourceConfig.YouTube) continue
            if (source.apiKey.isBlank() && !config.demo) fail("sources.$key.api_key: is needed")
            for (screen in source.screens) {
                if (!screen.startsWith("media_player."))
                    fail("sources.$key.screens: '$screen' is not a media player")
            }
            if (
                source.screens.isNotEmpty() &&
                    config.sources.values.none { it is SourceConfig.HomeAssistant }
            )
                fail("sources.$key.screens: need a Home Assistant")
            checkVolumes(key, source.maxVolume)
            for (screen in source.maxVolume.keys - source.screens.toSet()) fail(
                "sources.$key.max_volume: '$screen' is not one of the screens",
            )
        }
        for (type in AccountType.entries) checkAccounts(type, config)
        for (page in config.pages) checkPage(page, config)
    }

    /** Checks the sources [chosen] for a slot of the idle clock. */
    private inline fun <reified S : SourceConfig> checkSlot(
        slot: String,
        chosen: List<String>?,
        config: DashboardConfig,
    ) {
        for (key in chosen.orEmpty()) {
            val source = config.sources[key] ?: fail("idle.$slot: there is no source called '$key'")
            if (source !is S) fail("idle.$slot: source '$key' is of the wrong type")
        }
    }

    private fun checkAccounts(type: AccountType, config: DashboardConfig) {
        val kind = type.name.lowercase()
        val accounts = config.accounts(type)
        config.assistant.defaultAccounts[type]?.let { key ->
            val where = "assistant.default_accounts.$kind"
            if (key !in config.sources) fail("$where: there is no source called '$key'")
            if (key !in accounts) fail("$where: source '$key' is of another type")
        }
        if (accounts.size < 2) return
        val names = HashSet<String>()
        for ((key, source) in accounts) {
            val name = source.name?.trim().orEmpty()
            if (name.isEmpty())
                fail("sources.$key.name: is needed to tell apart the sources of type $kind")
            if (!names.add(name.lowercase()))
                fail("sources.$key.name: another source of type $kind is called '$name' too")
        }
    }

    private fun checkVolumes(key: String, volumes: Map<String, Int>) {
        for ((device, max) in volumes) if (max !in 1..100)
            fail("sources.$key.max_volume: '$device' must be from 1 to 100")
    }

    private fun checkPage(page: PageConfig, config: DashboardConfig) {
        val (columns, rows) = page.grid
        if (columns !in 1..24 || rows !in 1..24)
            fail("${page.title}: grid must be between 1 and 24 each way")
        val taken = HashMap<Pair<Int, Int>, Int>()
        page.widgets.forEachIndexed { i, widget ->
            val where = "${page.title}, widget ${i + 1}"
            if (widget.at.size != 2 || widget.at.any { it < 0 })
                fail("$where: at must be [column, row], from 0")
            if (widget.size.size != 2 || widget.size.any { it < 1 })
                fail("$where: size must be [columns, rows], from 1")
            val (x, y) = widget.at
            val (w, h) = widget.size
            if (x + w > columns || y + h > rows) fail("$where: goes past the $columns × $rows grid")
            for (cx in x until x + w) for (cy in y until y + h) {
                taken.put(cx to cy, i + 1)?.let { fail("$where: overlaps widget $it") }
            }
            if (widget is WidgetConfig.EnergyRates) {
                val (medium, high) = widget.limits
                if (!(medium >= 0 && medium <= high && high.isFinite()))
                    fail("$where: limits must be 0 or more, with medium no higher than high")
            }
            val key = widget.source ?: return@forEachIndexed
            val source = config.sources[key] ?: fail("$where: there is no source called '$key'")
            val ok =
                when (widget) {
                    is WidgetConfig.Calendar -> source is SourceConfig.GoogleCalendar
                    is WidgetConfig.Stocks -> source is SourceConfig.Stocks
                    is WidgetConfig.Weather -> source is SourceConfig.OpenMeteo
                    is WidgetConfig.Music -> source is SourceConfig.Spotify
                    is WidgetConfig.Directions -> source is SourceConfig.Tfl
                    is WidgetConfig.Videos -> source is SourceConfig.YouTube
                    is WidgetConfig.EnergyRates ->
                        source is SourceConfig.Octopus || source is SourceConfig.HomeAssistant
                    else -> source is SourceConfig.HomeAssistant
                }
            if (!ok) fail("$where: source '$key' is of the wrong type for this widget")
            if (widget is WidgetConfig.Directions && source is SourceConfig.Tfl) {
                if (source.places.isEmpty())
                    fail("$where: source '$key' needs places to show the way to")
                val unknown = widget.places.firstOrNull { it !in source.places }
                if (unknown != null) fail("$where: source '$key' has no place called '$unknown'")
            }
            if (widget is WidgetConfig.EnergyRates) {
                val fromHome = source is SourceConfig.HomeAssistant
                if (fromHome && widget.today == null)
                    fail("$where: today is needed when the source is a Home Assistant")
                if (!fromHome && widget.entities.isNotEmpty())
                    fail("$where: today and tomorrow are only for a Home Assistant")
            }
        }
    }
}
