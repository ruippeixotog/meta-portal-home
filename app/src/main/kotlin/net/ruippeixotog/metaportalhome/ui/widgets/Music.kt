package net.ruippeixotog.metaportalhome.ui.widgets

import android.graphics.BitmapFactory
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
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
import net.ruippeixotog.metaportalhome.core.sources.Speaker
import net.ruippeixotog.metaportalhome.ui.*

/** Why the last request for music failed, by its source. */
private val problems = MutableStateFlow<Map<String, String>>(emptyMap())

private fun Engine.music(source: String, request: suspend MusicSource.() -> Unit) = act {
    attempt(source, request)
}

private suspend fun Engine.attempt(source: String, request: suspend MusicSource.() -> Unit) {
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
        Modifier.size(size).clip(Shapes.picture(size)).background(p.raised),
        Alignment.Center,
    ) {
        if (art != null) Picture(art, Modifier.fillMaxSize(), ContentScale.Fit)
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
        IconButton(Icons.Rounded.SkipPrevious, "Previous", size = small, look = Look.RAISED) {
            engine.music(source) { previous() }
        }
        PlayButton(source, now, big)
        IconButton(Icons.Rounded.SkipNext, "Next", size = small, look = Look.RAISED) {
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
internal fun PlayButton(playing: Boolean, size: Dp, onClick: () -> Unit) =
    IconButton(
        if (playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
        if (playing) "Pause" else "Play",
        size = size,
        look = Look.STRONG,
        onClick = onClick,
    )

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
private fun SpeakerPill(name: String, onClick: () -> Unit) =
    Pill(
        name,
        Modifier.semantics { contentDescription = "Choose a speaker" },
        icon = Icons.Rounded.Speaker,
        onClick = onClick,
    )

/** Something to start with one press. */
@Composable
private fun Choice(
    source: String,
    music: Music,
    size: Dp,
    showBy: Boolean = false,
    width: Dp = size,
    onPlay: () -> Unit = {},
) {
    val engine = LocalEngine.current
    Column(
        Modifier.width(width).press(depth = 0.94f) {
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
            shelves.forEach { (label, _) -> Pill(label, chosen = label == name) { chosen = label } }
        }
    key(name) {
        LazyRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            items(choices, key = { it.uri }) {
                Choice(source, it, 132.dp, name == PODCASTS, onPlay = onPlay)
            }
        }
    }
}

@Composable
internal fun MusicWidget(w: WidgetConfig.Music, modifier: Modifier) {
    val open = LocalOpen.current
    val p = LocalPalette.current
    val engine = LocalEngine.current
    val source = engine.source<MusicSource>(w.source)
    val now = source.playback.collectAsState().value
    val problem = problem(w.source)
    val more = { open(Detail.Music(w.source)) }
    val by = problem ?: now?.let { "${it.song.by} · Spotify" }
    Card(modifier, more) {
        BoxWithConstraints(Modifier.fillMaxSize()) {
            val last = source.recent.collectAsState().value.firstOrNull()
            val icon = minOf(52.dp, maxHeight)
            when {
                now != null && (maxHeight < 150.dp || maxHeight < 223.dp && maxWidth < 220.dp) ->
                    SmallPlayer(source, now.song, by.orEmpty(), problem != null) { size, all ->
                        if (all) Controls(w.source, now, size, minOf(size, 48.dp))
                        else PlayButton(w.source, now, size)
                    }
                now != null -> Player(w.source, now, by.orEmpty(), problem != null, more)
                maxHeight >= 160.dp -> Suggestions(w.source, problem)
                last != null ->
                    SmallPlayer(source, last, problem ?: "Play again", problem != null) { size, _ ->
                        PlayButton(false, size) { engine.music(w.source) { play(last) } }
                    }
                else ->
                    Row(
                        Modifier.align(Alignment.CenterStart),
                        Arrangement.spacedBy(14.dp),
                        Alignment.CenterVertically,
                    ) {
                        Badge(
                            Icons.AutoMirrored.Rounded.QueueMusic,
                            "Music",
                            false,
                            p.good,
                            icon,
                        )
                        Column {
                            Words("Music", Type.title, least = 16.sp)
                            Words(
                                problem ?: "Play something",
                                Type.label,
                                soft,
                                lines = 2,
                                least = 11.sp,
                            )
                        }
                    }
            }
        }
    }
}

/**
 * One piece of music in little height. Its words go beside the cover, or above it when they would
 * have too little width. [controls] gets the size of the play button, and whether there is room for
 * the buttons around it.
 */
@Composable
private fun SmallPlayer(
    source: MusicSource,
    music: Music,
    detail: String,
    long: Boolean,
    controls: @Composable (Dp, Boolean) -> Unit,
) =
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val gap = 14.dp
        val words = linesHeight(Type.title, Type.label)
        val narrow = maxWidth < 300.dp
        val cover = minOf(if (narrow) 56.dp else 72.dp, maxHeight)
        val play = minOf(if (narrow) 48.dp else 56.dp, maxHeight)
        val under = minOf(56.dp, maxHeight - words - 6.dp)
        val all = maxWidth >= under * 2.24f + minOf(under, 48.dp) * 2 + 4.dp
        val lines = if (maxHeight < words * 1.6f) 1 else 2
        // The width between the cover and the play button.
        val between = maxWidth - cover - play - gap * 2
        if (between < 110.dp && under >= 40.dp)
            Column(Modifier.fillMaxSize(), Arrangement.SpaceBetween) {
                Column {
                    Words(music.title, Type.title, least = 16.sp)
                    Words(detail, Type.label, soft, least = 13.sp)
                }
                Row(
                    Modifier.fillMaxWidth(),
                    Arrangement.SpaceBetween,
                    Alignment.CenterVertically,
                ) {
                    Cover(source, music, under)
                    controls(under, all)
                }
            }
        else
            Row(
                Modifier.fillMaxSize(),
                Arrangement.spacedBy(gap),
                Alignment.CenterVertically,
            ) {
                if (between >= 70.dp) Cover(source, music, cover)
                Column(Modifier.weight(1f)) {
                    Words(music.title, Type.title, lines = lines)
                    Words(detail, Type.label, soft, lines = if (long) lines + 1 else 1)
                }
                controls(play, false)
            }
    }

/** What is playing, with its words beside the cover, or under it where there is more height. */
@Composable
private fun Player(source: String, now: Playback, by: String, long: Boolean, more: () -> Unit) =
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val music = LocalEngine.current.source<MusicSource>(source)
        val place = now.speaker?.name ?: "Speaker"
        val wide = maxWidth
        val tall = maxHeight
        val beside = wide - 136.dp
        if (tall >= 223.dp && wide <= tall * 1.3f && (tall >= 300.dp || beside < 130.dp)) {
            val progress = tall >= 250.dp
            val speaker = tall >= 300.dp
            val rest = 133.dp + (if (progress) 18.dp else 0.dp) + (if (speaker) 63.dp else 0.dp)
            Column(
                Modifier.fillMaxSize(),
                Arrangement.SpaceBetween,
                Alignment.CenterHorizontally,
            ) {
                Cover(music, now.song, minOf(wide, tall - rest))
                Column(Modifier.fillMaxWidth()) {
                    Words(now.song.title, Type.title, least = 16.sp)
                    Words(by, Type.label, soft, lines = if (long) 2 else 1)
                    if (progress) Progress(now, Modifier.padding(top = 12.dp))
                }
                Controls(source, now, minOf(64.dp, wide * 0.34f), minOf(52.dp, wide * 0.28f))
                if (speaker) SpeakerPill(place, onClick = more)
            }
        } else {
            val cover = minOf(maxOf(120.dp, tall / 2), tall - 80.dp, wide - 140.dp)
            Column(Modifier.fillMaxSize(), Arrangement.SpaceBetween) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Cover(music, now.song, cover)
                    Column {
                        val lines = if (cover < 80.dp) 1 else 2
                        Words(now.song.title, Type.title, lines = lines, least = 18.sp)
                        Words(by, Type.label, soft, lines = lines, least = 13.sp)
                    }
                }
                if (tall - cover >= 130.dp) Progress(now)
                Row(
                    Modifier.fillMaxWidth(),
                    Arrangement.spacedBy(8.dp),
                    Alignment.CenterVertically,
                ) {
                    Box(Modifier.weight(1f)) {
                        if (wide > 300.dp) SpeakerPill(place, onClick = more)
                    }
                    Controls(source, now, 60.dp, 48.dp)
                }
            }
        }
    }

/** Music to start with, in as many covers as fit. */
@Composable
private fun Suggestions(name: String, problem: String?) =
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val source = LocalEngine.current.source<MusicSource>(name)
        val speakers by source.speakers.collectAsState()
        val choices = suggestions(source)
        val gap = 14.dp
        val label = linesHeight(Type.label) + 8.dp
        val room = maxHeight - linesHeight(Type.title, Type.label) - gap
        // Three covers in a row, or two where the titles under three would be cut short.
        val least = if ((maxWidth - gap * 2) / 3 >= 64.dp) 3 else 2
        val most = minOf((maxWidth - gap * (least - 1)) / least, room - label, 132.dp)
        val across = ((maxWidth + gap) / (most + gap)).toInt().coerceAtLeast(least)
        val slot = (maxWidth - gap * (across - 1)) / across
        val size = minOf(slot, room - label)
        val down = ((room + gap) / (size + label + gap)).toInt().coerceAtLeast(1)
        Column(Modifier.fillMaxSize(), Arrangement.SpaceBetween) {
            Column {
                Words("Play something", Type.title, least = 16.sp)
                Words(
                    problem
                        ?: remember(speakers) { source.speaker }?.let { "On ${it.name}" }
                        ?: "Spotify",
                    Type.label,
                    soft,
                    lines = 2,
                )
            }
            Column(verticalArrangement = Arrangement.spacedBy(gap)) {
                choices.take(across * down).chunked(across).forEach { row ->
                    Row(horizontalArrangement = Arrangement.spacedBy(gap)) {
                        row.forEach {
                            Choice(name, it, size, width = if (across == 2) slot else size)
                        }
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
                    Words(now.song.title, Type.subheading, lines = 2)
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
        now?.speaker?.let { key(it.id) { Volume(d.source, it) } }
    }
}

/** The volume of a [speaker] that lets it be changed. The buttons move it by one level. */
@Composable
private fun Volume(source: String, speaker: Speaker) {
    val engine = LocalEngine.current
    val p = LocalPalette.current
    val scale = speaker.scale
    val (volume, ask) =
        rememberAsked(speaker.volume) {
            engine.actLive("$source/volume") { engine.attempt(source) { setVolume(it) } }
        }
    if (volume == null) return
    Words("Volume", Type.label, soft, Modifier.padding(top = 20.dp, bottom = 8.dp))
    Row(
        horizontalArrangement = Arrangement.spacedBy(14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconButton(Icons.Rounded.Remove, "Quieter", size = 56.dp, look = Look.RAISED) {
            ask { scale.step(it, -1) }
        }
        Slider(
            volume / 100f,
            "Volume",
            Brush.horizontalGradient(listOf(p.good.copy(alpha = 0.55f), p.good)),
            Modifier.weight(1f),
            steps = scale.max,
        ) { share ->
            ask { (share * 100).roundToInt() }
        }
        IconButton(Icons.Rounded.Add, "Louder", size = 56.dp, look = Look.RAISED) {
            ask { scale.step(it, 1) }
        }
    }
}
