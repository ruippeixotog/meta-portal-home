package net.ruippeixotog.metaportalhome.core.sources

import java.time.Instant
import java.time.LocalDate
import kotlinx.coroutines.flow.StateFlow

private const val HALF_HOUR = 1800L

data class Rate(val start: Instant, val end: Instant, val pence: Double)

/** The rates that end after [now], in order. */
fun List<Rate>.ahead(now: Instant): List<Rate> = distinctBy {
    it.start
}
    .sortedBy { it.start }
    .filter { it.end > now }

/** Splits rates that last longer into half hours, between [from] and [until]. */
fun List<Rate>.halfHours(from: Instant, until: Instant): List<Rate> = flatMap { rate ->
    generateSequence(maxOf(rate.start, from)) { it.plusSeconds(HALF_HOUR) }
        .takeWhile { it < minOf(rate.end, until) }
        .map { Rate(it, it.plusSeconds(HALF_HOUR), rate.pence) }
        .toList()
}

/** The start of the cheapest [slots] half hours in a row, and their average price. */
fun cheapest(rates: List<Rate>, slots: Int = 4): Pair<Instant, Double>? =
    rates
        .windowed(slots)
        .minByOrNull { w -> w.sumOf { it.pence } }
        ?.let { w -> w.first().start to w.sumOf { it.pence } / slots }

enum class Fuel {
    ELECTRICITY,
    GAS,
    /** Electricity sent to the grid, which is paid for. */
    EXPORT,
}

/** Energy used in the half hour from [start]. [pence] is null when its price is unknown. */
data class Used(val start: Instant, val kwh: Double, val pence: Double?)

/**
 * Energy used over some days, in order, as far as the supplier has received it. [standing] has each
 * day's standing charge in pence. [estimated] is set when gas was converted from a volume.
 */
data class Usage(
    val used: List<Used>,
    val standing: Map<LocalDate, Double>,
    val estimated: Boolean = false,
)

/** An agreement to supply a fuel. Prices are in pence, and null when they vary through the day. */
data class Supply(
    val fuel: Fuel,
    val tariff: String,
    val until: Instant?,
    val unitRate: Double?,
    val standingCharge: Double?,
)

/** What was charged for the energy used between two days. */
data class Bill(val from: LocalDate?, val to: LocalDate?, val pence: Int?)

/** An account with a supplier. A positive [balance], in pence, is in credit. */
data class AccountSummary(
    val balance: Int?,
    val supplies: List<Supply>,
    /** The regular payment, in pence, with how often it is taken. */
    val payment: Pair<Int, String>?,
    val lastBill: Bill?,
    val points: Int?,
)

/** A time when using less electricity is rewarded, with [points] for each kWh saved. */
data class SavingSession(
    val start: Instant,
    val end: Instant,
    val points: Int?,
    val joined: Boolean,
)

/** The carbon intensity of the local grid in the half hour from [start], in g/kWh. */
data class Carbon(val start: Instant, val intensity: Double, val level: String?)

/** What an energy supplier knows about a customer. Requests throw when they can't be answered. */
interface EnergyAccount {
    suspend fun summary(): AccountSummary

    /** Energy used from the start of [from] to the end of [to]. */
    suspend fun usage(fuel: Fuel, from: LocalDate, to: LocalDate): Usage

    /** Electricity in use now, in watts, or null without a device that measures it. */
    suspend fun power(): Double?

    suspend fun savingSessions(): List<SavingSession>

    suspend fun carbon(): List<Carbon>
}

/** Electricity prices, and the customer's account where the source has access to it. */
interface EnergySource : Source {
    /** By the half hour, from now until the last known price or the end of tomorrow. */
    val rates: StateFlow<List<Rate>>
    val account: EnergyAccount?
}
