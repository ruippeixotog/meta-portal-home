@file:OptIn(androidx.compose.ui.text.ExperimentalTextApi::class)

package net.ruippeixotog.metaportalhome.ui

import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.sp
import net.ruippeixotog.metaportalhome.R

data class Palette(
    val dark: Boolean,
    val background: Color,
    val card: Color,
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
        Color(0xFFDCD9D0),
        Color(0xFF1B2022),
        Color(0xFF626B6D),
        Color(0xFFE39A1F),
        Color(0xFF2F73C9),
        Color(0xFF1F8A55),
        Color(0xFFCB4A36),
        Color(0xFF6A45D1),
    )

/** Ink on bright colours, which are alike in both palettes. */
val DarkInk = Color(0xFF15191B)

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
    val title = type(21.sp, 600)
    val body = type(18.sp, 500)
    val label = type(16.sp, 500)
}
