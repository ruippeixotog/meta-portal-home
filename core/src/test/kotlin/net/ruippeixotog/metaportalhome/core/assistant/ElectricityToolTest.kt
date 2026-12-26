package net.ruippeixotog.metaportalhome.core.assistant

import java.time.Instant
import java.time.ZoneId
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import net.ruippeixotog.metaportalhome.core.PriceLimits
import net.ruippeixotog.metaportalhome.core.assistant.tools.Tariff
import net.ruippeixotog.metaportalhome.core.assistant.tools.electricityTool
import net.ruippeixotog.metaportalhome.core.num
import net.ruippeixotog.metaportalhome.core.obj
import net.ruippeixotog.metaportalhome.core.objects
import net.ruippeixotog.metaportalhome.core.parseObject
import net.ruippeixotog.metaportalhome.core.sources.Entity
import net.ruippeixotog.metaportalhome.core.sources.ahead
import net.ruippeixotog.metaportalhome.core.sources.rates
import net.ruippeixotog.metaportalhome.core.str

class ElectricityToolTest {
    private val start = Instant.parse("2026-12-25T23:00:00Z")

    /** A day-rates event with half-hourly prices in pounds. */
    private fun day(from: Instant, vararg pounds: Double) =
        pounds
            .mapIndexed { i, price ->
                val at = from.plusSeconds(i * 1800L)
                """{"start":"$at","end":"${at.plusSeconds(1800)}","value_inc_vat":$price}"""
            }
            .let { Entity("event.rates", "", parseObject("""{"rates":[${it.joinToString()}]}""")) }

    private val days =
        listOf(day(start.plusSeconds(3600), -0.0134, 0.0044, 0.35), day(start, 0.1276, 0.2287))

    private fun ask(now: Instant, hours: Double? = null): JsonElement = runBlocking {
        val tariff = Tariff("Electricity", PriceLimits()) { days.flatMap { it.rates() }.ahead(now) }
        val args = JsonObject(hours?.let { mapOf("hours" to JsonPrimitive(it)) }.orEmpty())
        electricityTool(listOf(tariff), ZoneId.of("Europe/London")).run(args) { false }.answer
    }

    @Test
    fun `prices ahead are given in order, with their levels`() {
        val rates = ask(start.plusSeconds(600)).jsonArray.single().jsonObject.objects("half_hours")
        assertEquals("2026-12-25T23:00", rates.first().str("start"))
        assertEquals("2026-12-26T00:00", rates[2].str("start"))
        assertEquals(listOf(12.76, 22.87, -1.34, 0.44, 35.0), rates.map { it.num("price") })
        assertEquals(
            listOf("low", "medium", "negative", "low", "high"),
            rates.map { it.str("level") },
        )
        assertEquals(
            4,
            ask(start.plusSeconds(1800)).jsonArray.single().jsonObject.objects("half_hours").size,
        )
    }

    @Test
    fun `the cheapest time is as long as needed`() {
        fun cheapest(hours: Double?) =
            ask(start, hours).jsonArray.single().jsonObject.obj("cheapest")
        val hour = assertNotNull(cheapest(1.0))
        assertEquals("2026-12-26T00:00", hour.str("start"))
        assertEquals("2026-12-26T01:00", hour.str("end"))
        assertEquals(-0.45, hour.num("average_price"))
        assertEquals("2026-12-25T23:00", cheapest(null)?.str("start"))
        assertNull(cheapest(6.0))
    }

    @Test
    fun `missing prices are explained`() {
        assertNotNull(ask(start.plusSeconds(86_400)).jsonObject.str("error"))
    }
}
