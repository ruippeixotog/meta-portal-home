package net.ruippeixotog.metaportalhome.core.assistant.tools

import java.time.Instant
import java.time.ZoneId
import kotlin.math.roundToInt
import kotlinx.serialization.json.*
import net.ruippeixotog.metaportalhome.core.PriceLimits
import net.ruippeixotog.metaportalhome.core.num
import net.ruippeixotog.metaportalhome.core.sources.Rate
import net.ruippeixotog.metaportalhome.core.sources.cheapest

/** The electricity prices of a widget, called [name] on the screen. [rates] gives those ahead. */
class Tariff(val name: String, val limits: PriceLimits, val rates: () -> List<Rate>)

/**
 * Electricity prices by the half hour. Home Assistant's own tools leave them out, as they are in an
 * attribute that it doesn't share with assistants.
 */
fun electricityTool(tariffs: List<Tariff>, zone: ZoneId = ZoneId.systemDefault()) =
    Tool(
        "get_electricity_prices",
        "The price of electricity at home, now and in each half hour ahead that has a price, and the cheapest time to use it. Use it for any question about energy prices or when to run an appliance.",
        parameters(
            "hours" to
                field(
                    "number",
                    "How long the electricity is needed for, to find the cheapest time. 2 when not said",
                ),
        ),
    ) { args, _ ->
        val slots = ((args.num("hours") ?: 2.0) * 2).roundToInt().coerceIn(1, 48)
        val known = tariffs.map { it to it.rates() }.filter { (_, rates) -> rates.isNotEmpty() }
        if (known.isEmpty()) return@Tool failure("Electricity prices aren't available right now")
        fun Instant.local() = atZone(zone).toLocalDateTime().toString()
        fun pence(price: Double) = (price * 100).roundToInt() / 100.0
        ToolResult(
            buildJsonArray {
                known.forEach { (tariff, rates) ->
                    addJsonObject {
                        put("name", tariff.name)
                        put("unit", "pence per kWh")
                        cheapest(rates, slots)?.let { (start, average) ->
                            putJsonObject("cheapest") {
                                put("start", start.local())
                                put("end", start.plusSeconds(slots * 1800L).local())
                                put("average_price", pence(average))
                            }
                        }
                        putJsonArray("half_hours") {
                            rates.forEach {
                                addJsonObject {
                                    put("start", it.start.local())
                                    put("price", pence(it.pence))
                                    put("level", tariff.limits.levelOf(it.pence).name.lowercase())
                                }
                            }
                        }
                    }
                }
            },
        )
    }
