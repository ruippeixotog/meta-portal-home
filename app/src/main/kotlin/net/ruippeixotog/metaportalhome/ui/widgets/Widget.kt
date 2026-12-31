package net.ruippeixotog.metaportalhome.ui.widgets

import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import net.ruippeixotog.metaportalhome.core.*
import net.ruippeixotog.metaportalhome.core.sources.*
import net.ruippeixotog.metaportalhome.ui.*

/**
 * Draws a widget of the layout, or asks to sign in to its source.
 *
 * To add one:
 * 1. Describe it in core's [WidgetConfig], with the Home Assistant entities it follows.
 * 2. Write the function that draws it in this package, in a file of its own, like [ClockWidget].
 *    Follow `docs/design.md`.
 * 3. List it in [Widget].
 *
 * For a detail view, add an entry to [Detail], draw it in the widget's file and list it in
 * [DetailBody].
 */
@Composable
fun Widget(widget: WidgetConfig, modifier: Modifier) {
    val engine = LocalEngine.current
    val key = widget.source
    val status = key?.let { engine.sources[it]?.status }?.collectAsState()?.value
    if (key != null && status == Status.SIGN_IN) return SignInCard(key, modifier)
    when (widget) {
        is WidgetConfig.Clock -> ClockWidget(modifier)
        is WidgetConfig.Weather -> WeatherWidget(widget, modifier)
        is WidgetConfig.Light -> LightWidget(widget, modifier)
        is WidgetConfig.Switch -> SwitchWidget(widget, modifier)
        is WidgetConfig.Sensors -> SensorsWidget(widget, modifier)
        is WidgetConfig.Climate -> ClimateWidget(widget, modifier)
        is WidgetConfig.Media -> MediaWidget(widget, modifier)
        is WidgetConfig.Vacuum -> VacuumWidget(widget, modifier)
        is WidgetConfig.Action -> ActionWidget(widget, modifier)
        is WidgetConfig.EnergyRates -> RatesWidget(widget, modifier)
        is WidgetConfig.Calendar -> CalendarWidget(widget, modifier)
        is WidgetConfig.Stocks -> StocksWidget(widget, modifier)
        is WidgetConfig.Directions -> DirectionsWidget(widget, modifier)
        is WidgetConfig.Videos -> VideosWidget(widget, modifier)
        is WidgetConfig.Music -> MusicWidget(widget, modifier)
    }
}

@Composable
private fun SignInCard(source: String, modifier: Modifier) {
    val engine = LocalEngine.current
    val signIn = LocalSignIn.current
    val error by engine.login.error.collectAsState()
    Card(modifier, { signIn(source) }) {
        val title = engine.config.sources.getValue(source).title
        val centered = Type.label.copy(textAlign = TextAlign.Center)
        FirstFit(
            listOf(
                {
                    Column(
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Words("Sign in", Type.title)
                        Words(title, centered, soft, lines = 2)
                        error
                            ?.takeIf { it.first == source }
                            ?.let {
                                Words(it.second, centered, LocalPalette.current.bad, lines = 3)
                            }
                    }
                },
                { Words("Sign in to $title", centered, lines = 3) },
            ),
            Modifier.align(Alignment.Center),
        )
    }
}
