package net.ruippeixotog.metaportalhome.ui.signin

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicSecureTextField
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldDecorator
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.TextObfuscationMode
import androidx.compose.foundation.text.input.clearText
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import net.ruippeixotog.metaportalhome.LoginForm
import net.ruippeixotog.metaportalhome.ui.*

/** Asks for a username and password, then for a two-factor code if the account has one. */
@Composable
internal fun SignInFormDetail(name: String) {
    val engine = LocalEngine.current
    val p = LocalPalette.current
    val live by engine.login.form.collectAsState()
    // Keeps the last form while the sheet fades out.
    var last by remember { mutableStateOf<LoginForm?>(null) }
    LaunchedEffect(live) { if (live != null) last = live }
    val form = live ?: last ?: return
    val fields = form.step.fields
    val texts = remember { mutableMapOf<String, TextFieldState>() }
    fun text(field: String) = texts.getOrPut(field) { TextFieldState() }
    val focus = remember(fields) { fields.map { FocusRequester() } }
    LaunchedEffect(fields, form.step.error) {
        if (form.step.error != null) {
            text("password").clearText()
            text("code").clearText()
        }
        (focus.getOrNull(fields.indexOfFirst { text(it).text.isEmpty() }) ?: focus.first())
            .requestFocus()
    }
    val complete = fields.all { text(it).text.isNotEmpty() }
    val send = {
        if (complete && !form.busy)
            engine.login.answer(
                fields.associateWith {
                    text(it).text.toString().let { v -> if (it == "password") v else v.trim() }
                },
            )
    }

    Column(Modifier.width(520.dp)) {
        Heading(
            "Sign in",
            if ("code" in fields) "Enter the code from your authenticator app" else name,
        )
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            fields.forEachIndexed { i, field ->
                Field(
                    field,
                    text(field),
                    Modifier.focusRequester(focus[i]),
                    i == fields.lastIndex,
                ) {
                    if (i < fields.lastIndex) focus[i + 1].requestFocus() else send()
                }
            }
        }
        Box(Modifier.height(38.dp).padding(start = 4.dp), Alignment.CenterStart) {
            form.step.error?.let { Words(it, Type.label, p.bad) }
        }
        val back by animateColorAsState(if (complete) p.ink else p.raised, label = "button")
        Box(
            Modifier.press(complete && !form.busy) { send() }
                .fillMaxWidth()
                .height(60.dp)
                .clip(CircleShape)
                .background(back),
            Alignment.Center,
        ) {
            Words(
                if (form.busy) "Signing in" else "Sign in",
                type(19.sp, 600),
                if (complete) p.background else p.soft,
            )
        }
    }
}

@Composable
private fun Field(
    name: String,
    text: TextFieldState,
    modifier: Modifier,
    last: Boolean,
    next: () -> Unit,
) {
    val p = LocalPalette.current
    val secret = name == "password"
    var visible by remember { mutableStateOf(false) }
    var focused by remember { mutableStateOf(false) }
    val edge by animateColorAsState(if (focused) p.amber else Color.Transparent, label = "edge")
    val shape = RoundedCornerShape(20.dp)
    Row(
        Modifier.fillMaxWidth()
            .height(64.dp)
            .clip(shape)
            .background(p.raised)
            .border(2.dp, edge, shape)
            .padding(start = 22.dp, end = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val typing =
            modifier
                .weight(1f)
                .onFocusChanged { focused = it.isFocused }
                .semantics { contentDescription = name }
        val style = type(21.sp)
        val keyboard =
            KeyboardOptions(
                autoCorrectEnabled = false,
                imeAction = if (last) ImeAction.Go else ImeAction.Next,
                keyboardType =
                    when (name) {
                        "password" -> KeyboardType.Password
                        "code" -> KeyboardType.Number
                        else -> KeyboardType.Ascii
                    },
            )
        val decorator = TextFieldDecorator { inner ->
            Box(Modifier.fillMaxWidth().height(60.dp), Alignment.CenterStart) {
                if (text.text.isEmpty())
                    Words(name.replaceFirstChar { it.uppercase() }, style, p.soft)
                inner()
            }
        }
        if (secret)
            BasicSecureTextField(
                text,
                typing,
                textStyle = style.copy(color = p.ink),
                cursorBrush = SolidColor(p.amber),
                textObfuscationMode =
                    if (visible) TextObfuscationMode.Visible else TextObfuscationMode.Hidden,
                keyboardOptions = keyboard,
                onKeyboardAction = { next() },
                decorator = decorator,
            )
        else
            BasicTextField(
                text,
                typing,
                textStyle = style.copy(color = p.ink),
                lineLimits = TextFieldLineLimits.SingleLine,
                cursorBrush = SolidColor(p.amber),
                keyboardOptions = keyboard,
                onKeyboardAction = { next() },
                decorator = decorator,
            )
        if (secret)
            IconButton(
                if (visible) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility,
                if (visible) "Hide password" else "Show password",
            ) {
                visible = !visible
            }
    }
}
