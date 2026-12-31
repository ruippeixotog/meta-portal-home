package net.ruippeixotog.metaportalhome.ui.settings

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material3.Icon
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import net.ruippeixotog.metaportalhome.ui.*

/** How something is set or going, in a few words. [wrong] when it needs attention. */
internal class Summary(val text: String, val wrong: Boolean = false) {
    val color
        @Composable get() = if (wrong) LocalPalette.current.bad else soft
}

/** A setting too large for a row, under its [title]. */
@Composable
internal fun Group(
    title: String,
    note: String? = null,
    noteColor: Color = soft,
    content: @Composable () -> Unit,
) =
    Column(Modifier.fillMaxWidth().padding(bottom = 26.dp)) {
        Words(title, Type.title)
        if (note != null) Words(note, Type.label, noteColor, lines = 2)
        Box(Modifier.padding(top = 10.dp)) { content() }
    }

/**
 * One row of the settings, with its [control] at the end and an optional [mark] at the start. An
 * [info] button after the title unfolds a longer explanation.
 */
@Composable
internal fun Setting(
    title: String,
    note: String,
    noteColor: Color = soft,
    mark: @Composable () -> Unit = {},
    info: String? = null,
    control: @Composable () -> Unit = {},
) {
    var open by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxWidth().padding(bottom = 14.dp)) {
        Row(
            Modifier.fillMaxWidth().heightIn(min = 54.dp),
            Arrangement.spacedBy(16.dp),
            Alignment.CenterVertically,
        ) {
            mark()
            Column(Modifier.weight(1f)) {
                if (info == null) Words(title, Type.title, lines = 2)
                else
                    Row(
                        Modifier.press { open = !open },
                        Arrangement.spacedBy(10.dp),
                        Alignment.CenterVertically,
                    ) {
                        Words(title, Type.title, modifier = Modifier.weight(1f, false), lines = 2)
                        Icon(Icons.Outlined.Info, "More about this", Modifier.size(22.dp), soft)
                    }
                Words(note, Type.label, noteColor, lines = 3)
            }
            control()
        }
        if (info != null)
            AnimatedVisibility(open) {
                Words(
                    info,
                    Type.label,
                    modifier =
                        Modifier.fillMaxWidth()
                            .padding(top = 12.dp)
                            .clip(Shapes.row)
                            .background(LocalPalette.current.raised)
                            .padding(18.dp),
                    lines = 12,
                )
            }
    }
}

/** One choice out of several. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun <T> Choice(
    options: List<Pair<String, T>>,
    chosen: (T) -> Boolean,
    onChoose: (T) -> Unit,
) =
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        options.forEach { (name, value) -> Pill(name, chosen = chosen(value)) { onChoose(value) } }
    }

/** A line of text to type, finished with the keyboard's Done. [hint] shows while it is empty. */
@Composable
internal fun Field(
    text: TextFieldState,
    type: KeyboardType,
    modifier: Modifier = Modifier,
    hint: String = "",
    onDone: () -> Unit,
) {
    val p = LocalPalette.current
    BasicTextField(
        text,
        modifier.fillMaxWidth().clip(Shapes.row).background(p.raised),
        textStyle = Type.body.copy(color = p.ink),
        lineLimits = TextFieldLineLimits.SingleLine,
        cursorBrush = SolidColor(p.amber),
        keyboardOptions =
            KeyboardOptions(
                autoCorrectEnabled = false,
                keyboardType = type,
                imeAction = ImeAction.Done,
            ),
        onKeyboardAction = { onDone() },
        decorator = { inner ->
            // Inside the field, so that a press on the padding also starts typing.
            Box(Modifier.fillMaxWidth().padding(20.dp)) {
                if (text.text.isEmpty()) Words(hint, Type.body, p.soft)
                inner()
            }
        },
    )
}
