package net.ruippeixotog.metaportalhome.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.*
import net.ruippeixotog.metaportalhome.core.Presence
import net.ruippeixotog.metaportalhome.core.sources.Entity
import net.ruippeixotog.metaportalhome.core.sources.Status

private val delays = listOf(1, 5, 10, 30).map { "$it min" to it }

/** The people in the first Home Assistant, or null without one. */
@Composable
private fun people(): Map<String, Entity>? =
    LocalEngine.current.houseSource?.people?.collectAsState()?.value

@Composable
internal fun protectionSummary(): Summary {
    val state by LocalGuard.current.protection.collectAsState()
    val people = people()
    return when {
        !state.on -> Summary("Off")
        people == null -> Summary("Needs Home Assistant", true)
        state.people.isEmpty() -> Summary("Nobody chosen", true)
        state.people.any { Presence.of(people[it]) == Presence.UNKNOWN } ->
            Summary("Can’t locate everybody", true)
        else -> Summary("On")
    }
}

/** While protected mode is on, its settings open with the PIN. */
@Composable
internal fun ProtectionSettings() {
    val guard = LocalGuard.current
    val engine = LocalEngine.current
    val state by guard.protection.collectAsState()
    var allowed by remember { mutableStateOf(!state.on) }
    var choosing by remember { mutableStateOf(false) }
    when {
        !allowed -> PinCheck("It is needed to change protected mode") { allowed = true }
        choosing ->
            NewPin {
                val first = state.pin == null
                guard.setPin(it)
                // The first PIN is asked for by the switch.
                if (first) guard.turn(true)
                choosing = false
            }
        else -> {
            LaunchedEffect(engine) { engine.houseSource?.findPeople() }
            Column {
                Setting(
                    "Lock while everybody is out",
                    "Shows only the clock and the weather until somebody comes home or enters the PIN. The voice assistant stops too",
                ) {
                    Toggle(state.on, "Lock while everybody is out") {
                        if (it && state.pin == null) choosing = true else guard.turn(it)
                    }
                }
                if (state.pin != null)
                    Setting("PIN", "Opens the dashboard and these settings") {
                        Pill("Change PIN") { choosing = true }
                    }
                Group("Lock after", "How long everybody has to be away") {
                    Choice(delays, { it == state.delay }, guard::setDelay)
                }
                Group("People", "Choose everybody who lives here") { People(state.people) }
            }
        }
    }
}

@Composable
private fun People(chosen: Set<String>) {
    val guard = LocalGuard.current
    val p = LocalPalette.current
    val people = people()
    val status = LocalEngine.current.houseSource?.status?.collectAsState()?.value
    val listed = people.orEmpty().keys + chosen
    Column {
        when {
            people == null ->
                Words("This needs a Home Assistant in the layout", Type.body, p.bad, lines = 2)
            status == Status.SIGN_IN ->
                Words("Sign in to Home Assistant under Accounts first", Type.body, p.bad, lines = 2)
            status != Status.ONLINE ->
                Words("Home Assistant can’t be reached right now", Type.body, p.bad, lines = 2)
            listed.isEmpty() ->
                Words(
                    "Home Assistant has no people yet. Add them there under Settings → People",
                    Type.body,
                    soft,
                    lines = 2,
                )
        }
        listed.sorted().forEach { id ->
            val person = people?.get(id)
            val presence = Presence.of(person)
            val lives = id in chosen
            val lost = lives && presence == Presence.UNKNOWN
            Setting(
                person?.name ?: id,
                when {
                    presence == Presence.HOME -> "Home"
                    presence == Presence.AWAY -> "Away"
                    lost -> "Can’t be located, so the dashboard doesn’t lock"
                    else -> "Can’t be located"
                },
                if (lost) p.bad else soft,
            ) {
                Toggle(lives, person?.name ?: id) { guard.include(id, it) }
            }
        }
    }
}

/** Asks for a new PIN twice. */
@Composable
private fun NewPin(onChosen: suspend (String) -> Unit) {
    var first by remember { mutableStateOf<String?>(null) }
    var differed by remember { mutableStateOf(false) }
    val pin = first
    key(pin) {
        if (pin == null)
            PinPad(
                "Choose a PIN",
                if (differed) "The two were different. Choose it again" else "From 4 to 8 digits",
            ) {
                first = it
                null
            }
        else
            PinPad("Enter it again", "To make sure it is the one you meant") {
                if (it == pin) onChosen(it)
                else {
                    differed = true
                    first = null
                }
                null
            }
    }
}
