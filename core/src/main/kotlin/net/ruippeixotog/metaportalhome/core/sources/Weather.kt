package net.ruippeixotog.metaportalhome.core

import java.io.IOException
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonObject
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request

enum class Sky(val label: String) {
    CLEAR("Clear"),
    PARTLY_CLOUDY("Partly cloudy"),
    CLOUDY("Cloudy"),
    FOG("Fog"),
    DRIZZLE("Drizzle"),
    RAIN("Rain"),
    HEAVY_RAIN("Heavy rain"),
    SLEET("Sleet"),
    SNOW("Snow"),
    THUNDERSTORM("Thunderstorm");

    companion object {
        /** From a WMO weather code, as Open-Meteo gives it. */
        fun of(code: Int): Sky =
            when (code) {
                0,
                1 -> CLEAR
                2 -> PARTLY_CLOUDY
                45,
                48 -> FOG
                51,
                53,
                55 -> DRIZZLE
                61,
                63,
                80,
                81 -> RAIN
                65,
                82 -> HEAVY_RAIN
                56,
                57,
                66,
                67 -> SLEET
                71,
                73,
                75,
                77,
                85,
                86 -> SNOW
                95,
                96,
                99 -> THUNDERSTORM
                else -> CLOUDY
            }
    }
}

/** Temperatures are in °C, wind in km/h, and humidity and chances of rain in percent. */
data class WeatherReport(val now: Now, val hours: List<Hour>, val days: List<Day>) {
    data class Now(
        val sky: Sky,
        val night: Boolean,
        val temperature: Double,
        val feelsLike: Double?,
        val humidity: Double?,
        val wind: Double?,
    )

    data class Hour(
        val time: Instant,
        val sky: Sky,
        val night: Boolean,
        val temperature: Double,
        val rainChance: Int?,
    )

    data class Day(
        val date: LocalDate,
        val sky: Sky,
        val high: Double,
        val low: Double,
        val rainChance: Int?,
    )
}

interface WeatherSource {
    /**
     * The weather at the source's place, for the next 25 hours and for seven days from today. Null
     * until first read.
     */
    val report: StateFlow<WeatherReport?>
}

/**
 * Forecasts from Open-Meteo, read every [EVERY_MS]. It needs no account, and is free for
 * non-commercial use.
 */
class OpenMeteo(
    private val http: OkHttpClient,
    private val place: Place,
    private val base: String = "https://api.open-meteo.com",
) : WeatherSource {
    override val report = MutableStateFlow<WeatherReport?>(null)

    suspend fun run() {
        while (true) {
            val read =
                try {
                    report.value = read()
                    true
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    false
                }
            delay(if (read) EVERY_MS else RETRY_MS)
        }
    }

    suspend fun read(): WeatherReport =
        withContext(Dispatchers.IO) {
            val url =
                base
                    .toHttpUrl()
                    .newBuilder()
                    .addPathSegments("v1/forecast")
                    .addQueryParameter("latitude", place.latitude.toString())
                    .addQueryParameter("longitude", place.longitude.toString())
                    .addQueryParameter(
                        "current",
                        "temperature_2m,apparent_temperature,relative_humidity_2m,wind_speed_10m,weather_code,is_day",
                    )
                    .addQueryParameter(
                        "hourly",
                        "temperature_2m,precipitation_probability,weather_code,is_day",
                    )
                    .addQueryParameter(
                        "daily",
                        "temperature_2m_max,temperature_2m_min,precipitation_probability_max,weather_code",
                    )
                    .addQueryParameter("timezone", "auto")
                    .addQueryParameter("timeformat", "unixtime")
                    .addQueryParameter("forecast_hours", "25")
                    .addQueryParameter("forecast_days", "7")
                    .build()
            http.newCall(Request.Builder().url(url).build()).execute().use {
                if (!it.isSuccessful) throw IOException("Weather returned ${it.code}")
                parse(it.body!!.string())
            }
        }

    companion object {
        const val EVERY_MS = 15 * 60_000L
        const val RETRY_MS = 60_000L

        fun parse(text: String): WeatherReport {
            val o = json.parseToJsonElement(text).jsonObject
            val now = o.obj("current") ?: throw IOException("No weather")
            val offset = o.num("utc_offset_seconds")?.toLong() ?: 0
            return WeatherReport(
                WeatherReport.Now(
                    Sky.of(now.num("weather_code")?.toInt() ?: throw IOException("No weather")),
                    now.num("is_day") == 0.0,
                    now.num("temperature_2m") ?: throw IOException("No weather"),
                    now.num("apparent_temperature"),
                    now.num("relative_humidity_2m"),
                    now.num("wind_speed_10m"),
                ),
                rows(o.obj("hourly")) { value ->
                    WeatherReport.Hour(
                        Instant.ofEpochSecond(value("time")!!.toLong()),
                        Sky.of(value("weather_code")!!.toInt()),
                        value("is_day") == 0.0,
                        value("temperature_2m")!!,
                        value("precipitation_probability")?.toInt(),
                    )
                },
                rows(o.obj("daily")) { value ->
                    WeatherReport.Day(
                        // A day's time is its midnight at the place.
                        Instant.ofEpochSecond(value("time")!!.toLong() + offset)
                            .atOffset(ZoneOffset.UTC)
                            .toLocalDate(),
                        Sky.of(value("weather_code")!!.toInt()),
                        value("temperature_2m_max")!!,
                        value("temperature_2m_min")!!,
                        value("precipitation_probability_max")?.toInt(),
                    )
                },
            )
        }

        /**
         * Reads a table given as one list per column, without the rows that lack a needed value.
         */
        private fun <T> rows(table: JsonObject?, read: (value: (String) -> Double?) -> T): List<T> =
            table?.arr("time").orEmpty().indices.mapNotNull { i ->
                runCatching {
                    read { column ->
                        (table!!.arr(column).getOrNull(i) as? JsonPrimitive)?.doubleOrNull
                    }
                }
                    .getOrNull()
            }
    }
}
