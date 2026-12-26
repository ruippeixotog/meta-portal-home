package net.ruippeixotog.metaportalhome.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.time.Instant
import kotlin.math.abs
import net.ruippeixotog.metaportalhome.Ears
import net.ruippeixotog.metaportalhome.Layout
import net.ruippeixotog.metaportalhome.Settings
import net.ruippeixotog.metaportalhome.core.Background
import net.ruippeixotog.metaportalhome.core.Sun
import net.ruippeixotog.metaportalhome.core.sources.Status
import net.ruippeixotog.metaportalhome.ui.backgrounds.scene

private val sizes = listOf("Small" to 0.9f, "Standard" to 1f, "Large" to 1.12f, "Larger" to 1.25f)

/** The choices for the time of day. Null follows the sun. */
private val daylight =
    listOf(
        "Auto" to null,
        "Sunrise" to Sun(1.0, true),
        "Day" to Sun(40.0, false),
        "Golden" to Sun(5.0, false),
        "Sunset" to Sun(1.0, false),
        "Dusk" to Sun(-4.0, false),
        "Night" to Sun(-30.0, false),
    )

/** What is set in a section, in a few words. [wrong] when it needs attention. */
internal class Summary(val text: String, val wrong: Boolean = false)

/**
 * The sections on the left, each with its [Summary], and the chosen one on the right. The size is
 * the same for every section, and shrinks to fit when everything is enlarged.
 */
@Composable
internal fun SettingsDetail(
    first: SettingsSection,
    settings: Settings,
    layout: Layout,
    background: Background,
    sun: Sun,
) {
    var section by remember { mutableStateOf(first) }
    Row(Modifier.width(960.dp).height(520.dp), Arrangement.spacedBy(36.dp)) {
        Column(Modifier.width(256.dp).verticalScroll(rememberScrollState())) {
            Words(
                "Settings",
                type(30.sp, 600),
                modifier = Modifier.padding(start = 16.dp, bottom = 22.dp),
            )
            SettingsSection.entries.forEach {
                val summary =
                    when (it) {
                        SettingsSection.APPEARANCE -> appearanceSummary(settings, background)
                        SettingsSection.ACCOUNTS -> accountsSummary()
                        SettingsSection.ASSISTANT -> assistantSummary(settings)
                        SettingsSection.PROTECTION -> protectionSummary()
                        SettingsSection.DASHBOARD -> dashboardSummary(layout)
                    }
                SectionTab(it, summary, it == section) { section = it }
            }
        }
        Column(Modifier.weight(1f)) {
            Heading(section.title)
            key(section) {
                Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
                    when (section) {
                        SettingsSection.APPEARANCE -> AppearanceSettings(settings, background, sun)
                        SettingsSection.ACCOUNTS -> AccountSettings()
                        SettingsSection.ASSISTANT -> AssistantSettings(settings)
                        SettingsSection.PROTECTION -> ProtectionSettings()
                        SettingsSection.DASHBOARD -> DashboardSettings(settings, layout)
                    }
                }
            }
        }
    }
}

@Composable
private fun SectionTab(
    section: SettingsSection,
    summary: Summary,
    chosen: Boolean,
    onClick: () -> Unit,
) {
    val p = LocalPalette.current
    val back by animateColorAsState(if (chosen) p.raised else p.card, label = "section")
    Row(
        Modifier.fillMaxWidth()
            .semantics {
                role = Role.Tab
                selected = chosen
            }
            .press(onClick = onClick)
            .clip(RoundedCornerShape(22.dp))
            .background(back)
            .heightIn(min = 76.dp)
            .padding(horizontal = 16.dp),
        Arrangement.spacedBy(14.dp),
        Alignment.CenterVertically,
    ) {
        Icon(section.icon, null, Modifier.size(26.dp), if (chosen) p.ink else p.soft)
        Column {
            Words(section.title, Type.title)
            Words(summary.text, Type.label, if (summary.wrong) p.bad else p.soft)
        }
    }
}

/** A setting too large for a row, under its [title]. */
@Composable
internal fun Group(title: String, note: String? = null, content: @Composable () -> Unit) =
    Column(Modifier.fillMaxWidth().padding(bottom = 26.dp)) {
        Words(title, Type.title)
        if (note != null) Words(note, Type.label, soft, lines = 2)
        Box(Modifier.padding(top = 10.dp)) { content() }
    }

/** One row of the settings, with its [control] at the end and an optional [mark] at the start. */
@Composable
internal fun Setting(
    title: String,
    note: String,
    noteColor: Color = soft,
    mark: @Composable () -> Unit = {},
    control: @Composable () -> Unit = {},
) =
    Row(
        Modifier.fillMaxWidth().heightIn(min = 68.dp).padding(bottom = 14.dp),
        Arrangement.spacedBy(16.dp),
        Alignment.CenterVertically,
    ) {
        mark()
        Column(Modifier.weight(1f)) {
            Words(title, Type.title, lines = 2)
            Words(note, Type.label, noteColor, lines = 3)
        }
        control()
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
        options.forEach { (name, value) -> Pill(name, chosen(value)) { onChoose(value) } }
    }

@Composable
private fun appearanceSummary(settings: Settings, background: Background): Summary {
    val fixedSun by settings.fixedSun.collectAsState()
    val time = daylight.find { it.second == fixedSun }?.first
    return Summary(listOfNotNull(background.scene.name, time).joinToString(", "))
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AppearanceSettings(settings: Settings, background: Background, sun: Sun) {
    val scale by settings.scale.collectAsState()
    val fixedSun by settings.fixedSun.collectAsState()
    Group("Background") {
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Background.entries.forEach { view ->
                Preview(view, sun, view == background) { settings.setBackground(view) }
            }
        }
    }
    val place = LocalPlace.current
    val auto =
        remember(place) {
            val at = place?.let { p ->
                listOf(true, false).map { Sun.next(it, Instant.now(), p)?.clock() }
            }
            if (at == null || null in at) "Auto is light from 08:00 to 18:00"
            else "Auto follows the sun: up at ${at[0]}, down at ${at[1]}"
        }
    Group("Time of day", auto) { Choice(daylight, { it == fixedSun }, settings::setFixedSun) }
    Group("Size") { Choice(sizes, { abs(scale - it) < 0.01f }, settings::setScale) }
}

@Composable
private fun Preview(view: Background, sun: Sun, chosen: Boolean, onClick: () -> Unit) {
    val p = LocalPalette.current
    val picture = picture(view, sun, 320)
    Column(
        Modifier.width(150.dp).press(depth = 0.95f, onClick = onClick),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            Modifier.fillMaxWidth()
                .aspectRatio(1.6f)
                .clip(RoundedCornerShape(16.dp))
                .background(if (chosen) p.amber else p.raised)
                .padding(3.dp)
                .clip(RoundedCornerShape(13.dp))
                .background(p.background),
        ) {
            picture?.let {
                Image(it, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
            }
        }
        Words(
            view.scene.name,
            Type.label,
            if (chosen) ink else soft,
            Modifier.padding(top = 6.dp),
        )
    }
}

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
private fun accountsSummary(): Summary {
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
private fun AccountSettings() {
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
                Pill(if (signedOut) "Sign in" else "Sign out", signedOut) {
                    if (signedOut) signIn(source.key) else engine.login.signOut(source.key)
                }
        }
    }
}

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
private fun assistantSummary(settings: Settings): Summary {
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
private fun AssistantSettings(settings: Settings) {
    val p = LocalPalette.current
    val assistant = LocalAssistant.current
    val engine = LocalEngine.current
    val open = LocalOpen.current
    val entered by assistant.key.value.collectAsState()
    val wake by settings.wake.collectAsState()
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
            !ready,
        ) {
            if (entered == null) open(Detail.GeminiKey) else assistant.key.set("")
        }
    }
}

@Composable
private fun dashboardSummary(layout: Layout): Summary {
    val error by layout.error.collectAsState()
    val isHome by LocalHome.current.active.collectAsState()
    return when {
        error != null -> Summary("Layout not updated", true)
        isHome -> Summary("Opens at startup")
        else -> Summary("Opens as an app")
    }
}

@Composable
private fun DashboardSettings(settings: Settings, layout: Layout) {
    val p = LocalPalette.current
    val home = LocalHome.current
    val focus = LocalFocusManager.current
    val isHome by home.active.collectAsState()
    val blocked by home.blocked.collectAsState()
    val url by settings.layoutUrl.collectAsState()
    val error by layout.error.collectAsState()
    Setting(
        "Home app",
        if (blocked && !isHome)
            "Android was told not to ask again. The guide shows how to turn this on over USB"
        else "Opens when the Portal starts, and in place of its home screen",
    ) {
        Toggle(isHome, "Home app", home::set)
    }
    Group("Layout address", "Leave empty to use the file sent over USB") {
        var text by remember { mutableStateOf(url) }
        val save = {
            settings.setLayoutUrl(text)
            focus.clearFocus()
        }
        Column {
            Row(
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Field(text, { text = it }, KeyboardType.Uri, Modifier.weight(1f), "https://", save)
                if (text.trim() != url) Pill("Save", true, onClick = save)
            }
            error?.let {
                Words(
                    "Layout not updated: $it",
                    Type.body,
                    p.bad,
                    Modifier.padding(top = 12.dp),
                    5,
                )
            }
        }
    }
}

/** A line of text to type, finished with the keyboard's Done. [hint] shows while it is empty. */
@Composable
private fun Field(
    text: String,
    onChange: (String) -> Unit,
    type: KeyboardType,
    modifier: Modifier = Modifier,
    hint: String = "",
    onDone: () -> Unit,
) {
    val p = LocalPalette.current
    BasicTextField(
        text,
        onChange,
        modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(p.raised),
        textStyle = Type.body.copy(color = p.ink),
        singleLine = true,
        cursorBrush = SolidColor(p.amber),
        keyboardOptions =
            KeyboardOptions(
                autoCorrectEnabled = false,
                keyboardType = type,
                imeAction = ImeAction.Done,
            ),
        keyboardActions = KeyboardActions(onDone = { onDone() }),
    ) { inner ->
        // Inside the field, so that a press on the padding also starts typing.
        Box(Modifier.fillMaxWidth().padding(20.dp)) {
            if (text.isEmpty()) Words(hint, Type.body, p.soft)
            inner()
        }
    }
}

@Composable
internal fun GeminiKeyDetail() {
    val assistant = LocalAssistant.current
    val open = LocalOpen.current
    var text by remember { mutableStateOf("") }
    Column(Modifier.width(720.dp)) {
        Heading(
            "Set up the voice assistant",
            "On your phone or computer, create a free key at aistudio.google.com/apikey, then type it here",
        )
        Field(text, { text = it }, KeyboardType.Password) {
            if (text.isNotBlank()) {
                assistant.key.set(text)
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
