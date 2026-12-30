package net.ruippeixotog.metaportalhome.ui.settings

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import net.ruippeixotog.metaportalhome.Ears
import net.ruippeixotog.metaportalhome.Settings
import net.ruippeixotog.metaportalhome.ui.*

private fun either(words: List<String>) = words.joinToString(" or ") { "“$it”" }

/** Why the wake phrase isn't being heard although it is on, or null. */
@Composable
private fun wakeProblem(): String? {
    val hearing = LocalAssistant.current.hearing
    val allowed by hearing.allowed.collectAsState()
    val ears by hearing.ears.collectAsState()
    val unknown by hearing.unknown.collectAsState()
    return when {
        !allowed -> "The microphone isn’t allowed. Turn this off and on to ask again"
        ears == Ears.PREPARING -> null
        unknown.isNotEmpty() ->
            "The speech model doesn’t know ${either(unknown)}. Change the phrase in the layout"
        ears == Ears.FAILED -> "The microphone can’t be used right now"
        else -> null
    }
}

@Composable
internal fun assistantSummary(settings: Settings): Summary {
    val assistant = LocalAssistant.current
    val entered by assistant.key.value.collectAsState()
    val wake by settings.wake.collectAsState()
    val ears by assistant.hearing.ears.collectAsState()
    val problem = wakeProblem()
    return when {
        entered == null && LocalEngine.current.config.assistant.geminiKey.isEmpty() ->
            Summary("Not set up")
        !wake -> Summary("Microphone button")
        problem != null -> Summary("Can’t listen", true)
        ears == Ears.PREPARING -> Summary("Getting ready")
        else -> Summary("Wake phrase on")
    }
}

@Composable
internal fun AssistantSettings(settings: Settings) {
    val p = LocalPalette.current
    val assistant = LocalAssistant.current
    val engine = LocalEngine.current
    val open = LocalOpen.current
    val entered by assistant.key.value.collectAsState()
    val wake by settings.wake.collectAsState()
    val followUps by settings.followUps.collectAsState()
    val allowed by assistant.hearing.allowed.collectAsState()
    val ears by assistant.hearing.ears.collectAsState()
    val houseFull by engine.assistantTools.houseFull.collectAsState()
    val phrases = engine.config.assistant.wakePhrases
    val fromLayout = engine.config.assistant.geminiKey.isNotEmpty()
    val ready = entered != null || fromLayout
    if (ready) {
        val problem = wakeProblem().takeIf { wake }
        Setting(
            either(phrases),
            when {
                problem != null -> problem
                wake && ears == Ears.PREPARING -> "Getting ready"
                else ->
                    "Say ${if (phrases.size > 1) "one" else "it"} to start talking, whenever the dashboard is showing. The microphone next to the gear always works"
            },
            if (problem != null) p.bad else soft,
        ) {
            Toggle(wake, "Listen for the wake phrase") {
                settings.setWake(it)
                if (it && !allowed) assistant.askPermission()
            }
        }
        Setting(
            "Keep listening after an answer",
            if (followUps) "Ask something else within a few seconds, without starting again"
            else
                "${if (wake) "Say ${either(phrases)}" else "Press the microphone"} each time. It still listens when it asks you something",
        ) {
            Toggle(followUps, "Keep listening after an answer", settings::setFollowUps)
        }
        houseFull?.let {
            Setting(
                "Devices it can control",
                if (it) "Those exposed to it in Home Assistant"
                else "Only the ones on this dashboard. See the guide to add more",
            )
        }
    }
    Setting(
        "Gemini key",
        when {
            entered != null -> "Saved on this device"
            fromLayout -> "Set in the layout file"
            else -> "Needed to talk to the assistant. You can create one for free"
        },
    ) {
        Pill(
            when {
                entered != null -> "Remove key"
                fromLayout -> "Use another key"
                else -> "Enter key"
            },
            chosen = !ready,
        ) {
            if (entered == null) open(Detail.GeminiKey) else assistant.key.set("")
        }
    }
}

@Composable
internal fun GeminiKeyDetail() {
    val assistant = LocalAssistant.current
    val open = LocalOpen.current
    val text = rememberTextFieldState()
    Column(Modifier.width(720.dp)) {
        Heading(
            "Set up the voice assistant",
            "On your phone or computer, create a free key at aistudio.google.com/apikey, then type it here",
        )
        Field(text, KeyboardType.Password) {
            if (text.text.isNotBlank()) {
                assistant.key.set(text.text.toString())
                open(Detail.Settings(SettingsSection.ASSISTANT))
            }
        }
        Words(
            "Once you start talking to it, your voice and what it looks up go to Google. Nothing is sent before that",
            Type.label,
            soft,
            Modifier.padding(top = 14.dp),
            2,
        )
    }
}
