package net.ruippeixotog.metaportalhome.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.DirectionsWalk
import androidx.compose.material.icons.rounded.DirectionsBus
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import net.ruippeixotog.metaportalhome.core.sources.Leg
import net.ruippeixotog.metaportalhome.core.sources.Transport

private val tubeRed = Color(0xFFDC241F)
private val barBlue = Color(0xFF0019A8)

/** The colours of Transport for London's lines, by their IDs. */
private val lines =
    mapOf(
        "bakerloo" to Color(0xFFB26300),
        "central" to tubeRed,
        "circle" to Color(0xFFFFC80A),
        "district" to Color(0xFF007D32),
        "hammersmith-city" to Color(0xFFF589A6),
        "jubilee" to Color(0xFF838D93),
        "metropolitan" to Color(0xFF9B0058),
        "northern" to Color(0xFF000000),
        "piccadilly" to barBlue,
        "victoria" to Color(0xFF039BE5),
        "waterloo-city" to Color(0xFF76D0BD),
        "liberty" to Color(0xFF5D6061),
        "lioness" to Color(0xFFFAA61A),
        "mildmay" to Color(0xFF0077AD),
        "suffragette" to Color(0xFF5BB972),
        "weaver" to Color(0xFF823A62),
        "windrush" to Color(0xFFED1B00),
    )

/** The colour of each network, which its roundel has. */
private val Transport.color: Color
    get() =
        when (this) {
            Transport.WALK -> Color.Transparent
            Transport.TUBE,
            Transport.BUS,
            Transport.TRAIN -> tubeRed
            Transport.OVERGROUND -> Color(0xFFFA7B05)
            Transport.ELIZABETH -> Color(0xFF60399E)
            Transport.DLR -> Color(0xFF00AFAD)
            Transport.TRAM -> Color(0xFF5FB526)
            Transport.BOAT -> Color(0xFF039BE5)
            Transport.CABLE_CAR -> Color(0xFF734FA0)
        }

/** The colour of a leg's line. Trains share one, as each company has its own. */
val Leg.color: Color
    get() =
        if (transport == Transport.TRAIN) Color(0xFF1D2B57) else lines[line?.id] ?: transport.color

/**
 * Fills with a line's colour. The edge has it too, around the white behind a symbol, but is light
 * where a dark one would be lost on a dark card.
 */
@Composable
fun Modifier.lineColor(color: Color, shape: Shape): Modifier =
    clip(shape)
        .background(color)
        .border(
            1.dp,
            if (LocalPalette.current.dark && color.luminance() < 0.05f)
                Color.White.copy(alpha = 0.4f)
            else color,
            shape,
        )

val BADGE_HEIGHT = 30.dp

/**
 * The line of a leg: the symbol of its network, then its name in its colour. Without its name, the
 * symbol has the line's colour. A bus always has its number, and a walk is only an icon.
 */
@Composable
fun LineBadge(leg: Leg, named: Boolean = true) {
    val line = leg.line
    if (line == null) {
        Icon(
            Icons.AutoMirrored.Rounded.DirectionsWalk,
            "Walk",
            Modifier.size(BADGE_HEIGHT * 0.8f),
            LocalPalette.current.soft,
        )
        return
    }
    val bus = leg.transport == Transport.BUS
    val front = if (leg.color.luminance() > 0.35f) DarkInk else Color.White
    Row(
        Modifier.height(BADGE_HEIGHT).lineColor(leg.color, Shapes.tag).semantics {
            contentDescription = line.name
        },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (bus)
            Icon(
                Icons.Rounded.DirectionsBus,
                null,
                Modifier.padding(start = 6.dp).size(BADGE_HEIGHT * 0.65f),
                front,
            )
        else
            Box(
                Modifier.fillMaxHeight().background(Color.White).padding(horizontal = 4.dp),
                Alignment.Center,
            ) {
                NetworkArt(leg, if (named) leg.transport.color else leg.color, BADGE_HEIGHT * 0.8f)
            }
        if (bus || named)
            Words(
                line.name,
                type(16.sp, 700),
                front,
                Modifier.padding(start = if (bus) 4.dp else 8.dp, end = 9.dp),
            )
    }
}

/** The roundel of a network, or the double arrow of the railways. */
@Composable
private fun NetworkArt(leg: Leg, color: Color, size: Dp) =
    Canvas(Modifier.size(size)) {
        if (leg.transport == Transport.TRAIN) doubleArrow(color) else roundel(color)
    }

private fun DrawScope.roundel(color: Color) {
    val ring = size.width * 0.15f
    drawCircle(color, size.width * 0.4f - ring / 2, style = Stroke(ring))
    val bar = size.height * 0.19f
    drawRect(barBlue, Offset(0f, (size.height - bar) / 2), Size(size.width, bar))
}

/** Drawn on a field of 62 by 39. */
private fun DrawScope.doubleArrow(color: Color) {
    val u = size.width / 62
    val top = (size.height - 39 * u) / 2
    fun y(at: Float) = top + at * u
    clipRect(0f, y(0f), size.width, y(39f)) {
        for (at in listOf(12.4f, 26.6f)) drawLine(
            color,
            Offset(0f, y(at)),
            Offset(size.width, y(at)),
            6.4f * u,
        )
        val zigzag =
            Path().apply {
                moveTo(u, y(-8.9f))
                lineTo(46 * u, y(12.4f))
                lineTo(16 * u, y(26.6f))
                lineTo(61 * u, y(47.9f))
            }
        drawPath(zigzag, color, style = Stroke(6 * u))
    }
}
