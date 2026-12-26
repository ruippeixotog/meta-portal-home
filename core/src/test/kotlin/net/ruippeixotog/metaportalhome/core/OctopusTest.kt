package net.ruippeixotog.metaportalhome.core

import java.io.IOException
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import net.ruippeixotog.metaportalhome.core.assistant.tools.energyTools
import net.ruippeixotog.metaportalhome.core.sources.Bill
import net.ruippeixotog.metaportalhome.core.sources.Fuel
import net.ruippeixotog.metaportalhome.core.sources.Octopus
import net.ruippeixotog.metaportalhome.core.sources.Used
import okhttp3.Credentials
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest

class OctopusTest {
    private val server = MockWebServer()
    private val asked = ArrayList<String>()

    /** Answers by a part of the REST path, or of the GraphQL query. The first that matches wins. */
    private val answers = LinkedHashMap<String, String>()
    private val now = Instant.parse("2026-12-26T10:10:00Z")

    @BeforeTest
    fun start() {
        server.dispatcher =
            object : Dispatcher() {
                override fun dispatch(request: RecordedRequest): MockResponse {
                    val graph = "graphql" in request.path!!
                    val what =
                        if (graph) parseObject(request.body.readUtf8()).toString()
                        else request.path!!
                    synchronized(asked) { asked += what }
                    if ("obtainKrakenToken" in what)
                        return MockResponse()
                            .setBody("""{"data":{"obtainKrakenToken":{"token":"jwt"}}}""")
                    val expected =
                        when {
                            graph -> "jwt"
                            "products/" in what -> null
                            else -> Credentials.basic("key", "")
                        }
                    if (request.getHeader("Authorization") != expected)
                        return MockResponse().setResponseCode(401)
                    val answer = answers.entries.firstOrNull { it.key in what }?.value
                    return if (answer == null) MockResponse().setResponseCode(404)
                    else MockResponse().setBody(answer)
                }
            }
        server.start()
        answers["viewer"] = """{"data":{"viewer":{"accounts":[{"number":"A-1"}]}}}"""
        answers["/v1/accounts/A-1/"] =
            """{"number":"A-1","properties":[
            {"moved_out_at":"2025-01-01T00:00:00Z","electricity_meter_points":[{"mpan":"old","meters":[],"agreements":[]}]},
            {"moved_out_at":null,"postcode":"SW1A 1AA","electricity_meter_points":[
                {"mpan":"1","is_export":false,"meters":[{"serial_number":"gone"},{"serial_number":"S"}],"agreements":[
                    {"tariff_code":"E-1R-VAR-22-11-01-C","valid_from":"2025-01-01T00:00:00Z","valid_to":"2026-12-25T00:00:00Z"},
                    {"tariff_code":"E-1R-AGILE-24-10-01-C","valid_from":"2026-12-25T00:00:00Z","valid_to":null}]}],
             "gas_meter_points":[{"mprn":"2","meters":[{"serial_number":"G"}],"agreements":[
                {"tariff_code":"G-1R-VAR-22-11-01-C","valid_from":"2025-01-01T00:00:00Z","valid_to":null}]}]}]}"""
    }

    @AfterTest fun stop() = server.shutdown()

    private fun octopus(key: String = "key", tariff: String? = null) =
        server.url("/").toString().trimEnd('/').let {
            Octopus(OkHttpClient(), key, null, tariff, it, it) { now }
        }

    private fun results(vararg items: String, count: Int = items.size) =
        """{"count":$count,"results":[${items.joinToString()}]}"""

    private fun rate(from: String, to: String?, pence: Double, method: String? = null) =
        """{"value_inc_vat":$pence,"valid_from":"$from","valid_to":${to?.let { "\"$it\"" }},"payment_method":${method?.let { "\"$it\"" }}}"""

    @Test
    fun `half-hourly prices of a public tariff need no key`() = runBlocking {
        answers["E-1R-AGILE-24-10-01-C/standard-unit-rates/"] =
            results(
                rate("2026-12-26T10:30:00Z", "2026-12-26T11:00:00Z", -1.5),
                rate("2026-12-26T10:00:00Z", "2026-12-26T10:30:00Z", 12.0),
            )
        val octopus = octopus(key = "", tariff = "E-1R-AGILE-24-10-01-C")
        assertNull(octopus.account)
        val rates = octopus.readRates()
        assertEquals(listOf(12.0, -1.5), rates.map { it.pence })
        assertEquals(Instant.parse("2026-12-26T10:00:00Z"), rates.first().start)
        assertTrue("/v1/products/AGILE-24-10-01/electricity-tariffs/" in asked.single())
    }

    @Test
    fun `a fixed price is split into half hours until the end of tomorrow`() = runBlocking {
        answers["/standard-unit-rates/"] =
            results(
                rate("2026-10-01T00:00:00Z", null, 30.0, "NON_DIRECT_DEBIT"),
                rate("2026-10-01T00:00:00Z", null, 25.0, "DIRECT_DEBIT"),
            )
        val rates = octopus("", "E-1R-VAR-22-11-01-C").readRates()
        assertEquals(28 + 48, rates.size)
        assertEquals(setOf(25.0), rates.map { it.pence }.toSet())
        assertEquals(Instant.parse("2026-12-28T00:00:00Z"), rates.last().end)
    }

    @Test
    fun `the account gives the tariff in force`() = runBlocking {
        answers["AGILE-24-10-01-C/standard-unit-rates/"] =
            results(rate("2026-12-26T10:00:00Z", "2026-12-26T10:30:00Z", 12.0))
        assertEquals(12.0, octopus().readRates().single().pence)
        assertTrue(asked.none { "VAR-22-11-01" in it })
    }

    @Test
    fun `usage is priced by the tariff of each day`() = runBlocking {
        answers["VAR-22-11-01-C/standard-unit-rates/"] =
            results(rate("2026-10-01T00:00:00Z", null, 20.0))
        answers["AGILE-24-10-01-C/standard-unit-rates/"] =
            results(rate("2026-12-25T00:00:00Z", "2026-12-25T00:30:00Z", 10.0))
        answers["/standing-charges/"] = results(rate("2026-10-01T00:00:00Z", null, 40.0))
        fun read(at: String, kwh: Double) = """{"consumption":$kwh,"interval_start":"$at"}"""
        val path = "/v1/electricity-meter-points/1/meters/S/consumption/"
        answers[
            "$path?period_from=2026-12-24T00%3A00%3A00Z&period_to=2026-12-26T00%3A00%3A00Z&page_size=1500&page=1"] =
            results(
                read("2026-12-25T00:30:00Z", 3.0),
                read("2026-12-25T00:00:00Z", 2.0),
                count = 1501,
            )
        answers[path] = results(read("2026-12-24T23:30:00Z", 1.0))
        val from = LocalDate.of(2026, 12, 24)
        val usage = octopus().usage(Fuel.ELECTRICITY, from, from.plusDays(1))
        assertEquals(
            listOf(
                Used(Instant.parse("2026-12-24T23:30:00Z"), 1.0, 20.0),
                Used(Instant.parse("2026-12-25T00:00:00Z"), 2.0, 20.0),
                Used(Instant.parse("2026-12-25T00:30:00Z"), 3.0, null),
            ),
            usage.used,
        )
        assertEquals(mapOf(from to 40.0, from.plusDays(1) to 40.0), usage.standing)
    }

    @Test
    fun `gas in cubic metres is converted`() = runBlocking {
        answers["gasAgreements"] =
            """{"data":{"account":{"gasAgreements":[{"meterPoint":{"meters":[{"serialNumber":"G","consumptionUnits":"m3"}]}}]}}}"""
        answers["/gas-tariffs/"] = results(rate("2026-10-01T00:00:00Z", null, 6.0))
        answers["/v1/gas-meter-points/2/meters/G/consumption/"] =
            results("""{"consumption":1.0,"interval_start":"2026-12-25T00:00:00Z"}""")
        val day = LocalDate.of(2026, 12, 25)
        val usage = octopus().usage(Fuel.GAS, day, day)
        assertTrue(usage.estimated)
        assertEquals(11.22, usage.used.single().kwh, 0.01)
    }

    @Test
    fun `a partial answer is used, and an empty one is a failure`() {
        runBlocking {
            answers["balanceDetails"] =
                """{"errors":[{"message":"no bills"}],"data":{"account":{"balanceDetails":{"amountAsMinorUnits":"-1234"},"bills":null,
                "electricityAgreements":[{"validTo":null,"tariff":{"displayName":"Agile Octopus","isExport":false,"standingCharge":37.65}}]}}}"""
            val summary = octopus().summary()
            assertEquals(-1234, summary.balance)
            assertEquals("Agile Octopus", summary.supplies.single().tariff)
            assertNull(summary.supplies.single().unitRate)
            assertNull(summary.lastBill)
            assertNull(summary.points)
            answers["balanceDetails"] =
                """{"errors":[{"message":"Nope"}],"data":{"account":null}}"""
            assertEquals("Nope", assertFailsWith<IOException> { octopus().summary() }.message)
        }
    }

    @Test
    fun `a bill has the dates of the energy it charges for`() = runBlocking {
        fun charge(from: String, to: String) =
            """{"node":{"consumption":{"startDate":"$from","endDate":"$to"}}}"""
        answers["balanceDetails"] =
            """{"data":{"account":{"bills":{"edges":[{"node":{"fromDate":"2026-10-31","toDate":"2026-11-28","totalCharges":{"grossTotal":4852},
            "transactions":{"edges":[${charge("2026-11-01", "2026-11-27")},{"node":{}},${charge("2026-10-28", "2026-10-31")}]}}}]}}}}"""
        assertEquals(
            Bill(LocalDate.of(2026, 10, 28), LocalDate.of(2026, 11, 27), 4852),
            octopus().summary().lastBill,
        )
    }

    @Test
    fun `old power readings are left out`() = runBlocking {
        answers["smartImportElectricityMeter"] =
            """{"data":{"account":{"electricityAgreements":[{"meterPoint":{"meters":[{"smartImportElectricityMeter":{"deviceId":"d"}}]}}]}}}"""
        fun reading(at: String) =
            """{"data":{"smartMeterTelemetry":[{"readAt":"$at","demand":"412.000"}]}}"""
        answers["smartMeterTelemetry"] = reading("2026-12-26T10:09:50+00:00")
        assertEquals(412.0, octopus().power())
        answers["smartMeterTelemetry"] = reading("2026-12-26T09:00:00+00:00")
        assertNull(octopus().power())
    }

    @Test
    fun `sessions that are over are left out`() = runBlocking {
        fun event(id: Int, day: Int) =
            """{"id":"$id","startAt":"2026-12-${day}T17:00:00+00:00","endAt":"2026-12-${day}T18:00:00+00:00","rewardPerKwhInOctoPoints":800}"""
        answers["savingSessions"] =
            """{"data":{"savingSessions":{"events":[${event(1, 20)},${event(3, 28)},${event(2, 27)}],"account":{"joinedEvents":[{"eventId":"2"}]}}}}"""
        assertEquals(listOf(true, false), octopus().savingSessions().map { it.joined })
    }

    @Test
    fun `the assistant gets usage by the day, with standing charges`() = runBlocking {
        answers["/standard-unit-rates/"] = results(rate("2026-10-01T00:00:00Z", null, 20.0))
        answers["/standing-charges/"] = results(rate("2026-10-01T00:00:00Z", null, 40.0))
        answers["/meters/S/consumption/"] =
            results(
                """{"consumption":2.0,"interval_start":"2026-12-24T00:00:00Z"}""",
                """{"consumption":1.0,"interval_start":"2026-12-23T00:00:00Z"}""",
            )
        val tool =
            energyTools(octopus(), ZoneId.of("Europe/London")).first {
                it.name == "get_energy_usage"
            }
        suspend fun ask(vararg args: Pair<String, String>) =
            tool
                .run(JsonObject(args.toMap().mapValues { JsonPrimitive(it.value) })) { false }
                .answer
                .jsonObject
        val answer = ask("from" to "2026-12-23", "to" to "2026-12-24")
        assertEquals(1.4, answer.obj("total")?.num("cost_pounds"))
        assertEquals(listOf(0.6, 0.8), answer.objects("days").map { it.num("cost_pounds") })
        assertNotNull(ask("from" to "2020-01-01", "to" to "2026-01-01").str("error"))
        assertNotNull(ask("from" to "soon").str("error"))
        assertNotNull(ask("fuel" to "export", "from" to "2026-12-23").str("error"))
    }

    @Test
    fun `mistakes in the layout are named`() {
        fun parse(source: String, widget: String = "") =
            ConfigParser.parse(
                "sources:\n  o: {type: octopus$source}\npages:\n  - title: A\n    widgets:\n" +
                    "      - {type: energy_rates, source: o$widget, at: [0, 0], size: [4, 2]}\n",
            )
        fun mistake(source: String, widget: String = "") =
            assertFailsWith<ConfigException> { parse(source, widget) }.message!!
        parse(", api_key: k, account: A-1234ABCD")
        parse(", tariff: E-1R-AGILE-24-10-01-C")
        assertTrue("either an api_key or a tariff" in mistake(""))
        assertTrue("either an api_key or a tariff" in mistake(", api_key: k, tariff: E-1R-A-1-C"))
        assertTrue("not a tariff's code" in mistake(", tariff: AGILE"))
        assertTrue("not an account number" in mistake(", api_key: k, account: 12"))
        assertTrue("only for a Home Assistant" in mistake(", api_key: k", ", today: event.a"))
    }
}
