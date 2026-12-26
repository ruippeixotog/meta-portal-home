package net.ruippeixotog.metaportalhome.ui.widgets

import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import net.ruippeixotog.metaportalhome.ui.*

private val DateType = type(26.sp, 500)

@Composable
internal fun ClockWidget(modifier: Modifier) {
    val now by rememberNow()
    BoxWithConstraints(modifier.padding(start = 8.dp), Alignment.CenterStart) {
        val dated = maxHeight > 72.dp
        val room = maxHeight - if (dated) linesHeight(DateType) else 0.dp
        // The digits' line is 1.2 times their size.
        val size =
            minOf(maxWidth.value * 0.31f, maxHeight.value * 0.62f, (room.value - 2) / 1.2f).sp
        Column {
            Words(now.toInstant().clock(), type(size, 500, 1f).copy(letterSpacing = (-3).sp))
            if (dated)
                FirstFit(
                    listOf("EEEE, d MMMM", "EEE, d MMMM", "EEE d MMM", "EEE d").map { format ->
                        {
                            Words(
                                now.toInstant().show(format),
                                DateType,
                                ink.copy(alpha = 0.82f),
                                Modifier.padding(start = 4.dp),
                            )
                        }
                    },
                )
        }
    }
}
