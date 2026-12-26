package net.ruippeixotog.metaportalhome.ui.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import net.ruippeixotog.metaportalhome.core.sources.Status
import net.ruippeixotog.metaportalhome.ui.*

/** A source with a sign-in. */
private class Linked(val key: String, val title: String, val status: Status)

@Composable
private fun linked(): List<Linked> {
    val engine = LocalEngine.current
    return engine.config.sources.mapNotNull { (key, source) ->
        engine.sources[key]?.status?.let { Linked(key, source.title, it.collectAsState().value) }
    }
}

@Composable
internal fun accountsSummary(): Summary {
    val all = linked()
    fun count(status: Status) = all.count { it.status == status }
    return when {
        all.isEmpty() -> Summary("None in the layout")
        LocalEngine.current.config.demo -> Summary("Sample data")
        count(Status.SIGN_IN) > 0 -> Summary("${count(Status.SIGN_IN)} not signed in", true)
        count(Status.OFFLINE) > 0 -> Summary("${count(Status.OFFLINE)} can’t be reached", true)
        count(Status.CONNECTING) > 0 -> Summary("Connecting")
        else -> Summary("Connected")
    }
}

@Composable
internal fun AccountSettings() {
    val engine = LocalEngine.current
    val signIn = LocalSignIn.current
    val p = LocalPalette.current
    val error by engine.login.error.collectAsState()
    val all = linked()
    if (all.isEmpty()) Words("Nothing in the layout needs a sign-in", Type.body, soft, lines = 2)
    all.forEach { source ->
        val failure = error?.takeIf { it.first == source.key }?.second
        val signedOut = source.status == Status.SIGN_IN
        val (note, colour) =
            when {
                engine.config.demo -> "Sample data" to p.track
                failure != null -> failure to p.bad
                else ->
                    when (source.status) {
                        Status.ONLINE -> "Connected" to p.good
                        Status.CONNECTING -> "Connecting" to p.amber
                        Status.OFFLINE -> "Can’t be reached, trying again" to p.bad
                        Status.SIGN_IN -> "Not signed in" to p.bad
                    }
            }
        Setting(
            source.title,
            note,
            if (colour == p.bad) p.bad else soft,
            mark = { Box(Modifier.size(12.dp).clip(CircleShape).background(colour)) },
        ) {
            if (!engine.config.demo)
                Pill(if (signedOut) "Sign in" else "Sign out", chosen = signedOut) {
                    if (signedOut) signIn(source.key) else engine.login.signOut(source.key)
                }
        }
    }
}
