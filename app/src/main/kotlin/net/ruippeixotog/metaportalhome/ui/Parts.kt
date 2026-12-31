package net.ruippeixotog.metaportalhome.ui

import android.annotation.SuppressLint
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.PointerInputScope
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.isSpecified
import androidx.compose.ui.unit.sp
import androidx.core.graphics.scale
import java.time.ZonedDateTime
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull

val ink
    @Composable get() = LocalPalette.current.ink
val soft
    @Composable get() = LocalPalette.current.soft

/** The time, renewed as each minute begins. */
@Composable
fun rememberNow(): State<ZonedDateTime> =
    produceState(ZonedDateTime.now()) {
        while (true) {
            value = ZonedDateTime.now()
            delay(60_000 - System.currentTimeMillis() % 60_000 + 20)
        }
    }

/** Text that ends in an ellipsis when it is too long, after shrinking to [least] if it is given. */
@SuppressLint("ModifierParameter") // Most callers give a style and a colour, and few a modifier.
@Composable
fun Words(
    text: String,
    style: TextStyle = Type.body,
    color: Color = ink,
    modifier: Modifier = Modifier,
    lines: Int = 1,
    least: TextUnit = TextUnit.Unspecified,
) =
    Text(
        text,
        modifier,
        color,
        if (least.isSpecified) TextAutoSize.StepBased(least, style.fontSize, 0.5.sp) else null,
        style = style,
        maxLines = lines,
        overflow = TextOverflow.Ellipsis,
    )

/** How opaque a control is while it can't be pressed. */
private const val DISABLED = 0.4f

/**
 * A press that answers under the finger by settling back slightly. It fades while not [enabled].
 */
@Composable
fun Modifier.press(enabled: Boolean = true, depth: Float = 0.97f, onClick: () -> Unit): Modifier {
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    val scale by
        animateFloatAsState(if (pressed) depth else 1f, spring(0.6f, 700f), label = "press")
    return graphicsLayer {
            scaleX = scale
            scaleY = scale
            alpha = if (enabled) 1f else DISABLED
        }
        .clickable(source, null, enabled, onClick = onClick)
}

/** A press that shows nothing under the finger. */
@Composable
fun Modifier.quietPress(onClick: () -> Unit = {}): Modifier =
    clickable(remember { MutableInteractionSource() }, null, onClick = onClick)

/** Follows one finger at a time by its horizontal position. [onUp] gets null when it was lost. */
suspend fun PointerInputScope.followFinger(
    onDown: (Float) -> Unit,
    onMove: (Float) -> Unit = onDown,
    onUp: (Float?) -> Unit = {},
) = awaitEachGesture {
    val down = awaitFirstDown().also { it.consume() }
    onDown(down.position.x)
    var last: Float? = null
    while (true) {
        val change = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
        change.consume()
        if (!change.pressed) {
            last = change.position.x
            break
        }
        onMove(change.position.x)
    }
    onUp(last)
}

@Composable
fun Card(
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
    padding: Dp = 20.dp,
    content: @Composable BoxScope.() -> Unit,
) {
    val p = LocalPalette.current
    Box(
        modifier
            .then(
                if (onClick != null) Modifier.press(depth = 0.985f, onClick = onClick)
                else Modifier,
            )
            .clip(Shapes.card)
            .background(p.card.copy(alpha = if (p.dark) 0.84f else 0.82f))
            .edgePadding(padding),
        content = content,
    )
}

/**
 * A round icon that shows whether something is [on], or a dark one with an icon coloured [lit].
 * With [onClick] it also switches it. Other round buttons are an [IconButton].
 */
@Composable
fun Badge(
    icon: ImageVector,
    label: String,
    on: Boolean,
    tint: Color,
    size: Dp = 52.dp,
    lit: Color? = null,
    onClick: (() -> Unit)? = null,
) {
    val p = LocalPalette.current
    val back by
        animateColorAsState(
            if (lit != null) DarkInk else if (on) tint else p.raised,
            label = "badge",
        )
    val front by
        animateColorAsState(
            lit ?: if (on) DarkInk else if (onClick != null) p.ink else p.soft,
            label = "badge icon",
        )
    Box(
        (if (onClick != null) Modifier.press(depth = 0.88f, onClick = onClick) else Modifier)
            .size(size)
            .clip(CircleShape)
            .background(back)
            .semantics { contentDescription = label },
        Alignment.Center,
    ) {
        Icon(icon, null, Modifier.size(size * 0.5f), front)
    }
}

/** A round button with only an icon. */
@Composable
fun IconButton(
    icon: ImageVector,
    label: String,
    modifier: Modifier = Modifier,
    size: Dp = 48.dp,
    look: Look = Look.BARE,
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    val p = LocalPalette.current
    Box(
        modifier
            .press(enabled, 0.88f, onClick)
            .size(size)
            .clip(CircleShape)
            .background(p.back(look))
            .semantics { contentDescription = label },
        Alignment.Center,
    ) {
        Icon(icon, null, Modifier.size(size * 0.5f), p.front(look))
    }
}

/** Where each of [colors] starts and ends when they share a space equally. */
fun shares(colors: List<Long>, alpha: Float = 1f): Array<Pair<Float, Color>> =
    colors
        .flatMapIndexed { i, color ->
            val c = Color(color).copy(alpha = alpha)
            listOf(i / colors.size.toFloat() to c, (i + 1) / colors.size.toFloat() to c)
        }
        .toTypedArray()

/** The colours of one or more calendars, side by side. */
@Composable
fun Dot(colors: List<Long>, size: Dp) =
    Box(
        Modifier.size(size).clip(CircleShape).background(Brush.horizontalGradient(*shares(colors))),
    )

@Composable
fun Toggle(on: Boolean, label: String, onChange: (Boolean) -> Unit) {
    val p = LocalPalette.current
    val at by animateFloatAsState(if (on) 1f else 0f, spring(0.75f, 600f), label = "toggle")
    val back by animateColorAsState(if (on) p.amber else p.track, label = "toggle back")
    Box(
        Modifier.press(depth = 0.94f) { onChange(!on) }
            .semantics { contentDescription = label }
            .padding(vertical = 6.dp)
            .size(68.dp, 40.dp)
            .clip(CircleShape)
            .background(back),
    ) {
        Box(
            Modifier.offset { IntOffset((4.dp + 28.dp * at).roundToPx(), 4.dp.roundToPx()) }
                .size(32.dp)
                .clip(CircleShape)
                .background(if (p.dark && !on) p.soft else Light.card),
        )
    }
}

/** A small button with words, and an [icon] when it has one. The [chosen] one stands out. */
@Composable
fun Pill(
    text: String,
    modifier: Modifier = Modifier,
    chosen: Boolean = false,
    icon: ImageVector? = null,
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    val p = LocalPalette.current
    val look = if (chosen) Look.STRONG else Look.RAISED
    val back by animateColorAsState(p.back(look), label = "pill")
    Row(
        modifier
            .press(enabled, 0.94f, onClick)
            .clip(CircleShape)
            .background(back)
            .heightIn(min = 48.dp)
            .padding(horizontal = 22.dp),
        Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
        Alignment.CenterVertically,
    ) {
        if (icon != null) Icon(icon, null, Modifier.size(20.dp), p.front(look))
        Words(text, Type.label, p.front(look), Modifier.weight(1f, fill = false), least = 13.sp)
    }
}

/** A large button for an action. The [main] one of a group stands out. */
@Composable
fun ActionButton(
    text: String,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    main: Boolean = false,
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    val p = LocalPalette.current
    val look = if (main) Look.MAIN else Look.RAISED
    val front = p.front(look)
    Row(
        modifier
            .press(enabled, 0.94f, onClick)
            .clip(CircleShape)
            .background(p.back(look))
            .heightIn(min = 56.dp)
            .widthIn(min = 120.dp)
            .padding(horizontal = 24.dp),
        Arrangement.spacedBy(10.dp, Alignment.CenterHorizontally),
        Alignment.CenterVertically,
    ) {
        if (icon != null) Icon(icon, null, Modifier.size(26.dp), front)
        Words(text, Type.title, front)
    }
}

/**
 * What a finger has asked for. It is shown until the device reports the same, or for four seconds
 * after the finger lifts.
 */
class Held {
    var value by mutableStateOf<Float?>(null)
    var dragging by mutableStateOf(false)
        private set

    var releases by mutableIntStateOf(0)
        private set

    fun drag(to: Float) {
        value = to
        dragging = true
    }

    fun release() {
        dragging = false
        releases++
    }
}

@Composable
fun rememberHeld(real: Float): Held {
    val held = remember { Held() }
    LaunchedEffect(real, held.dragging, held.releases) {
        if (!held.dragging && held.value?.let { abs(it - real) <= 0.025f } == true)
            held.value = null
    }
    LaunchedEffect(held.dragging, held.releases) {
        if (!held.dragging) {
            delay(4_000)
            held.value = null
        }
    }
    return held
}

/**
 * A value as asked for on screen, and how to ask for another, given the present one. [send] passes
 * it on to the device. It is shown until it becomes the [real] one, or for a few seconds when it
 * never does.
 */
@Composable
fun <T : Any> rememberAsked(
    real: T?,
    send: suspend (T) -> Unit,
): Pair<T?, (change: (T) -> T) -> Unit> {
    val now by rememberUpdatedState(real)
    val pass by rememberUpdatedState(send)
    var asked by remember { mutableStateOf<T?>(null) }
    LaunchedEffect(asked) {
        val value = asked ?: return@LaunchedEffect
        pass(value)
        withTimeoutOrNull(5_000) { snapshotFlow { now }.first { it == value } }
        asked = null
    }
    return (asked ?: real) to { change -> (asked ?: now)?.let { asked = change(it) } }
}

/**
 * A thick horizontal slider. [onDrag] follows the finger and [onDone] gives the final value, both 0
 * to 1. With [steps], it only stops at that many places after 0.
 */
@Composable
fun Slider(
    value: Float,
    label: String,
    brush: Brush,
    modifier: Modifier = Modifier,
    filled: Boolean = true,
    steps: Int? = null,
    onDrag: (Float) -> Unit = {},
    onDone: (Float) -> Unit,
) {
    val p = LocalPalette.current
    val held = rememberHeld(value)
    val shown = held.value ?: value
    val drag by rememberUpdatedState(onDrag)
    val done by rememberUpdatedState(onDone)
    Canvas(
        modifier
            .fillMaxWidth()
            .height(64.dp)
            .clip(Shapes.block)
            .background(p.raised)
            .semantics { contentDescription = label }
            .pointerInput(steps) {
                fun at(x: Float): Float {
                    val share = ((x - 12.dp.toPx()) / (size.width - 24.dp.toPx())).coerceIn(0f, 1f)
                    return if (steps == null) share
                    else (share * steps).roundToInt() / steps.toFloat()
                }
                followFinger(
                    onDown = { held.drag(at(it)) },
                    onMove = {
                        held.drag(at(it))
                        drag(at(it))
                    },
                    onUp = { x ->
                        if (x != null) held.drag(at(x))
                        held.value?.let(done)
                        held.release()
                    },
                )
            },
    ) {
        val x = 12.dp.toPx() + (size.width - 24.dp.toPx()) * shown
        if (filled) drawRect(brush, size = size.copy(width = x + 12.dp.toPx())) else drawRect(brush)
        drawLine(
            if (filled) Color.Black.copy(alpha = 0.6f) else DarkInk,
            Offset(x, size.height * 0.3f),
            Offset(x, size.height * 0.7f),
            5.dp.toPx(),
            StrokeCap.Round,
        )
    }
}

/** A line of text to type, finished with the keyboard's Done. [hint] shows while it is empty. */
@Composable
fun Field(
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

/**
 * A [Field] for what to look for, and a button that does the same as the keyboard's Done. Without
 * anything to [start] from, typing begins at once.
 */
@Composable
fun SearchField(start: String, hint: String, onSearch: (String) -> Unit) {
    val text = rememberTextFieldState(start)
    val focus = remember { FocusRequester() }
    val keyboard = LocalFocusManager.current
    LaunchedEffect(Unit) { if (start.isEmpty()) focus.requestFocus() }
    val search = {
        val typed = text.text.trim().toString()
        if (typed.isNotEmpty()) {
            keyboard.clearFocus()
            onSearch(typed)
        }
    }
    Row(
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Field(text, KeyboardType.Text, Modifier.weight(1f).focusRequester(focus), hint, search)
        IconButton(
            Icons.Rounded.Search,
            "Search",
            size = 56.dp,
            look = Look.STRONG,
            onClick = search,
        )
    }
}

/** A name on the left and what it is on the right. */
@Composable
fun Fact(name: String, value: String) =
    Row(
        Modifier.fillMaxWidth().heightIn(min = 40.dp),
        Arrangement.spacedBy(20.dp),
        Alignment.CenterVertically,
    ) {
        Words(name, Type.body, soft)
        Box(Modifier.weight(1f), Alignment.CenterEnd) { Words(value, Type.body, lines = 3) }
    }

/** A picture that stays smooth when it is drawn much smaller than it is. */
@Composable
fun Picture(
    image: ImageBitmap,
    modifier: Modifier = Modifier,
    scale: ContentScale = ContentScale.Crop,
) =
    Spacer(
        modifier.clipToBounds().drawWithCache {
            val factor =
                scale.computeScaleFactor(Size(image.width.toFloat(), image.height.toFloat()), size)
            val width = (image.width * factor.scaleX).roundToInt().coerceAtLeast(1)
            val height = (image.height * factor.scaleY).roundToInt().coerceAtLeast(1)
            val sized = image.resized(width, height)
            val corner = Offset((size.width - width) / 2, (size.height - height) / 2)
            onDrawBehind { drawImage(sized, corner) }
        },
    )

/** The picture in a new size. Halving it step by step makes every pixel count. */
private fun ImageBitmap.resized(width: Int, height: Int): ImageBitmap {
    var bitmap = asAndroidBitmap()
    while (bitmap.width >= width * 2 && bitmap.height >= height * 2) bitmap =
        bitmap.scale(bitmap.width / 2, bitmap.height / 2)
    return bitmap.scale(width, height).asImageBitmap()
}
