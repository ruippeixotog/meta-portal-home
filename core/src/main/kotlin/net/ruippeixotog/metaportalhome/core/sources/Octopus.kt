package net.ruippeixotog.metaportalhome.core.sources

import java.io.IOException
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.ChronoUnit
import java.util.TreeMap
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject
import net.ruippeixotog.metaportalhome.core.flag
import net.ruippeixotog.metaportalhome.core.get
import net.ruippeixotog.metaportalhome.core.num
import net.ruippeixotog.metaportalhome.core.obj
import net.ruippeixotog.metaportalhome.core.objects
import net.ruippeixotog.metaportalhome.core.parseObject
import net.ruippeixotog.metaportalhome.core.query
import net.ruippeixotog.metaportalhome.core.str
import net.ruippeixotog.metaportalhome.core.toBody
import okhttp3.Credentials
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request

/**
 * Octopus Energy in Great Britain. With an [apiKey], the tariff is read from the customer's
 * account, which is the first one unless [number] names another. Without it, only the prices of
 * [tariff] are available, as they are public.
 */
class Octopus(
    private val http: OkHttpClient,
    private val apiKey: String = "",
    private val number: String? = null,
    private val tariff: String? = null,
    private val base: String = "https://api.oegb-kraken.energy",
    private val sessionsBase: String = "https://api.backend.octopus.energy",
    private val now: () -> Instant = Instant::now,
) : EnergySource, EnergyAccount {
    override val rates = MutableStateFlow<List<Rate>>(emptyList())
    override val account: EnergyAccount?
        get() = takeIf { apiKey.isNotEmpty() }

    private class Agreement(val tariff: String, val from: Instant, val to: Instant)

    /** Where a fuel is metered. [id] is its MPAN or MPRN. */
    private class Supplied(
        val fuel: Fuel,
        val id: String,
        val meters: List<String>,
        val agreements: List<Agreement>,
    )

    private class Home(
        val account: String,
        val postcode: String?,
        val supplied: List<Supplied>,
        val readAt: Instant,
    )

    private class Token(val value: String, val readAt: Instant)

    private val homeLock = Mutex()
    private val tokenLock = Mutex()
    private var token: Token? = null
    private var known: Home? = null

    override suspend fun run() {
        while (true) {
            val read =
                try {
                    rates.value = readRates()
                    true
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    false
                }
            delay(if (read) EVERY_MS else RETRY_MS)
        }
    }

    suspend fun readRates(): List<Rate> {
        val from = now().epochSecond.let { Instant.ofEpochSecond(it - it % 1800) }
        val until = from.atZone(ZONE).toLocalDate().plusDays(2).atStartOfDay(ZONE).toInstant()
        val agreements =
            tariff?.let { listOf(Agreement(it, Instant.MIN, Instant.MAX)) }
                ?: home().supplied.filter { it.fuel == Fuel.ELECTRICITY }.flatMap { it.agreements }
        return prices(agreements, "standard-unit-rates", from, until)
            .halfHours(from, until)
            .sortedBy { it.start }
    }

    /** The prices of each agreement while it lasts, between [from] and [to]. */
    private suspend fun prices(
        agreements: List<Agreement>,
        kind: String,
        from: Instant,
        to: Instant,
    ): List<Rate> = agreements.flatMap { a ->
        val start = maxOf(from, a.from)
        val end = minOf(to, a.to)
        if (start >= end) return@flatMap emptyList()
        val fuel = if (a.tariff.startsWith("G")) "gas" else "electricity"
        pages(
                "products/${product(a.tariff)}/$fuel-tariffs/${a.tariff}/$kind",
                start,
                end,
                false,
            )
            .filter { it.str("payment_method") != "NON_DIRECT_DEBIT" }
            .mapNotNull { o ->
                val first = maxOf(o.str("valid_from")?.let(::parseInstant) ?: start, start)
                val last = minOf(o.str("valid_to")?.let(::parseInstant) ?: end, end)
                o.num("value_inc_vat")?.takeIf { first < last }?.let { Rate(first, last, it) }
            }
    }

    override suspend fun usage(fuel: Fuel, from: LocalDate, to: LocalDate): Usage = coroutineScope {
        val start = from.atStartOfDay(ZONE).toInstant()
        val end = minOf(to.plusDays(1).atStartOfDay(ZONE).toInstant(), now())
        val supplied =
            home()
                .supplied
                .filter { it.fuel == fuel }
                .ifEmpty {
                    throw IOException("The account has no ${fuel.name.lowercase()} meter")
                }
        val volume = async { if (fuel == Fuel.GAS) inCubicMetres() else emptySet() }
        val parts =
            supplied
                .map { s ->
                    async {
                        val unit = async { prices(s.agreements, "standard-unit-rates", start, end) }
                        val daily = async { prices(s.agreements, "standing-charges", start, end) }
                        val used = readings(s, start, end, volume.await())
                        val unitAt = PriceTable(unit.await())
                        val dailyAt = PriceTable(daily.await())
                        val slots = used.map { (at, kwh) ->
                            Used(at, kwh, unitAt.at(at)?.times(kwh))
                        }
                        val days =
                            slots
                                .map { it.start.atZone(ZONE).toLocalDate() }
                                .distinct()
                                .mapNotNull {
                                    val noon = it.atTime(12, 0).atZone(ZONE).toInstant()
                                    dailyAt.at(noon)?.let { pence -> it to pence }
                                }
                        slots to days
                    }
                }
                .awaitAll()
        Usage(
            parts.flatMap { it.first }.sortedBy { it.start },
            parts
                .flatMap { it.second }
                .groupBy({ it.first }, { it.second })
                .mapValues {
                    it.value.sum()
                },
            supplied.any { s -> s.meters.any { it in volume.await() } },
        )
    }

    /** The energy, in kWh, that each half hour used. A replaced meter has readings of its own. */
    private suspend fun readings(
        s: Supplied,
        from: Instant,
        to: Instant,
        volumes: Set<String>,
    ): List<Pair<Instant, Double>> {
        val kind = if (s.fuel == Fuel.GAS) "gas" else "electricity"
        val read =
            s.meters.map { serial ->
                attempt {
                    val scale = if (serial in volumes) KWH_PER_CUBIC_METRE else 1.0
                    pages("$kind-meter-points/${s.id}/meters/$serial/consumption", from, to, true)
                        .mapNotNull { o ->
                            val at = parseInstant(o.str("interval_start") ?: return@mapNotNull null)
                            o.num("consumption")?.let { at to it * scale }
                        }
                }
            }
        if (read.none { it.isSuccess }) read.firstOrNull()?.getOrThrow()
        return read.flatMap { it.getOrNull().orEmpty() }.filter { it.first < to }
    }

    /** The serial numbers of the gas meters that measure volume. */
    private suspend fun inCubicMetres(): Set<String> =
        ask(GAS_UNITS)
            .obj("account")
            ?.objects("gasAgreements")
            .orEmpty()
            .flatMap { it.obj("meterPoint")?.objects("meters").orEmpty() }
            .filter { it.str("consumptionUnits")?.contains("kwh", ignoreCase = true) == false }
            .mapNotNull { it.str("serialNumber") }
            .toSet()

    override suspend fun summary(): AccountSummary = coroutineScope {
        val points = async {
            attempt { ask(POINTS) }
                .getOrNull()
                ?.objects("loyaltyPointLedgers")
                ?.firstOrNull()
                ?.num("balanceCarriedForward")
                ?.toInt()
        }
        val account = ask(SUMMARY).obj("account") ?: throw IOException("Octopus has no account")
        fun first(key: String) = account.obj(key)?.objects("edges")?.firstOrNull()?.obj("node")
        AccountSummary(
            account.obj("balanceDetails")?.num("amountAsMinorUnits")?.toInt(),
            account.objects("electricityAgreements").mapNotNull { supply(it, Fuel.ELECTRICITY) } +
                account.objects("gasAgreements").mapNotNull { supply(it, Fuel.GAS) },
            first("paymentSchedules")?.let { p ->
                p.num("paymentAmount")?.let { it.toInt() to p.str("paymentFrequency").orEmpty() }
            },
            first("bills")?.let(::bill),
            points.await(),
        )
    }

    /**
     * A bill's own dates can differ from those of the energy it charges for, which are used here.
     */
    private fun bill(o: JsonObject): Bill {
        val charged =
            o.obj("transactions")?.objects("edges").orEmpty().mapNotNull {
                it.obj("node")?.obj("consumption")
            }
        fun days(key: String) = charged.mapNotNull { it.str(key)?.let(LocalDate::parse) }
        return Bill(
            days("startDate").minOrNull() ?: o.str("fromDate")?.let(LocalDate::parse),
            days("endDate").maxOrNull() ?: o.str("toDate")?.let(LocalDate::parse),
            o.obj("totalCharges")?.num("grossTotal")?.toInt(),
        )
    }

    private fun supply(agreement: JsonObject, fuel: Fuel): Supply? {
        val tariff = agreement.obj("tariff") ?: return null
        return Supply(
            if (tariff.flag("isExport")) Fuel.EXPORT else fuel,
            tariff.str("displayName") ?: tariff.str("tariffCode") ?: return null,
            agreement.str("validTo")?.let(::parseInstant),
            tariff.num("unitRate"),
            tariff.num("standingCharge"),
        )
    }

    override suspend fun power(): Double? {
        val devices =
            ask(DEVICES)
                .obj("account")
                ?.objects("electricityAgreements")
                .orEmpty()
                .flatMap { it.obj("meterPoint")?.objects("meters").orEmpty() }
                .mapNotNull { it.obj("smartImportElectricityMeter")?.str("deviceId") }
                .distinct()
        val recent = now().minusSeconds(RECENT_SECONDS)
        return devices.firstNotNullOfOrNull { device ->
            ask(POWER, "device" to device)
                .objects("smartMeterTelemetry")
                .lastOrNull { o -> o.str("readAt")?.let { parseInstant(it) > recent } == true }
                ?.num("demand")
        }
    }

    override suspend fun savingSessions(): List<SavingSession> {
        val sessions = ask(SESSIONS, base = sessionsBase).obj("savingSessions")
        val joined =
            sessions?.obj("account")?.objects("joinedEvents").orEmpty().map { it.str("eventId") }
        return sessions
            ?.objects("events")
            .orEmpty()
            .mapNotNull { o ->
                SavingSession(
                    parseInstant(o.str("startAt") ?: return@mapNotNull null),
                    parseInstant(o.str("endAt") ?: return@mapNotNull null),
                    o.num("rewardPerKwhInOctoPoints")?.toInt(),
                    o.str("id") in joined,
                )
            }
            .filter { it.end > now() }
            .sortedBy { it.start }
    }

    override suspend fun carbon(): List<Carbon> {
        val postcode = home().postcode ?: throw IOException("The account has no postcode")
        return ask(CARBON, "postcode" to postcode)
            .obj("getProjectedRegionalCarbonIntensity")
            ?.objects("projectedRegionalCarbonIntensity")
            .orEmpty()
            .mapNotNull { o ->
                Carbon(
                    parseInstant(o.str("periodStart") ?: return@mapNotNull null),
                    o.num("value") ?: return@mapNotNull null,
                    o.str("index"),
                )
            }
            .filter { it.start.plusSeconds(1800) > now() }
            .sortedBy { it.start }
    }

    /** The account's meters and agreements, read again after [HOME_HOURS]. */
    private suspend fun home(): Home = homeLock.withLock {
        known?.takeIf { it.readAt.plus(HOME_HOURS, ChronoUnit.HOURS) > now() }
            ?: readHome().also { known = it }
    }

    private suspend fun readHome(): Home {
        val account =
            number
                ?: ask(ACCOUNTS).obj("viewer")?.objects("accounts")?.firstNotNullOfOrNull {
                    it.str("number")
                }
                ?: throw IOException("Octopus has no account for this key")
        val read = rest("accounts/$account", true)
        val property =
            read.objects("properties").firstOrNull {
                it["moved_out_at"].let { out -> out == null || out is JsonNull }
            } ?: throw IOException("The account has no home")
        fun supplied(key: String, id: String, fuel: (JsonObject) -> Fuel) =
            property.objects(key).mapNotNull { point ->
                Supplied(
                    fuel(point),
                    point.str(id) ?: return@mapNotNull null,
                    point.objects("meters").mapNotNull { it.str("serial_number") }.distinct(),
                    point.objects("agreements").mapNotNull { a ->
                        Agreement(
                            a.str("tariff_code") ?: return@mapNotNull null,
                            a.str("valid_from")?.let(::parseInstant) ?: Instant.MIN,
                            a.str("valid_to")?.let(::parseInstant) ?: Instant.MAX,
                        )
                    },
                )
            }
        return Home(
            account,
            property.str("postcode"),
            supplied("electricity_meter_points", "mpan") {
                if (it.flag("is_export")) Fuel.EXPORT else Fuel.ELECTRICITY
            } + supplied("gas_meter_points", "mprn") { Fuel.GAS },
            now(),
        )
    }

    /**
     * Asks GraphQL. A query that takes `$account` gets the account's number. An answer can lack the
     * parts that couldn't be read, and is refused only when it has none.
     */
    private suspend fun ask(
        query: String,
        vararg variables: Pair<String, String>,
        base: String = this.base,
    ): JsonObject {
        val account = if ("\$account:" in query) home().account else null
        val body = buildJsonObject {
            put("query", query)
            putJsonObject("variables") {
                account?.let { put("account", it) }
                for ((name, value) in variables) put(name, value)
            }
        }
        return data(base, body, "Authorization" to token())
    }

    private suspend fun token(): String = tokenLock.withLock {
        token?.takeIf { it.readAt.plusSeconds(TOKEN_SECONDS) > now() }?.value
            ?: data(
                    base,
                    buildJsonObject {
                        put("query", SIGN_IN)
                        putJsonObject("variables") { put("key", apiKey) }
                    },
                )
                .obj("obtainKrakenToken")
                ?.str("token")
                ?.also { token = Token(it, now()) }
            ?: throw IOException("Octopus refused the API key")
    }

    private suspend fun data(
        base: String,
        body: JsonObject,
        vararg headers: Pair<String, String>,
    ): JsonObject =
        withContext(Dispatchers.IO) {
            val request = Request.Builder().url("$base/v1/graphql/").post(body.toBody())
            for ((name, value) in headers) request.header(name, value)
            http.newCall(request.build()).execute().use {
                if (!it.isSuccessful) throw IOException("Octopus returned ${it.code}")
                val answer = parseObject(it.body!!.string())
                answer.obj("data")?.takeIf { data -> data.values.any { v -> v !is JsonNull } }
                    ?: throw IOException(
                        answer.objects("errors").firstOrNull()?.str("message")
                            ?: "Octopus gave no answer",
                    )
            }
        }

    private suspend fun rest(
        path: String,
        signedIn: Boolean,
        vararg parameters: Pair<String, String>,
    ): JsonObject =
        withContext(Dispatchers.IO) {
            val url = "$base/v1/$path/".toHttpUrl().newBuilder().query(*parameters).build()
            val headers =
                if (signedIn) arrayOf("Authorization" to Credentials.basic(apiKey, ""))
                else emptyArray()
            parseObject(http.get(url, "Octopus", *headers))
        }

    /** Every result of a list between two times. The first page says how many others to read. */
    private suspend fun pages(
        path: String,
        from: Instant,
        to: Instant,
        signedIn: Boolean,
    ): List<JsonObject> = coroutineScope {
        suspend fun page(number: Int) =
            rest(
                path,
                signedIn,
                "period_from" to from.toString(),
                "period_to" to to.toString(),
                "page_size" to "$PAGE_SIZE",
                "page" to "$number",
            )
        val first = page(1)
        val count = first.num("count")?.toInt() ?: 0
        val others = (2..(count + PAGE_SIZE - 1) / PAGE_SIZE).map { async { page(it) } }
        (listOf(first) + others.awaitAll()).flatMap { it.objects("results") }
    }

    private suspend fun <T> attempt(read: suspend () -> T): Result<T> =
        try {
            Result.success(read())
        } catch (e: IOException) {
            Result.failure(e)
        }

    private class PriceTable(rates: List<Rate>) {
        private val byStart = TreeMap(rates.associateBy { it.start })

        fun at(time: Instant): Double? =
            byStart.floorEntry(time)?.value?.takeIf { it.end > time }?.pence
    }

    companion object {
        /** Octopus's days start and end at midnight here. */
        val ZONE: ZoneId = ZoneId.of("Europe/London")

        const val EVERY_MS = 15 * 60_000L
        const val RETRY_MS = 60_000L
        private const val HOME_HOURS = 6L
        /** The most prices that Octopus gives at once. */
        private const val PAGE_SIZE = 1500
        /** Tokens last an hour. */
        private const val TOKEN_SECONDS = 50 * 60L
        /** A power reading older than this says nothing about now. */
        private const val RECENT_SECONDS = 5 * 60L
        /** Volume correction of 1.02264, and a typical calorific value of 39.5 MJ/m³. */
        private const val KWH_PER_CUBIC_METRE = 1.02264 * 39.5 / 3.6

        private val TARIFF = Regex("[EG]-[A-Z0-9]+-(.+)-[A-P]")

        /** The product that a tariff such as `E-1R-AGILE-24-10-01-C` belongs to, or null. */
        fun productOf(tariff: String): String? = TARIFF.matchEntire(tariff)?.groupValues?.get(1)

        private fun product(tariff: String) =
            productOf(tariff) ?: throw IOException("Unknown tariff $tariff")

        const val SIGN_IN =
            "mutation(\$key: String!) { obtainKrakenToken(input: {APIKey: \$key}) { token } }"
        const val ACCOUNTS = "{ viewer { accounts { number } } }"
        const val POINTS = "{ loyaltyPointLedgers { balanceCarriedForward } }"
        const val GAS_UNITS =
            """query(${'$'}account: String!) { account(accountNumber: ${'$'}account) {
                gasAgreements(active: true) { meterPoint { meters(includeInactive: true) { serialNumber consumptionUnits } } }
            } }"""
        const val DEVICES =
            """query(${'$'}account: String!) { account(accountNumber: ${'$'}account) {
                electricityAgreements(active: true) { meterPoint { meters(includeInactive: false) { smartImportElectricityMeter { deviceId } } } }
            } }"""
        const val POWER =
            "query(\$device: String!) { smartMeterTelemetry(deviceId: \$device) { readAt demand } }"
        const val CARBON =
            "query(\$postcode: String!) { getProjectedRegionalCarbonIntensity(postcode: \$postcode) { projectedRegionalCarbonIntensity { periodStart value index } } }"
        private const val PRICED = "displayName tariffCode isExport standingCharge unitRate"
        private const val VARYING = "displayName tariffCode isExport standingCharge"
        const val SUMMARY =
            """query(${'$'}account: String!) { account(accountNumber: ${'$'}account) {
                balanceDetails(includeAllLedgers: true) { amountAsMinorUnits }
                electricityAgreements(active: true) { validTo tariff {
                    ... on StandardTariff { $PRICED }
                    ... on PrepayTariff { $PRICED }
                    ... on HalfHourlyTariff { $VARYING }
                    ... on DayNightTariff { $VARYING }
                    ... on ThreeRateTariff { $VARYING }
                    ... on FourRateEvTariff { $VARYING }
                } }
                gasAgreements(active: true) { validTo tariff { $PRICED } }
                paymentSchedules(active: true, first: 1) { edges { node { paymentAmount paymentFrequency } } }
                bills(first: 1, orderBy: ISSUED_DATE_DESC) { edges { node { fromDate toDate ... on StatementType { totalCharges { grossTotal } transactions(first: 20) { edges { node { ... on Charge { consumption { startDate endDate } } } } } } } } }
            } }"""

        /** Answered by the server of Octopus's own app, whose API isn't documented. */
        const val SESSIONS =
            """query(${'$'}account: String!) { savingSessions {
                events(includeDev: false) { id startAt endAt rewardPerKwhInOctoPoints }
                account(accountNumber: ${'$'}account) { joinedEvents { eventId } }
            } }"""
    }
}
