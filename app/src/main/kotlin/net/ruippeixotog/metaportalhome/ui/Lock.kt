package net.ruippeixotog.metaportalhome.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Backspace
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material3.Icon
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import net.ruippeixotog.metaportalhome.Engine
import net.ruippeixotog.metaportalhome.core.Guard

val LocalGuard = staticCompositionLocalOf<Guard> { error("No guard") }

/** Covers the dashboard while it is locked: the clock when [idle], or else a PIN pad. */
@Composable
internal fun LockScreen(engine: Engine, night: Boolean, idle: Boolean, wake: () -> Unit) {
    val guard = LocalGuard.current
    CompositionLocalProvider(LocalPalette provides Dark) {
        if (idle) Idle(engine, night, private = true, wake)
        else
            Box(Modifier.fillMaxSize().background(Color.Black).quietPress(), Alignment.Center) {
                PinCheck(onRight = guard::open)
            }
    }
}

/** Asks for the PIN of protected mode until it is right. */
@Composable
internal fun PinCheck(note: String? = null, onRight: () -> Unit) {
    val guard = LocalGuard.current
    PinPad("Enter the PIN", note, guard::pause) {
        if (guard.check(it)) {
            onRight()
            null
        } else "Wrong PIN"
    }
}

/**
 * Asks for a PIN. [onPin] gives what was wrong with it, or null. The keys rest for as many
 * milliseconds as [pause] says.
 */
@Composable
internal fun PinPad(
    title: String,
    note: String? = null,
    pause: () -> Long = { 0 },
    onPin: suspend (String) -> String?,
) {
    val p = LocalPalette.current
    val scope = rememberCoroutineScope()
    var digits by remember { mutableStateOf("") }
    var problem by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    val left by
        produceState(0L, busy) {
            while (true) {
                value = pause()
                delay(250)
            }
        }
    val ready = !busy && left == 0L
    val complete = ready && digits.length in Guard.PIN_LENGTH
    val type = { digit: Int ->
        problem = null
        if (digits.length < Guard.PIN_LENGTH.last) digits += digit
    }
    val send: () -> Unit = {
        busy = true
        scope.launch {
            problem = onPin(digits)
            digits = ""
            busy = false
        }
    }
    Row(
        horizontalArrangement = Arrangement.spacedBy(44.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.width(300.dp)) {
            Words(title, type(30.sp, 600), lines = 2)
            if (note != null) Words(note, Type.body, soft, Modifier.padding(top = 6.dp), 4)
            Row(
                Modifier.padding(top = 28.dp).height(20.dp).semantics {
                    contentDescription = "${digits.length} digits entered"
                },
                Arrangement.spacedBy(12.dp),
            ) {
                repeat(maxOf(digits.length, Guard.PIN_LENGTH.first)) {
                    val dot = Modifier.size(18.dp).clip(CircleShape)
                    Box(
                        if (it < digits.length) dot.background(p.ink)
                        else dot.border(2.dp, p.soft, CircleShape),
                    )
                }
            }
            Box(Modifier.padding(top = 18.dp).height(52.dp)) {
                val seconds = (left + 999) / 1000
                val message =
                    if (seconds > 0)
                        "Too many wrong PINs. Try again in %d:%02d"
                            .format(seconds / 60, seconds % 60)
                    else problem
                message?.let { Words(it, Type.body, p.bad, lines = 2) }
            }
        }
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            for (row in 0..2) Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                for (digit in row * 3 + 1..row * 3 + 3) DigitKey(digit, ready) { type(digit) }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                PadKey(
                    "Delete",
                    Icons.AutoMirrored.Rounded.Backspace,
                    ready && digits.isNotEmpty(),
                    p.card,
                    p.ink,
                ) {
                    digits = digits.dropLast(1)
                }
                DigitKey(0, ready) { type(0) }
                PadKey("Confirm", Icons.Rounded.Check, complete, p.amber, DarkInk, send)
            }
        }
    }
}

@Composable
private fun DigitKey(digit: Int, enabled: Boolean, onClick: () -> Unit) =
    KeyShape(enabled, LocalPalette.current.raised, Modifier, onClick) {
        Words("$digit", type(30.sp, 600))
    }

@Composable
private fun PadKey(
    label: String,
    icon: ImageVector,
    enabled: Boolean,
    back: Color,
    tint: Color,
    onClick: () -> Unit,
) =
    KeyShape(enabled, back, Modifier.semantics { contentDescription = label }, onClick) {
        Icon(icon, null, Modifier.size(28.dp), tint)
    }

@Composable
private fun KeyShape(
    enabled: Boolean,
    back: Color,
    modifier: Modifier,
    onClick: () -> Unit,
    content: @Composable () -> Unit,
) =
    Box(
        modifier
            .press(enabled, 0.92f, onClick)
            .alpha(if (enabled) 1f else 0.4f)
            .size(92.dp, 76.dp)
            .clip(CircleShape)
            .background(back),
        Alignment.Center,
    ) {
        content()
    }
