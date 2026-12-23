package net.ruippeixotog.metaportalhome.core.assistant.tools

import kotlinx.serialization.json.*
import net.ruippeixotog.metaportalhome.core.sources.Quote

fun stocksTool(quotes: () -> List<Quote>) =
    Tool("get_stock_prices", "Today's prices of the stocks and funds on the dashboard.") { _, _ ->
        val found =
            quotes().ifEmpty {
                return@Tool failure("Prices aren't available right now")
            }
        ToolResult(
            buildJsonArray {
                found.forEach {
                    addJsonObject {
                        put("symbol", it.symbol)
                        put("name", it.name)
                        put("price", it.price)
                        put("currency", it.currency)
                        put("change_percent", it.percent)
                    }
                }
            },
            Card.Prices(found),
        )
    }
