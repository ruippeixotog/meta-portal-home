package net.ruippeixotog.metaportalhome.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import net.ruippeixotog.metaportalhome.Layout
import net.ruippeixotog.metaportalhome.Settings
import net.ruippeixotog.metaportalhome.core.Background
import net.ruippeixotog.metaportalhome.core.Sun
import net.ruippeixotog.metaportalhome.ui.settings.*
import net.ruippeixotog.metaportalhome.ui.signin.*
import net.ruippeixotog.metaportalhome.ui.widgets.*

@Composable
fun DetailBody(
    detail: Detail,
    settings: Settings,
    layout: Layout,
    background: Background,
    sun: Sun,
    idleAfter: Int,
) =
    when (detail) {
        is Detail.Light -> LightDetail(detail)
        is Detail.Reading -> ReadingDetail(detail)
        is Detail.Switch -> SwitchDetail(detail)
        is Detail.Climate -> ClimateDetail(detail)
        is Detail.Media -> MediaDetail(detail)
        is Detail.Vacuum -> VacuumDetail(detail)
        is Detail.Music -> MusicDetail(detail)
        is Detail.Weather -> WeatherDetail(detail)
        is Detail.Rates -> RatesDetail(detail)
        is Detail.Event -> EventDetail(detail.event)
        is Detail.Stock -> StockDetail(detail)
        is Detail.SignInCode -> SignInCodeDetail(detail.code)
        is Detail.SignInScan -> SignInScanDetail(detail.scan)
        is Detail.Calendars -> CalendarsDetail(detail, settings)
        is Detail.SignInForm -> SignInFormDetail(detail.name)
        is Detail.SignInPage -> SignInPageDetail(detail.page)
        Detail.GeminiKey -> GeminiKeyDetail()
        Detail.Voices -> VoicesDetail(settings)
        is Detail.Settings ->
            SettingsDetail(detail.section, settings, layout, background, sun, idleAfter)
    }

@Composable
internal fun Heading(name: String, note: String? = null, end: @Composable () -> Unit = {}) =
    Row(
        Modifier.fillMaxWidth().padding(end = 64.dp, bottom = 22.dp),
        Arrangement.SpaceBetween,
        Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Words(name, Type.heading, lines = 2)
            if (note != null) Words(note, Type.body, soft, lines = 2)
        }
        end()
    }
