package net.ruippeixotog.metaportalhome.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.BoxWithConstraintsScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.SubcomposeLayout
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.constrainHeight
import androidx.compose.ui.unit.constrainWidth
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.offset

/*
 * What widgets use to adapt to the space they have. A larger UI size leaves a widget fewer dp, just
 * as a smaller place on the grid does, so widgets look only at their space and never at the UI size.
 */

/** The share of a card's shorter side that its padding can take. */
private const val EDGE = 0.12f

/** The padding of a card with this much space: [most], or less when the card is small. */
fun edge(width: Dp, height: Dp, most: Dp): Dp = minOf(most, minOf(width, height) * EDGE)

fun BoxWithConstraintsScope.edge(most: Dp): Dp = edge(maxWidth, maxHeight, most)

/** Pads by [edge]. */
fun Modifier.edgePadding(most: Dp) = layout { measurable, constraints ->
    val pad = edge(constraints.maxWidth.toDp(), constraints.maxHeight.toDp(), most).roundToPx()
    val content = measurable.measure(constraints.offset(-2 * pad, -2 * pad))
    layout(
        constraints.constrainWidth(content.width + 2 * pad),
        constraints.constrainHeight(content.height + 2 * pad),
    ) {
        content.place(pad, pad)
    }
}

/** The height of one line in each of [styles], one above the other. */
@Composable
fun linesHeight(vararg styles: TextStyle): Dp =
    with(LocalDensity.current) { styles.map { it.lineHeight.toDp() }.reduce(Dp::plus) }

/** The width of the longest of [texts], on one line each. */
@Composable
fun textWidth(texts: List<String>, style: TextStyle): Dp {
    val measurer = rememberTextMeasurer()
    val density = LocalDensity.current
    return remember(texts, style, density) {
        val widest = texts.maxOfOrNull { measurer.measure(it, style, maxLines = 1).size.width } ?: 0
        // A pixel more, as the width is rounded.
        with(density) { (widest + 1).toDp() }
    }
}

/**
 * Shows the first of [options] whose content fits without being cut short, or the last when none
 * does. The options must support intrinsic measurements, so they cannot hold lazy lists,
 * [BoxWithConstraints] or text that shrinks.
 */
@Composable
fun FirstFit(options: List<@Composable () -> Unit>, modifier: Modifier = Modifier) =
    SubcomposeLayout(modifier) { constraints ->
        for ((i, option) in options.withIndex()) {
            val content =
                subcompose(i) { Box(propagateMinConstraints = true) { option() } }.single()
            val fits =
                content.maxIntrinsicWidth(constraints.maxHeight) <= constraints.maxWidth &&
                    content.minIntrinsicHeight(constraints.maxWidth) <= constraints.maxHeight
            if (fits || i == options.lastIndex) {
                val shown = content.measure(constraints)
                return@SubcomposeLayout layout(shown.width, shown.height) { shown.place(0, 0) }
            }
        }
        layout(constraints.minWidth, constraints.minHeight) {}
    }

/**
 * An icon at the top left, a [control] at the top right and [words] at the bottom, as large as
 * [title] over [detail]. The icon gets smaller to stay clear of the words, and where that is not
 * enough everything goes in one row, without the icon when that is too narrow for the words.
 */
@Composable
fun Tile(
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
