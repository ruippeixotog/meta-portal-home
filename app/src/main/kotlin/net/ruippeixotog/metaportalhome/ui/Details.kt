package net.ruippeixotog.metaportalhome.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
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
        is Detail.Videos -> VideosDetail(detail)
        is Detail.VideoSearch -> VideoSearchDetail(detail)
        is Detail.Weather -> WeatherDetail(detail)
        is Detail.Rates -> RatesDetail(detail)
        is Detail.Event -> EventDetail(detail.event)
        is Detail.Directions -> DirectionsDetail(detail)
        is Detail.PlaceSearch -> PlaceSearchDetail(detail)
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

/**
 * The title of a detail view, with an optional control at the [end], level with the close button.
 */
@Composable
internal fun Heading(
    name: String,
    note: String? = null,
    noteColor: Color = soft,
    end: (@Composable () -> Unit)? = null,
) =
    Row(
        Modifier.fillMaxWidth().padding(end = 64.dp, bottom = 22.dp),
        Arrangement.SpaceBetween,
    ) {
        Column(Modifier.weight(1f)) {
            Words(name, Type.heading, lines = 2)
            if (note != null) Words(note, Type.body, noteColor, lines = 2)
        }
        // As high as the sheet's close button, which sits 12 dp above the content.
        if (end != null)
            Box(Modifier.offset(y = (-12).dp).height(56.dp), Alignment.Center) { end() }
    }
