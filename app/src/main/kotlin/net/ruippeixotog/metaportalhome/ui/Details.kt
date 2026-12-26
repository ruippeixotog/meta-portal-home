package net.ruippeixotog.metaportalhome.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter
import net.ruippeixotog.metaportalhome.Layout
import net.ruippeixotog.metaportalhome.LoginScan
import net.ruippeixotog.metaportalhome.Settings
import net.ruippeixotog.metaportalhome.core.*
import net.ruippeixotog.metaportalhome.core.sources.*
import net.ruippeixotog.metaportalhome.ui.widgets.*

@Composable
fun DetailBody(
    detail: Detail,
    settings: Settings,
    layout: Layout,
    background: Background,
    sun: Sun,
) =
    when (detail) {
        is Detail.Light -> LightDetail(detail)
        is Detail.Reading -> ReadingDetail(detail)
        is Detail.Switch -> SwitchDetail(detail)
        is Detail.Climate -> ClimateDetail(detail)
        is Detail.Media -> MediaDetail(detail)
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
        is Detail.Settings -> SettingsDetail(detail.section, settings, layout, background, sun)
    }

@Composable
internal fun Heading(name: String, note: String? = null, end: @Composable () -> Unit = {}) =
    Row(
        Modifier.fillMaxWidth().padding(end = 64.dp, bottom = 22.dp),
        Arrangement.SpaceBetween,
        Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Words(name, type(30.sp, 600), lines = 2)
            if (note != null) Words(note, Type.body, soft, lines = 2)
        }
        end()
    }

@Composable
private fun QrCode(text: String) {
    val cells =
        remember(text) {
            QRCodeWriter()
                .encode(text, BarcodeFormat.QR_CODE, 0, 0, mapOf(EncodeHintType.MARGIN to 0))
        }
    Canvas(
        Modifier.size(230.dp)
            .clip(RoundedCornerShape(24.dp))
            .background(Color.White)
            .padding(22.dp),
    ) {
        val cell = size.width / cells.width
        for (y in 0 until cells.height) for (x in 0 until cells.width) if (cells[x, y])
            drawRect(
                Color(0xFF15191B),
                Offset(x * cell, y * cell),
                Size(cell + 0.5f, cell + 0.5f),
            )
    }
}

@Composable
private fun SignInCodeDetail(code: DeviceCode) {
    val address = code.url.removePrefix("https://").removePrefix("www.")
    Column(Modifier.width(720.dp)) {
        Heading(
            "Sign in to Google",
            "On your phone, scan this or go to $address, then enter the code",
        )
        Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(44.dp), Alignment.CenterVertically) {
            QrCode(code.url)
            Column(Modifier.weight(1f)) {
                Words(code.code, type(46.sp, 600))
                Words(
                    "This closes by itself once you’ve signed in",
                    Type.body,
                    soft,
                    Modifier.padding(top = 10.dp),
                    2,
                )
            }
        }
    }
}

@Composable
private fun SignInScanDetail(scan: LoginScan) {
    val login = LocalEngine.current.login
    Column(Modifier.width(720.dp)) {
        Heading("Sign in to ${scan.name}", "Scan this with your phone’s camera")
        Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(44.dp), Alignment.CenterVertically) {
            QrCode(scan.url)
            Column(Modifier.weight(1f), Arrangement.spacedBy(22.dp)) {
                Words(
                    "Your phone needs to be on the same Wi-Fi. This closes by itself once you’ve signed in",
                    Type.body,
                    soft,
                    lines = 4,
                )
                Pill("Sign in here instead") { login.start(scan.key, here = true) {} }
            }
        }
    }
}
