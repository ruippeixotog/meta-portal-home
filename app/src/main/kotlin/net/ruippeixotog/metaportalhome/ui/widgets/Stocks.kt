package net.ruippeixotog.metaportalhome.ui.widgets

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.util.Locale
import kotlin.math.abs
import kotlinx.coroutines.CancellationException
import net.ruippeixotog.metaportalhome.core.*
import net.ruippeixotog.metaportalhome.core.sources.*
import net.ruippeixotog.metaportalhome.ui.*

private val QuoteType = type(19.sp, 600)
private val ChangeType = type(16.sp, 600)
private val quoteGap = 14.dp

@Composable
internal fun StocksWidget(w: WidgetConfig.Stocks, modifier: Modifier) {
    val open = LocalOpen.current
    val p = LocalPalette.current
    val quotes by LocalEngine.current.source<StockBoard>(w.source).quotes.collectAsState()
    val names = w.symbols.map { it.name ?: quotes[it.symbol]?.name ?: it.symbol }
    val prices =
        w.symbols.map { s -> quotes[s.symbol]?.let { money(it.price, it.currency) } ?: "—" }
    val changes = w.symbols.map { s -> quotes[s.symbol]?.let { percent(it.percent) } ?: "" }
    Card(modifier, padding = 0.dp) {
        BoxWithConstraints(Modifier.fillMaxSize()) {
            val top = edge(20.dp)
            val heading = linesHeight(Type.title) + 8.dp
            val share = (maxHeight - top * 2 - heading) / w.symbols.size.coerceAtLeast(1)
            val small = maxHeight < 230.dp && share < 56.dp
            val row =
                if (small)
                    ((maxHeight - 20.dp) / w.symbols.size.coerceAtLeast(1)).coerceIn(48.dp, 82.dp)
                else share.coerceIn(56.dp, 82.dp)
            val priceWidth = maxOf(84.dp, textWidth(prices, QuoteType))
            val nameWidth = textWidth(names, QuoteType)
            // The space in a row for the name and the chart. A name can shrink to give the chart
            // room, and without room for either the price goes under the name.
            val room = maxWidth - 44.dp - priceWidth - quoteGap
            val stacked = room < minOf(nameWidth * 0.8f, 90.dp)
            // How much a price and its change shrink to share a line.
            val line = textWidth(prices, Type.body) + textWidth(changes, ChangeType)
            val shrink = if (stacked) minOf(1f, (maxWidth - 52.dp) / line) else 1f
            val chart =
                listOf(1f, 0.85f)
                    .map { room - quoteGap - nameWidth * it }
                    .firstOrNull { it >= 32.dp }
                    ?.coerceAtMost(if (maxWidth > 340.dp) 96.dp else 62.dp)
                    ?.takeIf { !stacked }
            LazyColumn(
                Modifier.fillMaxSize(),
                contentPadding =
                    PaddingValues(horizontal = 12.dp, vertical = if (small) 10.dp else top),
                verticalArrangement = if (small) Arrangement.Center else Arrangement.Top,
            ) {
                if (!small)
                    item {
                        Words(
                            w.title,
                            Type.title,
                            modifier = Modifier.padding(start = 10.dp, bottom = 8.dp),
                        )
                    }
                itemsIndexed(w.symbols) { i, ref ->
                    val q = quotes[ref.symbol]
                    val color = if ((q?.change ?: 0.0) >= 0) p.good else p.bad
                    val change: @Composable () -> Unit = {
                        if (q != null)
                            Words(
                                changes[i],
                                ChangeType.copy(fontSize = ChangeType.fontSize * shrink),
                                color,
                            )
                    }
                    Row(
                        Modifier.fillMaxWidth()
                            .press { open(Detail.Stock(w.source, ref)) }
                            .padding(horizontal = 10.dp)
                            .height(row),
                        Arrangement.spacedBy(quoteGap),
                        Alignment.CenterVertically,
                    ) {
                        if (stacked)
                            Column {
                                Words(names[i], QuoteType, least = 14.sp)
                                Row(
                                    Modifier.fillMaxWidth(),
                                    Arrangement.spacedBy(6.dp),
                                    Alignment.CenterVertically,
                                ) {
                                    Words(
                                        prices[i],
                                        Type.body.copy(fontSize = Type.body.fontSize * shrink),
                                        modifier = Modifier.weight(1f),
                                    )
                                    change()
                                }
                            }
                        else {
                            Column(Modifier.weight(1f)) {
                                Words(names[i], QuoteType, least = 15.sp)
                                if (!small) Words(ref.symbol, Type.label, soft)
                            }
                            if (q != null && chart != null)
                                LineChart(
                                    q.points,
                                    color,
                                    Modifier.size(chart, 36.dp),
                                    q.reference,
                                    2.dp,
                                    false,
                                    until = q.until,
                                )
                            Column(
                                Modifier.width(priceWidth),
                                horizontalAlignment = Alignment.End,
                            ) {
                                Words(prices[i], QuoteType)
                                change()
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun StockDetail(d: Detail.Stock) {
    val p = LocalPalette.current
    val board = LocalEngine.current.source<StockBoard>(d.source)
    val live by board.quotes.collectAsState()
    var range by remember { mutableStateOf(StockRange.DAY) }
    var scrub by remember { mutableStateOf<Point?>(null) }
    var failed by remember { mutableStateOf(false) }
    val loaded = remember { mutableStateMapOf<StockRange, Quote>() }
    LaunchedEffect(range) {
        failed = false
        try {
            loaded[range] = board.quote(d.ref.symbol, range)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            failed = true
        }
    }
    val q = loaded[range] ?: live[d.ref.symbol].takeIf { range == StockRange.DAY }
    val any = q ?: loaded.values.firstOrNull() ?: live[d.ref.symbol]
    val price = scrub?.value ?: any?.price
    val change = if (q != null && price != null) price - q.reference else null
    val color = if ((q?.change ?: 0.0) >= 0) p.good else p.bad
    Column(Modifier.width(900.dp)) {
        Heading(
            d.ref.name ?: any?.name ?: d.ref.symbol,
            listOfNotNull(
                    d.ref.symbol,
                    any?.exchange,
                    if (any?.open == false) "Market closed" else null,
                )
                .joinToString("  ·  "),
        )
        Row {
            Words(
                price?.let { money(it, any!!.currency) } ?: "—",
                Type.display,
                modifier = Modifier.alignByBaseline(),
            )
            if (change != null)
                Words(
                    "${if (change >= 0) "+" else "−"}${amount2(abs(change))}  (${percent(change / q!!.reference * 100)})",
                    type(22.sp, 600),
                    if (change >= 0) p.good else p.bad,
                    Modifier.alignByBaseline().padding(start = 18.dp),
                )
        }
        Words(
            scrub
                ?.time
                ?.show(
                    if (range == StockRange.DAY || range == StockRange.WEEK) "EEE d MMM, HH:mm"
                    else "d MMMM yyyy",
                ) ?: " ",
            Type.body,
            soft,
        )
        Box(Modifier.fillMaxWidth().height(250.dp).padding(top = 14.dp), Alignment.Center) {
            if (q != null)
                TimeChart(
                    q.points,
                    color,
                    208.dp,
                    Modifier,
                    q.reference,
                    folded = range == StockRange.WEEK,
                    until = q.until,
                ) {
                    scrub = it
                }
            else if (failed) Words("Prices aren’t available right now", Type.body, soft)
        }
        Row(Modifier.padding(top = 18.dp, bottom = 14.dp), Arrangement.spacedBy(10.dp)) {
            StockRange.entries.forEach { r ->
                Pill(r.label, chosen = r == range) {
                    scrub = null
                    range = r
                }
            }
        }
        if (any != null)
            Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(48.dp)) {
                fun span(low: Double?, high: Double?) =
                    if (low == null || high == null) "—"
                    else "${money(low, any.currency)} – ${money(high, any.currency)}"
                Box(Modifier.weight(1f)) { Fact("Day range", span(any.dayLow, any.dayHigh)) }
                Box(Modifier.weight(1f)) { Fact("52 weeks", span(any.yearLow, any.yearHigh)) }
            }
    }
}

private fun amount2(n: Double) = String.format(Locale.UK, "%,.2f", n)
