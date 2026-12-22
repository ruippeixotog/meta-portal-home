package net.ruippeixotog.metaportalhome.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathOperation
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.unit.Dp
import kotlin.math.cos
import kotlin.math.sin

fun conditionName(condition: String) = when (condition) {
    "clear-night" -> "Clear"
    "partlycloudy" -> "Partly cloudy"
    "lightning" -> "Thunder"
    "lightning-rainy" -> "Thunderstorms"
    "snowy-rainy" -> "Sleet"
    "windy", "windy-variant" -> "Windy"
    "pouring" -> "Heavy rain"
    "exceptional" -> "Extreme"
    "unknown", "unavailable" -> "—"
    else -> condition.replaceFirstChar { it.uppercase() }
}

private val sun = Color(0xFFFFC24D)
private val moon = Color(0xFFC9D4F2)
private val rain = Color(0xFF5FA4F5)

/** A Home Assistant weather condition, drawn. */
@Composable
fun WeatherArt(condition: String, size: Dp, modifier: Modifier = Modifier, night: Boolean = false) {
    val dark = LocalPalette.current.dark
    val top = if (dark) Color(0xFFDCE3E6) else Color(0xFFB9C3C9)
    val low = if (dark) Color(0xFF9CA9B0) else Color(0xFF8E9BA3)
    Canvas(modifier.size(size)) {
        val u = this.size.minDimension / 100
        fun light(x: Float, y: Float, r: Float) = if (night) moonAt(x * u, y * u, r * u) else sunAt(x * u, y * u, r * u, u)
        when (condition) {
            "sunny" -> sunAt(50 * u, 50 * u, 23 * u, u)
            "clear-night" -> moonAt(50 * u, 50 * u, 30 * u)
            "partlycloudy" -> { light(64f, 36f, 17f); cloud(6f, 34f, .84f, u, top, low) }
            "rainy", "pouring", "lightning-rainy", "lightning", "snowy", "snowy-rainy", "hail" -> {
                cloud(9f, 10f, .84f, u, top, low)
                val drops = if (condition == "pouring") listOf(24f, 39f, 54f, 69f) else listOf(30f, 50f, 70f)
                if (condition == "snowy") drops.forEachIndexed { i, x -> drawCircle(if (dark) Color.White else Color(0xFF8FBCEB), 4.2f * u, Offset(x * u, (76 + i % 2 * 12) * u)) }
                else if (condition != "lightning") drops.forEachIndexed { i, x ->
                    if (condition == "snowy-rainy" && i == 1) drawCircle(Color(0xFF8FBCEB), 4.2f * u, Offset(x * u, 84 * u))
                    else drawLine(rain, Offset((x + 3) * u, (74 + i % 2 * 5) * u), Offset((x - 2) * u, (88 + i % 2 * 5) * u), 5 * u, StrokeCap.Round)
                }
                if ("lightning" in condition) drawPath(Path().apply {
                    moveTo(53 * u, 52 * u); lineTo(38 * u, 76 * u); lineTo(49 * u, 76 * u); lineTo(43 * u, 96 * u); lineTo(63 * u, 69 * u); lineTo(52 * u, 69 * u); lineTo(59 * u, 52 * u); close()
                }, sun)
            }
            "fog" -> { cloud(9f, 6f, .84f, u, top, low); for (i in 0..1) drawLine(low, Offset((18 + i * 8) * u, (74 + i * 12) * u), Offset((82 - i * 8) * u, (74 + i * 12) * u), 5 * u, StrokeCap.Round) }
            "windy", "windy-variant" -> listOf(Triple(34f, 14f, 66f), Triple(51f, 22f, 84f), Triple(68f, 14f, 56f)).forEach { (y, from, to) -> drawLine(top, Offset(from * u, y * u), Offset(to * u, y * u), 7 * u, StrokeCap.Round) }
            else -> cloud(5f, 22f, .92f, u, top, low)
        }
    }
}

private fun DrawScope.sunAt(x: Float, y: Float, r: Float, u: Float) {
    for (i in 0 until 8) {
        val a = Math.PI * i / 4
        fun at(d: Float) = Offset(x + (cos(a) * d).toFloat(), y + (sin(a) * d).toFloat())
        drawLine(sun, at(r * 1.38f), at(r * 1.72f), 5.2f * u, StrokeCap.Round)
    }
    drawCircle(Brush.linearGradient(listOf(Color(0xFFFFD678), Color(0xFFFFAE35)), Offset(x - r, y - r), Offset(x + r, y + r)), r, Offset(x, y))
}

private fun DrawScope.moonAt(x: Float, y: Float, r: Float) {
    val disc = Path().apply { addOval(Rect(Offset(x, y), r)) }
    val bite = Path().apply { addOval(Rect(Offset(x + r * 0.48f, y - r * 0.32f), r * 0.86f)) }
    drawPath(Path().apply { op(disc, bite, PathOperation.Difference) }, moon)
}

private fun DrawScope.cloud(x: Float, y: Float, scale: Float, u: Float, top: Color, low: Color) {
    val s = scale * u
    fun circle(cx: Float, cy: Float, r: Float) = Path().apply { addOval(Rect(Offset(x * u + cx * s, y * u + cy * s), r * s)) }
    val shape = Path().apply {
        op(circle(28f, 42f, 19f), circle(52f, 30f, 25f), PathOperation.Union)
        op(this, circle(76f, 43f, 18f), PathOperation.Union)
        op(this, Path().apply { addRect(Rect(Offset(x * u + 28 * s, y * u + 38 * s), Size(48 * s, 23 * s))) }, PathOperation.Union)
    }
    drawPath(shape, Brush.verticalGradient(listOf(top, low), y * u + 5 * s, y * u + 61 * s))
}
