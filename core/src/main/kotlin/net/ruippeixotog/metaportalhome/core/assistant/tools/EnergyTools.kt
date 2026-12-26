package net.ruippeixotog.metaportalhome.core.assistant.tools

import java.io.IOException
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import java.time.temporal.ChronoUnit
import kotlin.math.roundToInt
import kotlinx.serialization.json.*
import net.ruippeixotog.metaportalhome.core.sources.EnergyAccount
import net.ruippeixotog.metaportalhome.core.sources.Fuel
import net.ruippeixotog.metaportalhome.core.sources.Usage
import net.ruippeixotog.metaportalhome.core.sources.Used
import net.ruippeixotog.metaportalhome.core.str

private const val LONGEST_DAYS = 366L

/** What the assistant can look up in a customer's [account] with their energy supplier. */
fun energyTools(account: EnergyAccount, zone: ZoneId = ZoneId.systemDefault()): List<Tool> =
    listOf(
        usageTool(account, zone),
        lookup(
            "get_energy_account",
            "The household's account with its energy supplier: the balance, tariffs, regular payment, last bill and reward points. Amounts are in pounds.",
        ) {
            summary(account, zone)
        },
        lookup(
            "get_power_use",
            "How much electricity the whole home is using right now, in watts.",
        ) {
            val watts =
                account.power()
                    ?: return@lookup failure(
                        "There is no live reading. It needs a device such as the Octopus Home Mini",
                    )
            ToolResult(buildJsonObject { put("watts", watts.roundToInt()) })
        },
        lookup(
            "get_saving_sessions",
            "Octopus's coming Saving Sessions, when using less electricity than usual earns points, and whether the household has joined each. You can't join them: that is done in the Octopus app.",
        ) {
            val sessions = account.savingSessions()
            ToolResult(
                buildJsonObject {
                    putJsonArray("sessions") {
                        sessions.forEach {
                            addJsonObject {
                                put("start", it.start.local(zone))
                                put("end", it.end.local(zone))
                                it.points?.let { points -> put("points_per_kwh_saved", points) }
                                put("joined", it.joined)
                            }
                        }
                    }
                },
            )
        },
        lookup(
            "get_grid_carbon",
            "How green the electricity of the local grid will be: its forecast carbon intensity in each half hour ahead, in grams of CO2 per kWh. Lower is greener. For the cheapest time, use the electricity prices instead.",
        ) {
            val forecast = account.carbon()
            ToolResult(
                buildJsonObject {
                    putJsonArray("half_hours") {
                        forecast.forEach {
                            addJsonObject {
                                put("start", it.start.local(zone))
                                put("intensity", it.intensity.roundToInt())
                                it.level?.let { level -> put("level", level) }
                            }
                        }
                    }
                },
            )
        },
    )

private fun usageTool(account: EnergyAccount, zone: ZoneId) =
    lookup(
        "get_energy_usage",
        "How much energy the household used over some days, and what it cost, by the half hour, day or month. Readings arrive the day after, so today's are missing and yesterday's may be.",
        parameters(
            "fuel" to
                field(
                    "string",
                    "electricity when not said. export is electricity sent to the grid, as from solar panels",
                    Fuel.entries.map { it.name.lowercase() },
                ),
            "from" to field("string", "The first day, such as 2026-01-31. Yesterday when not said"),
            "to" to field("string", "The last day. The same as the first when not said"),
        ),
    ) { args ->
        val today = LocalDate.now(zone)
        fun day(key: String) = args.str(key)?.let { runCatching { LocalDate.parse(it) } }
        val from = (day("from") ?: Result.success(today.minusDays(1))).getOrNull()
        val to = (day("to") ?: Result.success(from ?: today)).getOrNull()
        if (from == null || to == null) return@lookup failure("Days must be like 2026-01-31")
        if (to < from || from > today) return@lookup failure("Those days aren't in the past")
        if (ChronoUnit.DAYS.between(from, to) >= LONGEST_DAYS)
            return@lookup failure("At most a year can be read at once")
        val fuel =
            Fuel.entries.firstOrNull { it.name.lowercase() == args.str("fuel") } ?: Fuel.ELECTRICITY
        val usage = account.usage(fuel, from, to)
        if (usage.used.isEmpty())
            return@lookup failure(
                "There are no readings for those days, or they haven't arrived yet",
            )
        ToolResult(report(usage, fuel, from, to, zone))
    }

private fun report(
    usage: Usage,
    fuel: Fuel,
    from: LocalDate,
    to: LocalDate,
    zone: ZoneId,
): JsonObject {
    val money = if (fuel == Fuel.EXPORT) "earned_pounds" else "cost_pounds"

    /** Without the cost when any of its prices is unknown. */
    fun JsonObjectBuilder.amounts(used: List<Used>, standing: Double) {
        put("kwh", hundredths(used.sumOf { it.kwh }))
        if (used.all { it.pence != null })
            put(money, hundredths((used.sumOf { it.pence!! } + standing) / 100))
    }
    fun Used.day() = start.atZone(zone).toLocalDate()
    return buildJsonObject {
        putJsonObject("total") { amounts(usage.used, usage.standing.values.sum()) }
        put("standing_charges_pounds", hundredths(usage.standing.values.sum() / 100))
        put("readings_until", usage.used.last().start.plusSeconds(1800).local(zone))
        if (usage.estimated) put("note", "Converted from cubic metres, so approximate")
        if (from == to)
            putJsonArray("half_hours_without_standing_charge") {
                usage.used.forEach {
                    addJsonObject {
                        put("start", it.start.local(zone))
                        amounts(listOf(it), 0.0)
                    }
                }
            }
        else if (ChronoUnit.DAYS.between(from, to) < 31)
            putJsonArray("days") {
                usage.used
                    .groupBy { it.day() }
                    .forEach { (day, used) ->
                        addJsonObject {
                            put("day", day.toString())
                            amounts(used, usage.standing[day] ?: 0.0)
                        }
                    }
            }
        else
            putJsonArray("months") {
                usage.used
                    .groupBy { YearMonth.from(it.day()) }
                    .forEach { (month, used) ->
                        addJsonObject {
                            put("month", month.toString())
                            amounts(
                                used,
                                usage.standing
                                    .filterKeys { YearMonth.from(it) == month }
                                    .values
                                    .sum(),
                            )
                        }
                    }
            }
    }
}

private suspend fun summary(account: EnergyAccount, zone: ZoneId): ToolResult {
    val known = account.summary()
    return ToolResult(
        buildJsonObject {
            known.balance?.let {
                put("balance", it / 100.0)
                if (it != 0) put("balance_is", if (it < 0) "owed to the supplier" else "in credit")
            }
            putJsonArray("tariffs") {
                known.supplies.forEach {
                    addJsonObject {
                        put("fuel", it.fuel.name.lowercase())
                        put("name", it.tariff)
                        it.unitRate?.let { rate -> put("pence_per_kwh", hundredths(rate)) }
                        it.standingCharge?.let { charge ->
                            put("standing_charge_pence_per_day", hundredths(charge))
                        }
                        it.until?.let { end ->
                            put("ends", end.atZone(zone).toLocalDate().toString())
                        }
                    }
                }
            }
            known.payment
                ?.takeIf { it.first > 0 }
                ?.let { (pence, frequency) ->
                    putJsonObject("regular_payment") {
                        put("amount", pence / 100.0)
                        put("frequency", frequency.lowercase())
                    }
                }
            known.lastBill?.let { bill ->
                putJsonObject("last_bill") {
                    bill.from?.let { put("from", it.toString()) }
                    bill.to?.let { put("to", it.toString()) }
                    bill.pence?.let { put("charges", it / 100.0) }
                }
            }
            known.points?.let { put("reward_points", it) }
        },
    )
}

/** A tool that reads from the supplier, and says so when it can't. */
private fun lookup(
    name: String,
    description: String,
    parameters: JsonObject? = null,
    read: suspend (JsonObject) -> ToolResult,
) =
    Tool(name, description, parameters, "Asking Octopus") { args, _ ->
        try {
            read(args)
        } catch (e: IOException) {
            failure("The energy supplier couldn't answer: ${e.message}")
        }
    }

internal fun Instant.local(zone: ZoneId) = atZone(zone).toLocalDateTime().toString()

internal fun hundredths(value: Double) = (value * 100).roundToInt() / 100.0
