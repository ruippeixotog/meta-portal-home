@file:OptIn(androidx.compose.ui.text.ExperimentalTextApi::class)

package net.ruippeixotog.metaportalhome.ui

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import net.ruippeixotog.metaportalhome.R

/**
 * The colours of the app. What each is for is in `docs/design.md`, with the rest of the design.
 *
 * [raised] is a translucent shade, so that it stands out from any surface under it.
 */
data class Palette(
    val dark: Boolean,
    val background: Color,
    val card: Color,
    val panel: Color,
    val raised: Color,
    val track: Color,
    val ink: Color,
    val soft: Color,
    val amber: Color,
    val blue: Color,
    val good: Color,
    val bad: Color,
    val purple: Color,
)

val Dark =
    Palette(
        true,
        Color(0xFF0D1012),
        Color(0xFF181D20),
        Color(0xFF242B2F),
        Color(0x11F2F0EA),
        Color(0xFF313A3F),
        Color(0xFFF2F0EA),
        Color(0xFF9DA7A8),
        Color(0xFFFFC46B),
        Color(0xFF7DB7FF),
        Color(0xFF6FD39A),
        Color(0xFFFF8A78),
        Color(0xFFA78BFF),
    )
val Light =
    Palette(
        false,
        Color(0xFFE6E4DD),
        Color(0xFFFBFAF7),
        Color(0xFFEEECE5),
        Color(0x143A2E14),
        Color(0xFFDCD9D0),
        Color(0xFF1B2022),
        Color(0xFF626B6D),
        Color(0xFFE39A1F),
        Color(0xFF2F73C9),
        Color(0xFF1F8A55),
        Color(0xFFCB4A36),
        Color(0xFF6A45D1),
    )

/** The idle clock at night, which is dim and has no blue in it. */
val Night = Dark.copy(ink = Color(0xFF8C6A45), soft = Color(0xFF5F4A33))

/** Ink on bright colours, which are alike in both palettes. */
val DarkInk = Color(0xFF15191B)

/** How a control stands out. */
enum class Look {
    /** Only its icon, for what is seldom needed. */
    BARE,
    RAISED,
    /** The chosen one of several, or the step to take next. */
    STRONG,
    /** The main action of a view. */
    MAIN,
}

fun Palette.back(look: Look) =
    when (look) {
        Look.BARE -> Color.Transparent
        Look.RAISED -> raised
        Look.STRONG -> ink
        Look.MAIN -> amber
    }

fun Palette.front(look: Look) =
    when (look) {
        Look.BARE -> soft
        Look.RAISED -> ink
        Look.STRONG -> background
        Look.MAIN -> DarkInk
    }

val LocalPalette = staticCompositionLocalOf { Dark }

val Figtree =
    FontFamily(
        listOf(300, 400, 500, 600, 700).map {
            Font(
                R.font.figtree,
                FontWeight(it),
                variationSettings = FontVariation.Settings(FontVariation.weight(it)),
            )
        },
    )

fun type(size: TextUnit, weight: Int = 500, line: Float = 1.2f) =
    TextStyle(
        fontFamily = Figtree,
        fontSize = size,
        fontWeight = FontWeight(weight),
        lineHeight = size * line,
        lineHeightStyle =
            LineHeightStyle(LineHeightStyle.Alignment.Center, LineHeightStyle.Trim.None),
    )

object Type {
    val huge = type(124.sp, 400, 1f)
    val display = type(64.sp, 400, 1f)
    val number = type(38.sp, 500, 1.05f)
    val heading = type(30.sp, 600)
    val subheading = type(26.sp, 600)
    val title = type(21.sp, 600)
    val body = type(18.sp, 500)
    val label = type(16.sp, 500)
    val small = type(14.sp, 500)
}

/** Rounded corners, from the largest surface to the smallest. Buttons are fully round. */
object Shapes {
    val sheet = RoundedCornerShape(36.dp)
    val card = RoundedCornerShape(28.dp)
    val block = RoundedCornerShape(22.dp)
    val row = RoundedCornerShape(18.dp)
    val small = RoundedCornerShape(14.dp)
    val tag = RoundedCornerShape(8.dp)

    fun picture(size: Dp) = RoundedCornerShape(size * 0.14f)
}
