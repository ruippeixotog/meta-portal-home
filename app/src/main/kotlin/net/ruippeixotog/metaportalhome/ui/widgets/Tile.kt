package net.ruippeixotog.metaportalhome.ui.widgets

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.runtime.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import net.ruippeixotog.metaportalhome.ui.*

/**
 * An icon at the top left, a [control] at the top right and [words] at the bottom, as large as
 * [title] over [detail]. The icon gets smaller to stay clear of the words, and where that is not
 * enough everything goes in one row, without the icon when that is too narrow for the words.
 */
@Composable
internal fun Tile(
    modifier: Modifier = Modifier,
    icon: Dp = 52.dp,
    title: TextStyle = Type.title,
    detail: TextStyle = Type.body,
    badge: @Composable (Dp) -> Unit = {},
    control: (@Composable (Dp) -> Unit)? = null,
    words: @Composable () -> Unit = {},
) =
    BoxWithConstraints(modifier.fillMaxSize()) {
        val above = maxHeight - linesHeight(title, detail) - 6.dp
        if (above >= 36.dp) {
            val size = minOf(icon, above, maxWidth * 0.4f)
            Row(
                Modifier.fillMaxWidth().height(size),
                Arrangement.SpaceBetween,
                Alignment.CenterVertically,
            ) {
                badge(size)
                if (control != null)
                    Box(Modifier.wrapContentHeight(unbounded = true)) { control(size) }
            }
            Box(Modifier.align(Alignment.BottomStart)) { words() }
        } else {
            val size = minOf(icon, maxHeight)
            val wide = maxWidth >= 200.dp
            Row(
                Modifier.fillMaxSize(),
                Arrangement.spacedBy(12.dp),
                Alignment.CenterVertically,
            ) {
                if (control == null || wide) badge(size)
                Box(Modifier.weight(1f)) { words() }
                if (control != null)
                    Box(Modifier.wrapContentHeight(unbounded = true)) { control(size) }
            }
        }
    }

/** The name of a tile, and how it is under that. */
@Composable
internal fun TileWords(
    name: String,
    detail: String? = null,
    ink: Color = LocalPalette.current.ink,
    soft: Color = LocalPalette.current.soft,
) = Column {
    Words(name, Type.title, ink, least = 14.sp)
    if (detail != null) Words(detail, Type.body, soft, least = 14.sp)
}
