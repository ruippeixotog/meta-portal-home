package net.ruippeixotog.metaportalhome.ui.widgets

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.ClipOp
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.pointer.PointerInputChange
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt
import net.ruippeixotog.metaportalhome.core.*
import net.ruippeixotog.metaportalhome.core.sources.Entity
import net.ruippeixotog.metaportalhome.ui.*

@Composable
internal fun LightWidget(w: WidgetConfig.Light, modifier: Modifier) {
    val engine = LocalEngine.current
    val open = LocalOpen.current
    val p = LocalPalette.current
    val e = entity(w.source, w.entity)
    val name = w.name ?: e?.name ?: ""
    val held = rememberHeld(e?.brightness ?: 0f)
    val level = held.value ?: e?.brightness ?: 0f
    val shown by animateFloatAsState(level, label = "light")
    val on = level > 0f
    val glow by animateColorAsState(e?.glow(p.amber) ?: p.amber, label = "glow")
    val dimmable = e?.dimmable == true
    val current by rememberUpdatedState(e)
    val drag =
        if (!dimmable) Modifier
        else
            Modifier.pointerInput(engine, w.source, w.entity) {
                val start = { _: Offset ->
                    held.drag(held.value ?: current?.brightness ?: 0f)
                }
                val slide = { change: PointerInputChange, share: Float ->
                    change.consume()
                    val before = held.value ?: 0f
                    val after = (before + share).coerceIn(0f, 1f)
                    held.drag(after)
                    if ((after * 100).roundToInt() != (before * 100).roundToInt())
                        engine.dim(w.source, w.entity, after)
                }
                if (size.width > size.height)
                    detectHorizontalDragGestures(start, held::release, held::release) { change, dx
                        ->
                        slide(change, dx / size.width)
                    }
                else
                    detectVerticalDragGestures(start, held::release, held::release) { change, dy ->
                        slide(change, -dy / size.height)
                    }
            }
    val strong = if (p.dark) lerp(glow, p.amber, 0.25f) else lerp(glow, p.amber, 0.45f)
    val words: @Composable (Color, Color, Modifier) -> Unit = { title, detail, place ->
        Tile(place.edgePadding(20.dp), 56.dp, badge = { Spacer(Modifier.size(it)) }) {
            TileWords(
                name,
                e.lit(level),
                title,
                detail,
            )
        }
    }
    Card(modifier.then(drag), { open(Detail.Light(w.source, w.entity, name)) }, 0.dp) {
        Box(
            Modifier.fillMaxSize().drawBehind {
                val part = litPart(size, shown)
                if (part.isEmpty) return@drawBehind
                val colors = listOf(strong, lerp(strong, p.amber, 0.35f))
                val wide = size.width > size.height
                drawRect(
                    if (wide) Brush.horizontalGradient(colors.reversed(), 0f, part.right)
                    else Brush.verticalGradient(colors, part.top, size.height),
                    part.topLeft,
                    part.size,
                )
                val inset = 11.dp.toPx()
                val half = 20.dp.toPx()
                if (dimmable && (if (wide) part.width else part.height) > inset * 2) {
                    val at =
                        if (wide) Offset(part.right - inset, size.height / 2)
                        else Offset(size.width / 2, part.top + inset)
                    val along = if (wide) Offset(0f, half) else Offset(half, 0f)
                    drawLine(
                        LitInk.copy(alpha = 0.33f),
                        at - along,
                        at + along,
                        5.dp.toPx(),
                        StrokeCap.Round,
                    )
                }
            },
        ) {
            // Drawn twice, so that each side of the lit part's edge has an ink that reads on it.
            words(p.ink, soft, Modifier.clip({ litPart(it, shown) }, ClipOp.Difference))
            words(
                LitInk,
                LitInk.copy(alpha = 0.75f),
                Modifier.clearAndSetSemantics {}.clip({ litPart(it, shown) }, ClipOp.Intersect),
            )
            Tile(
                Modifier.edgePadding(20.dp),
                56.dp,
                badge = {
                    Badge(
                        Icons.Rounded.Lightbulb,
                        "Switch $name",
                        false,
                        p.amber,
                        it,
                        if (on) strong else null,
                        { engine.power(w.source, w.entity, !on) }.takeIf { e?.reachable == true },
                    )
                },
            )
        }
    }
}

/** How a light is, with [level] in place of its own brightness. */
private fun Entity?.lit(level: Float) = status {
    if (level == 0f) "Off" else if (it.dimmable) "${(level * 100).roundToInt()}%" else "On"
}

private val LitInk = Color(0xFF2A1F0E)

private fun Modifier.clip(part: (Size) -> Rect, op: ClipOp) = drawWithContent {
    val (left, top, right, bottom) = part(size)
    clipRect(left, top, right, bottom, op) { this@drawWithContent.drawContent() }
}

/**
 * The part of a light's tile that shows its [level], along the longest side. Some lights stop just
 * short of full, at 254 of 255, so whatever rounds to 100% fills the tile.
 */
private fun litPart(size: Size, level: Float): Rect {
    val share = if (level >= 0.995f) 1f else level
    return if (size.width > size.height) Rect(0f, 0f, size.width * share, size.height)
    else Rect(0f, size.height * (1 - share), size.width, size.height)
}

@Composable
internal fun LightDetail(d: Detail.Light) {
    val engine = LocalEngine.current
    val p = LocalPalette.current
    val e = entity(d.source, d.entity) ?: return
    val held = rememberHeld(e.brightness)
    val level = held.value ?: e.brightness
    fun set(vararg data: Pair<String, Any>) = engine.call(d.source, d.entity, "turn_on", *data)
    Column(Modifier.width(600.dp)) {
        Heading(d.name, e.lit(level)) { PowerToggle(d.source, e, d.name) }
        if (e.dimmable) {
            val glow = e.glow(p.amber)
            Words("Brightness", Type.label, soft, Modifier.padding(bottom = 8.dp))
            Slider(
                e.brightness,
                "Brightness",
                Brush.horizontalGradient(listOf(glow.copy(alpha = 0.55f), glow)),
                onDrag = {
                    held.drag(it)
                    engine.dim(d.source, d.entity, it)
                },
            ) {
                held.drag(it)
                held.release()
                engine.dim(d.source, d.entity, it)
            }
        }
        if (e.warmth) {
            val low = e.attributes.num("min_color_temp_kelvin") ?: 2000.0
            val high = e.attributes.num("max_color_temp_kelvin") ?: 6500.0
            val now = e.attributes.num("color_temp_kelvin") ?: ((low + high) / 2)
            Words("Warmth", Type.label, soft, Modifier.padding(top = 22.dp, bottom = 8.dp))
            Slider(
                ((high - now) / (high - low)).toFloat().coerceIn(0f, 1f),
                "Warmth",
                Brush.horizontalGradient(
                    listOf(kelvin(high), kelvin((low + high) / 2), kelvin(low)),
                ),
                filled = false,
            ) {
                set("color_temp_kelvin" to (high - it * (high - low)).roundToInt())
            }
        }
        if (e.colourful) {
            Words("Colour", Type.label, soft, Modifier.padding(top = 22.dp, bottom = 10.dp))
            Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) {
                for (hue in listOf(0, 24, 45, 100, 165, 205, 235, 275, 320)) Box(
                    Modifier.press(depth = 0.88f) { set("hs_color" to listOf(hue, 85)) }
                        .size(54.dp)
                        .clip(CircleShape)
                        .background(Color.hsv(hue.toFloat(), 0.7f, 0.98f)),
                )
            }
        }
    }
}
