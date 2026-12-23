package net.ruippeixotog.metaportalhome.ui

import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.Icon
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.io.IOException
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.withContext
import net.ruippeixotog.metaportalhome.Engine
import net.ruippeixotog.metaportalhome.core.AuthException
import net.ruippeixotog.metaportalhome.core.WidgetConfig
import net.ruippeixotog.metaportalhome.core.sources.Music
import net.ruippeixotog.metaportalhome.core.sources.MusicProblem
import net.ruippeixotog.metaportalhome.core.sources.MusicSource
import net.ruippeixotog.metaportalhome.core.sources.Playback

/** Why the last request for music failed, by its source. */
private val problems = MutableStateFlow<Map<String, String>>(emptyMap())

private fun Engine.music(source: String, request: suspend MusicSource.() -> Unit) = act {
    val problem =
        try {
            source<MusicSource>(source).request()
            null
        } catch (e: MusicProblem) {
            e.message
        } catch (_: AuthException) {
            "Spotify needs signing in again"
        } catch (_: IOException) {
            "Spotify can’t be reached"
        }
    problems.value =
        if (problem == null) problems.value - source else problems.value + (source to problem)
}

/** What went wrong with the last request, for a few seconds. */
@Composable
private fun problem(source: String): String? {
    val all by problems.collectAsState()
    val problem = all[source]
    LaunchedEffect(problem) {
        if (problem != null) {
            delay(6_000)
            problems.value -= source
        }
    }
    return problem
}

@Composable
private fun rememberArt(source: MusicSource, url: String?): ImageBitmap? {
    val art by
        produceState<ImageBitmap?>(null, source, url) {
            value = url?.let {
                withContext(Dispatchers.IO) {
                    runCatching {
                        source.image(it)?.let { bytes ->
                            BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.asImageBitmap()
                        }
                    }
                        .getOrNull()
                }
            }
        }
    return art
}

/** The cover of some music, or a note while there is none. */
@Composable
fun Cover(source: MusicSource, music: Music, size: Dp) {
    val p = LocalPalette.current
    val art = rememberArt(source, music.art)
    Box(
        Modifier.size(size).clip(RoundedCornerShape(size * 0.12f)).background(p.raised),
        Alignment.Center,
    ) {
        if (art != null) Image(art, null, Modifier.fillMaxSize(), contentScale = ContentScale.Fit)
        else Icon(Icons.Rounded.MusicNote, null, Modifier.size(size * 0.4f), p.soft)
    }
}

/** Previous, play or pause, and next. */
@Composable
private fun Controls(source: String, now: Playback, big: Dp, small: Dp) {
    val engine = LocalEngine.current
    Row(
        horizontalArrangement = Arrangement.spacedBy(big * 0.12f),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconButton(Icons.Rounded.SkipPrevious, "Previous", Modifier, small, small * 0.6f, ink) {
            engine.music(source) { previous() }
        }
        PlayButton(source, now, big)
        IconButton(Icons.Rounded.SkipNext, "Next", Modifier, small, small * 0.6f, ink) {
            engine.music(source) { next() }
        }
    }
}

@Composable
private fun PlayButton(source: String, now: Playback, size: Dp) {
    val engine = LocalEngine.current
    PlayButton(now.playing, size) {
        engine.music(source) { if (now.playing) pause() else resume() }
    }
}

@Composable
private fun PlayButton(playing: Boolean, size: Dp, onClick: () -> Unit) {
    val p = LocalPalette.current
    IconButton(
        if (playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
        if (playing) "Pause" else "Play",
        Modifier,
        size,
        size * 0.5f,
        p.background,
        p.ink,
        onClick,
    )
}

@Composable
private fun Progress(now: Playback, modifier: Modifier = Modifier) {
    val p = LocalPalette.current
    val at by
        produceState(now.positionNow(), now) {
            while (true) {
                value = now.positionNow()
                delay(1_000)
            }
        }
    Box(modifier.fillMaxWidth().height(6.dp).clip(CircleShape).background(p.track)) {
        val share = if (now.length == 0L) 0f else at.toFloat() / now.length
        Box(Modifier.fillMaxWidth(share).fillMaxHeight().background(p.ink))
    }
}

/** The name of the speaker, which opens the choice of another. */
@Composable
private fun SpeakerPill(name: String, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val p = LocalPalette.current
    Row(
        modifier
            .press(depth = 0.94f, onClick = onClick)
            .clip(CircleShape)
            .background(p.raised)
            .heightIn(min = 48.dp)
            .padding(horizontal = 16.dp)
            .semantics { contentDescription = "Choose a speaker" },
        Arrangement.spacedBy(8.dp),
        Alignment.CenterVertically,
    ) {
        Icon(Icons.Rounded.Speaker, null, Modifier.size(20.dp), p.soft)
        Words(name, Type.label, modifier = Modifier.weight(1f, fill = false))
    }
}

/** Something to start with one press. */
@Composable
private fun Choice(
    source: String,
    music: Music,
    size: Dp,
    showBy: Boolean = false,
    onPlay: () -> Unit = {},
) {
    val engine = LocalEngine.current
    Column(
        Modifier.width(size).press(depth = 0.94f) {
            engine.music(source) { play(music) }
            onPlay()
        },
    ) {
        Cover(engine.source<MusicSource>(source), music, size)
        Words(music.title, Type.label, modifier = Modifier.padding(top = 8.dp))
        if (showBy) Words(music.by, Type.label, soft)
    }
}

/** What was played last, then the playlists. */
@Composable
private fun suggestions(source: MusicSource): List<Music> {
    val recent by source.recent.collectAsState()
    val playlists by source.playlists.collectAsState()
    return remember(recent, playlists) { (recent + playlists).distinctBy { it.uri } }
}

private const val PODCASTS = "Podcasts"

/** Rows of music to swipe through, one at a time. Rows without music are left out. */
@Composable
private fun Shelves(source: String, onPlay: () -> Unit = {}) {
    val music = LocalEngine.current.source<MusicSource>(source)
    val shelves =
        listOf(
                "Recent" to music.recent.collectAsState().value,
                "Top artists" to music.topArtists.collectAsState().value,
                PODCASTS to music.podcasts.collectAsState().value,
                "Playlists" to music.playlists.collectAsState().value,
            )
            .filter { it.second.isNotEmpty() }
    var chosen by remember { mutableStateOf<String?>(null) }
    val (name, choices) = shelves.find { it.first == chosen } ?: shelves.firstOrNull() ?: return
    if (shelves.size > 1)
        Row(Modifier.padding(bottom = 16.dp), Arrangement.spacedBy(8.dp)) {
            shelves.forEach { (label, _) -> Pill(label, label == name) { chosen = label } }
        }
    key(name) {
        LazyRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            items(choices, key = { it.uri }) {
                Choice(source, it, 132.dp, name == PODCASTS, onPlay)
            }
        }
    }
}

@Composable
fun MusicWidget(w: WidgetConfig.Music, modifier: Modifier) {
    val open = LocalOpen.current
    val p = LocalPalette.current
    val engine = LocalEngine.current
    val source = engine.source<MusicSource>(w.source)
    val now = source.playback.collectAsState().value
    val speakers by source.speakers.collectAsState()
    val problem = problem(w.source)
    val more = { open(Detail.Music(w.source)) }
    Card(modifier, more) {
        BoxWithConstraints(Modifier.fillMaxSize()) {
            val wide = maxWidth
            val tall = maxHeight
            if (now == null) {
                val suggestions = suggestions(source)
                val last = source.recent.collectAsState().value.firstOrNull()
                if (tall < 180.dp && last != null)
                    Row(
                        Modifier.fillMaxWidth().align(Alignment.CenterStart),
                        Arrangement.spacedBy(14.dp),
                        Alignment.CenterVertically,
                    ) {
                        Cover(source, last, if (wide < 300.dp) 56.dp else 72.dp)
                        Column(Modifier.weight(1f)) {
                            Words(last.title, Type.title, lines = 2)
                            Words(problem ?: "Play again", Type.label, soft, lines = 3)
                        }
                        PlayButton(false, if (wide < 300.dp) 48.dp else 56.dp) {
                            engine.music(w.source) { play(last) }
                        }
                    }
                else if (tall < 180.dp)
                    Row(
                        Modifier.align(Alignment.CenterStart),
                        Arrangement.spacedBy(14.dp),
                        Alignment.CenterVertically,
                    ) {
                        Badge(Icons.AutoMirrored.Rounded.QueueMusic, "Music", false, p.good)
                        Column {
                            Words("Music", Type.title)
                            Words(problem ?: "Play something", Type.label, soft, lines = 2)
                        }
                    }
                else
                    Column(Modifier.fillMaxSize(), Arrangement.SpaceBetween) {
                        Column {
                            Words("Play something", Type.title)
                            Words(
                                problem
                                    ?: remember(speakers) { source.speaker }
                                        ?.let { "On ${it.name}" }
                                    ?: "Spotify",
                                Type.label,
                                soft,
                                lines = 2,
                            )
                        }
                        val count = if (wide > 460.dp) 4 else 3
                        val size = minOf((wide - 14.dp * (count - 1)) / count, tall - 100.dp)
                        Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                            suggestions.take(count).forEach { Choice(w.source, it, size) }
                        }
                    }
                return@BoxWithConstraints
            }
            val by = problem ?: "${now.song.by} · Spotify"
            val place = now.speaker?.name ?: "Speaker"
            when {
                tall < 180.dp ->
                    Row(
                        Modifier.fillMaxWidth().align(Alignment.CenterStart),
                        Arrangement.spacedBy(14.dp),
                        Alignment.CenterVertically,
                    ) {
                        Cover(source, now.song, if (wide < 300.dp) 56.dp else 72.dp)
                        Column(Modifier.weight(1f)) {
                            Words(now.song.title, Type.title, lines = 2)
                            Words(by, Type.label, soft, lines = if (problem != null) 3 else 1)
                        }
                        PlayButton(w.source, now, if (wide < 300.dp) 48.dp else 56.dp)
                    }
                tall < 330.dp ->
                    Column(Modifier.fillMaxSize(), Arrangement.SpaceBetween) {
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(16.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Cover(source, now.song, minOf(120.dp, tall - 80.dp))
                            Column {
                                Words(now.song.title, Type.title, lines = 2)
                                Words(by, Type.label, soft, lines = 2)
                            }
                        }
                        Row(
                            Modifier.fillMaxWidth(),
                            Arrangement.spacedBy(8.dp),
                            Alignment.CenterVertically,
                        ) {
                            Box(Modifier.weight(1f)) {
                                if (wide > 300.dp) SpeakerPill(place, onClick = more)
                            }
                            Controls(w.source, now, 60.dp, 48.dp)
                        }
                    }
                else ->
                    Column(
                        Modifier.fillMaxSize(),
                        Arrangement.SpaceBetween,
                        Alignment.CenterHorizontally,
                    ) {
                        Cover(source, now.song, minOf(wide, tall - 214.dp))
                        Column(Modifier.fillMaxWidth()) {
                            Words(now.song.title, Type.title)
                            Words(by, Type.label, soft, lines = if (problem != null) 2 else 1)
                            Progress(now, Modifier.padding(top = 12.dp))
                        }
                        Controls(w.source, now, 64.dp, 52.dp)
                        SpeakerPill(place, onClick = more)
                    }
            }
        }
    }
}

@Composable
internal fun MusicDetail(d: Detail.Music) {
    val engine = LocalEngine.current
    val p = LocalPalette.current
    val source = engine.source<MusicSource>(d.source)
    val now = source.playback.collectAsState().value
    val speakers by source.speakers.collectAsState()
    var chosen by remember { mutableStateOf(source.speaker?.id) }
    val on = now?.speaker?.id ?: chosen
    val problem = problem(d.source)
    var browsing by remember { mutableStateOf(false) }
    LaunchedEffect(source) { engine.music(d.source) { refreshSpeakers() } }
    if (now != null && browsing) {
        Column(Modifier.width(620.dp)) {
            Heading("Play something else", problem ?: "Spotify")
            Shelves(d.source) { browsing = false }
            Pill("Back", modifier = Modifier.padding(top = 24.dp)) { browsing = false }
        }
        return
    }
    Column(Modifier.width(620.dp).verticalScroll(rememberScrollState())) {
        Heading("Music", problem ?: "Spotify")
        if (now != null) {
            Row(
                Modifier.fillMaxWidth(),
                Arrangement.spacedBy(22.dp),
                Alignment.CenterVertically,
            ) {
                Cover(source, now.song, 150.dp)
                Column(Modifier.weight(1f), Arrangement.spacedBy(4.dp)) {
                    Words(now.song.title, type(26.sp, 600), lines = 2)
                    Words(now.song.by, Type.body, soft, Modifier.padding(bottom = 8.dp))
                    Row(
                        Modifier.fillMaxWidth(),
                        Arrangement.SpaceBetween,
                        Alignment.CenterVertically,
                    ) {
                        Controls(d.source, now, 64.dp, 52.dp)
                        Pill("Something else") { browsing = true }
                    }
                }
            }
            Progress(now, Modifier.padding(top = 18.dp))
        } else Shelves(d.source)
        Words("Play on", Type.label, soft, Modifier.padding(top = 24.dp, bottom = 4.dp))
        speakers.forEach { s ->
            val here = s.id == on
            Row(
                Modifier.fillMaxWidth()
                    .press {
                        chosen = s.id
                        engine.music(d.source) { moveTo(s) }
                    }
                    .heightIn(min = 56.dp),
                Arrangement.spacedBy(14.dp),
                Alignment.CenterVertically,
            ) {
                Icon(
                    Icons.Rounded.Speaker,
                    null,
                    Modifier.size(24.dp),
                    if (here) p.good else p.soft,
                )
                Words(s.name, Type.title, if (here) p.good else p.ink, Modifier.weight(1f))
                if (here) Icon(Icons.Rounded.Check, "Chosen", Modifier.size(24.dp), p.good)
            }
        }
        Words(
            if (speakers.isEmpty())
                "No speakers yet. Play something once on a speaker from the Spotify app, and it appears here"
            else "Is one missing? Play on it once from the Spotify app",
            Type.label,
            soft,
            Modifier.padding(top = 6.dp),
            lines = 2,
        )
        val volume = now?.speaker?.volume
        if (volume != null) {
            Words("Volume", Type.label, soft, Modifier.padding(top = 20.dp, bottom = 8.dp))
            Slider(
                volume / 100f,
                "Volume",
                Brush.horizontalGradient(listOf(p.good.copy(alpha = 0.55f), p.good)),
            ) {
                engine.music(d.source) { setVolume((it * 100).roundToInt()) }
            }
        }
    }
}
