package net.ruippeixotog.metaportalhome.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.Icon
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
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import net.ruippeixotog.metaportalhome.LoginForm

/** Asks for a username and password, then for a two-factor code if the account has one. */
@Composable
internal fun SignInFormDetail(name: String) {
    val engine = LocalEngine.current
    val p = LocalPalette.current
    val live by engine.loginForm.collectAsState()
    // Keeps the last form while the sheet fades out.
    var last by remember { mutableStateOf<LoginForm?>(null) }
    LaunchedEffect(live) { if (live != null) last = live }
    val form = live ?: last ?: return
    val fields = form.step.fields
    val values = remember { mutableStateMapOf<String, String>() }
    val focus = remember(fields) { fields.map { FocusRequester() } }
    LaunchedEffect(fields, form.step.error) {
        if (form.step.error != null) {
            values.remove("password")
            values.remove("code")
        }
        (focus.getOrNull(fields.indexOfFirst { values[it].isNullOrEmpty() }) ?: focus.first())
            .requestFocus()
    }
    val complete = fields.all { !values[it].isNullOrEmpty() }
    val send = {
        if (complete && !form.busy)
            engine.answer(
                fields.associateWith {
                    values[it]!!.let { v -> if (it == "password") v else v.trim() }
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
                    values[field].orEmpty(),
                    Modifier.focusRequester(focus[i]),
                    i == fields.lastIndex,
                    { values[field] = it },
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
    value: String,
    modifier: Modifier,
    last: Boolean,
    change: (String) -> Unit,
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
        BasicTextField(
            value,
            change,
            modifier
                .weight(1f)
                .onFocusChanged { focused = it.isFocused }
                .semantics { contentDescription = name },
            textStyle = type(21.sp).copy(color = p.ink),
            singleLine = true,
            cursorBrush = SolidColor(p.amber),
            visualTransformation =
                if (secret && !visible) PasswordVisualTransformation()
                else VisualTransformation.None,
            keyboardOptions =
                KeyboardOptions(
                    autoCorrectEnabled = false,
                    imeAction = if (last) ImeAction.Go else ImeAction.Next,
                    keyboardType =
                        when (name) {
                            "password" -> KeyboardType.Password
                            "code" -> KeyboardType.Number
                            else -> KeyboardType.Ascii
                        },
                ),
            keyboardActions = KeyboardActions(onNext = { next() }, onGo = { next() }),
        ) { inner ->
            Box(Modifier.fillMaxWidth().height(60.dp), Alignment.CenterStart) {
                if (value.isEmpty())
                    Words(name.replaceFirstChar { it.uppercase() }, type(21.sp), p.soft)
                inner()
            }
        }
        if (secret)
            Box(
                Modifier.press(depth = 0.88f) { visible = !visible }
                    .size(48.dp)
                    .semantics {
                        contentDescription = if (visible) "Hide password" else "Show password"
                    },
                Alignment.Center,
            ) {
                Icon(
                    if (visible) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility,
                    null,
                    Modifier.size(24.dp),
                    p.soft,
                )
            }
    }
}
