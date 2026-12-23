package net.ruippeixotog.metaportalhome.core

import java.io.IOException
import java.time.Duration
import java.time.Instant
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request

enum class StockRange(val label: String, val range: String, val interval: String) {
    DAY("1D", "1d", "5m"),
    WEEK("1W", "5d", "30m"),
    MONTH("1M", "1mo", "1d"),
    YEAR("1Y", "1y", "1d"),
    FIVE_YEARS("5Y", "5y", "1wk"),
}

/**
 * Prices over a range. [reference] is what the change is measured from: the last close for a day,
 * else the first price.
 */
data class Quote(
    val symbol: String,
    val name: String,
    val currency: String,
    val exchange: String,
    val price: Double,
    val reference: Double,
    val points: List<Point>,
    val dayLow: Double?,
    val dayHigh: Double?,
    val yearLow: Double?,
    val yearHigh: Double?,
    /** When the day's trading ends, for a day's prices. */
    val until: Instant? = null,
    /** Whether the market is trading now, where known. */
    val open: Boolean? = null,
) {
    val change
        get() = price - reference

    val percent
        get() = if (reference == 0.0) 0.0 else change / reference * 100
}

interface StockSource {
    suspend fun quote(symbol: String, range: StockRange): Quote
}

/** Yahoo Finance's chart data. It needs no account, and is not a documented API. */
class YahooStocks(
    private val http: OkHttpClient,
    private val base: String = "https://query1.finance.yahoo.com",
) : StockSource {
    override suspend fun quote(symbol: String, range: StockRange): Quote =
        withContext(Dispatchers.IO) {
            val url =
                base
                    .toHttpUrl()
                    .newBuilder()
                    .addPathSegments("v8/finance/chart")
                    .addPathSegment(symbol)
                    .addQueryParameter("range", range.range)
                    .addQueryParameter("interval", range.interval)
                    .build()
            http
                .newCall(Request.Builder().url(url).header("User-Agent", "Mozilla/5.0").build())
                .execute()
                .use {
                    if (!it.isSuccessful) throw IOException("Prices returned ${it.code}")
                    parse(it.body!!.string(), range)
                }
        }

    companion object {
        fun parse(text: String, range: StockRange): Quote {
            val result =
                json
                    .parseToJsonElement(text)
                    .jsonObject
                    .obj("chart")
                    ?.arr("result")
                    ?.firstOrNull()
                    ?.jsonObject ?: throw IOException("No prices")
            val meta = result.obj("meta") ?: throw IOException("No prices")
            // London prices many shares in pence.
            val pence = meta.str("currency") == "GBp"
            val scale = if (pence) 0.01 else 1.0
            val closes =
                result
                    .obj("indicators")
                    ?.arr("quote")
                    ?.firstOrNull()
                    ?.jsonObject
                    ?.arr("close")
                    .orEmpty()
            val points =
                result.arr("timestamp").zip(closes).mapNotNull { (t, v) ->
                    if (v is JsonNull) return@mapNotNull null
                    Point(
                        Instant.ofEpochSecond(t.jsonPrimitive.longOrNull ?: return@mapNotNull null),
                        ((v as JsonPrimitive).doubleOrNull ?: return@mapNotNull null) * scale,
                    )
                }
            val session =
                meta.obj("currentTradingPeriod")?.obj("regular")?.let { s ->
                    Instant.ofEpochSecond((s.num("start") ?: return@let null).toLong()) to
                        Instant.ofEpochSecond((s.num("end") ?: return@let null).toLong())
                }
            // Within a day or a week, a long gap is the market being closed.
            val intraday = range == StockRange.DAY || range == StockRange.WEEK
            fun money(key: String) = meta.num(key)?.times(scale)
            val price =
                money("regularMarketPrice")
                    ?: points.lastOrNull()?.value
                    ?: throw IOException("No price")
            val first = points.firstOrNull()?.value
            val reference =
                if (range == StockRange.DAY) money("chartPreviousClose") ?: first
                else first ?: money("chartPreviousClose")
            return Quote(
                symbol = meta.str("symbol").orEmpty(),
                name =
                    meta.str("longName") ?: meta.str("shortName") ?: meta.str("symbol").orEmpty(),
                currency = if (pence) "GBP" else meta.str("currency").orEmpty(),
                exchange = meta.str("fullExchangeName") ?: meta.str("exchangeName").orEmpty(),
                price = price,
                reference = reference ?: price,
                points = if (intraday) points.withBreaks(Duration.ofHours(3)) else points,
                dayLow = money("regularMarketDayLow"),
                dayHigh = money("regularMarketDayHigh"),
                yearLow = money("fiftyTwoWeekLow"),
                yearHigh = money("fiftyTwoWeekHigh"),
                until =
                    session?.second?.takeIf { end ->
                        range == StockRange.DAY &&
                            points.isNotEmpty() &&
                            points.last().time in session.first..end
                    },
                open = session?.let { (start, end) -> Instant.now() in start..end },
            )
        }
    }
}
