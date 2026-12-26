package net.ruippeixotog.metaportalhome.ui.signin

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
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter
import net.ruippeixotog.metaportalhome.ui.*

/** A sheet that opens [url] on a phone, with [content] next to the code to scan. */
@Composable
internal fun ScanSheet(
    title: String,
    note: String,
    url: String,
    spacing: Dp,
    content: @Composable () -> Unit,
) =
    Column(Modifier.width(720.dp)) {
        Heading(title, note)
        Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(44.dp), Alignment.CenterVertically) {
            QrCode(url)
            Column(Modifier.weight(1f), Arrangement.spacedBy(spacing)) { content() }
        }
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
