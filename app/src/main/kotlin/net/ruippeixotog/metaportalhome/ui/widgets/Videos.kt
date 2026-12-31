package net.ruippeixotog.metaportalhome.ui.widgets

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.Icon
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import net.ruippeixotog.metaportalhome.Engine
import net.ruippeixotog.metaportalhome.core.WidgetConfig
import net.ruippeixotog.metaportalhome.core.assistant.tools.Card as AnswerCard
import net.ruippeixotog.metaportalhome.core.sources.ScreenState
import net.ruippeixotog.metaportalhome.core.sources.Video
import net.ruippeixotog.metaportalhome.core.sources.VideoFinder
import net.ruippeixotog.metaportalhome.core.sources.VideoProblem
import net.ruippeixotog.metaportalhome.core.sources.VideoScreen
import net.ruippeixotog.metaportalhome.core.sources.Videos
import net.ruippeixotog.metaportalhome.ui.*

private fun Engine.videos(source: String, request: suspend Videos.() -> Unit) = act {
    tryVideos(source, request)
}

private suspend fun Engine.tryVideos(source: String, request: suspend Videos.() -> Unit) {
    val problem =
        try {
            source<Videos>(source).request()
            null
        } catch (e: VideoProblem) {
            e.message
        }
    report(source, problem)
}

private val Video.about
    get() = listOfNotNull("Live".takeIf { live }, by).joinToString("  ·  ")

/** A picture as wide as videos are, or a sign for one while there is none. */
@Composable
private fun Still(art: ImageBitmap?, width: Dp) {
    val p = LocalPalette.current
    val height = width * 9 / 16
    Box(
        Modifier.size(width, height).clip(Shapes.picture(height)).background(p.raised),
        Alignment.Center,
    ) {
        if (art != null) Picture(art, Modifier.fillMaxSize())
        else Icon(Icons.Rounded.SmartDisplay, null, Modifier.size(height * 0.4f), p.soft)
    }
}

@Composable
private fun Still(finder: VideoFinder, video: Video, width: Dp) =
    Still(rememberPicture(finder, video.art, finder::image), width)

@Composable
private fun rememberStill(screen: VideoScreen?, state: ScreenState?): ImageBitmap? =
    rememberPicture(screen, state?.now?.art) { screen?.image(it) }

/** A video to start with one press. */
@Composable
private fun Choice(source: String, video: Video, width: Dp) {
    val engine = LocalEngine.current
    Column(
        Modifier.width(width).press(depth = 0.94f) { engine.videos(source) { play(video) } },
    ) {
        Still(engine.source<Videos>(source), video, width)
        Words(video.title, Type.label, modifier = Modifier.padding(top = 8.dp))
    }
}

/** Opens a search for something to play on a [screen]. */
@Composable
private fun search(source: String, screen: VideoScreen?, parent: Detail? = null): () -> Unit {
    val open = LocalOpen.current
    val videos = LocalEngine.current.source<Videos>(source)
    return {
        videos.chosen.value = screen
        open(Detail.VideoSearch(source, parent = parent))
    }
}

@Composable
internal fun VideosWidget(w: WidgetConfig.Videos, modifier: Modifier) {
    val open = LocalOpen.current
    val source = LocalEngine.current.source<Videos>(w.source)
    val states by source.states.collectAsState(emptyMap())
    val chosen by source.chosen.collectAsState()
    val recent by source.recent.collectAsState()
    val starting by source.starting.collectAsState()
    val screen = remember(states, chosen) { source.active(states) }
    val state = states[screen]
    val note = problem(w.source) ?: starting?.let { "Starting “${it.title}”…" }
    val search = search(w.source, screen)
    Card(modifier, { open(Detail.Videos(w.source)) }) {
        BoxWithConstraints {
            val roomy = maxHeight >= 180.dp
            val label = if (maxWidth >= 200.dp) "Search YouTube" else "Search"
            val shelf = maxHeight >= 250.dp && maxWidth >= 200.dp && recent.isNotEmpty()
            Column(Modifier.fillMaxSize(), Arrangement.spacedBy(16.dp)) {
                Box(Modifier.weight(1f).fillMaxWidth()) {
                    when {
                        screen != null && state?.now != null ->
                            ShowingTile(w.source, screen, state, note)
                        shelf -> Recent(w.source, recent, note ?: state?.let { "On ${it.name}" })
                        else ->
                            Tile(
                                badge = {
                                    Badge(
                                        Icons.Rounded.SmartDisplay,
                                        "YouTube",
                                        false,
                                        LocalPalette.current.blue,
                                        it,
                                    )
                                },
                                control =
                                    if (roomy) null
                                    else {
                                        {
                                            IconButton(
                                                Icons.Rounded.Search,
                                                "Search YouTube",
                                                size = minOf(it, 56.dp),
                                                look = Look.RAISED,
                                                enabled = screen != null,
                                                onClick = search,
                                            )
                                        }
                                    },
                            ) {
                                TileWords(
                                    "YouTube",
                                    note ?: if (screen == null) "No TV set up" else state?.name,
                                )
                            }
                    }
                }
                if (roomy)
                    Pill(
                        label,
                        Modifier.fillMaxWidth(),
                        icon = Icons.Rounded.Search,
                        enabled = screen != null,
                        onClick = search,
                    )
            }
        }
    }
}

/** What a [screen] is showing, with its controls, and a larger picture where there is room. */
@Composable
private fun ShowingTile(source: String, screen: VideoScreen, state: ScreenState, note: String?) =
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val now = state.now ?: return@BoxWithConstraints
        val art = rememberStill(screen, state)
        val about = note ?: "${state.name} · YouTube"
        val bar = if (now.position == null) 0.dp else 18.dp
        // The height left for the picture over the words, the progress and the controls.
        val above = maxHeight - linesHeight(Type.title, Type.body) - bar - 56.dp - 28.dp
        val picture = minOf(maxWidth, above * 16 / 9)
        if (above >= 90.dp && maxWidth >= 180.dp)
            Column(Modifier.fillMaxSize(), Arrangement.SpaceBetween) {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Still(art, picture)
                    TileWords(now.title, about)
                    now.position?.let { Progress(it, now.playing) }
                }
                Controls(source, screen, now.playing, 56.dp)
            }
        else {
            // In one row, the buttons leave little width for the words.
            val roomy = maxWidth >= if (maxHeight >= 110.dp) 240.dp else 380.dp
            Tile(
                icon = if (art != null) 72.dp else 56.dp,
                badge = {
                    if (art != null) Picture(art, Modifier.size(it).clip(Shapes.picture(it)))
                    else
                        Badge(
                            Icons.Rounded.SmartDisplay,
                            state.name,
                            true,
                            LocalPalette.current.blue,
                            it,
                        )
                },
                control = {
                    Controls(source, screen, now.playing, minOf(it, 56.dp), roomy)
                },
            ) {
                TileWords(now.title, about)
            }
        }
    }

/** Play or pause, after a button to stop if there is room for [both]. */
@Composable
private fun Controls(
    source: String,
    screen: VideoScreen,
    playing: Boolean,
    size: Dp,
    both: Boolean = true,
) {
    val engine = LocalEngine.current
    Row(
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (both)
            IconButton(Icons.Rounded.Stop, "Stop", size = size, look = Look.RAISED) {
                engine.videos(source) { screen.stop() }
            }
        PlayButton(playing, size) {
            engine.videos(source) { if (playing) screen.pause() else screen.resume() }
        }
    }
}

/** The videos started last, as many as fit. */
@Composable
private fun Recent(source: String, videos: List<Video>, note: String?) =
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val gap = 14.dp
        val label = linesHeight(Type.label) + 8.dp
        val room = maxHeight - linesHeight(Type.title, Type.label) - gap
        val across = ((maxWidth + gap) / (150.dp + gap)).toInt().coerceAtLeast(1)
        val width = minOf((maxWidth - gap * (across - 1)) / across, (room - label) * 16 / 9)
        val down = ((room + gap) / (width * 9 / 16 + label + gap)).toInt().coerceAtLeast(1)
        Column(Modifier.fillMaxSize(), Arrangement.SpaceBetween) {
            Column {
                Words("YouTube", Type.title, least = 16.sp)
                Words(note.orEmpty(), Type.label, soft)
            }
            Column(verticalArrangement = Arrangement.spacedBy(gap)) {
                videos.take(across * down).chunked(across).forEach { row ->
                    Row(horizontalArrangement = Arrangement.spacedBy(gap)) {
                        row.forEach { Choice(source, it, width) }
                    }
                }
            }
        }
    }

/** What the screens are showing, and the choice of one of them. */
@Composable
internal fun VideosDetail(d: Detail.Videos) {
    val engine = LocalEngine.current
    val p = LocalPalette.current
    val source = engine.source<Videos>(d.source)
    val states by source.states.collectAsState(emptyMap())
    val recent by source.recent.collectAsState()
    val starting by source.starting.collectAsState()
    val chosen by source.chosen.collectAsState()
    var picked by remember { mutableStateOf<VideoScreen?>(null) }
    val screen = picked ?: remember(states, chosen) { source.active(states) }
    val state = states[screen]
    val now = state?.now
    val search = search(d.source, screen, d)
    Column(Modifier.width(620.dp).verticalScroll(rememberScrollState())) {
        Heading(
            "YouTube",
            problem(d.source)
                ?: starting?.let { "Starting “${it.title}”…" }
                ?: state?.let { "On ${it.name}" }
                ?: Videos.NO_SCREEN,
        )
        if (screen != null && now != null) {
            Row(
                Modifier.fillMaxWidth(),
                Arrangement.spacedBy(22.dp),
                Alignment.CenterVertically,
            ) {
                Still(rememberStill(screen, state), 220.dp)
                Column(Modifier.weight(1f), Arrangement.spacedBy(4.dp)) {
                    Words(now.title, Type.subheading, lines = 2)
                    now.by?.let { Words(it, Type.body, soft, Modifier.padding(bottom = 8.dp)) }
                    Row(
                        Modifier.fillMaxWidth(),
                        Arrangement.SpaceBetween,
                        Alignment.CenterVertically,
                    ) {
                        Controls(d.source, screen, now.playing, 64.dp)
                        Pill("Search YouTube", icon = Icons.Rounded.Search, onClick = search)
                    }
                }
            }
            now.position?.let {
                key(screen, now.title, now.playing) {
                    Seek("${d.source}/${screen.id}/seek", it, now.playing, p.blue) { time ->
                        engine.tryVideos(d.source) { screen.seek(time) }
                    }
                }
            }
        } else {
            if (recent.isNotEmpty()) {
                Words("Watch again", Type.label, soft, Modifier.padding(bottom = 8.dp))
                LazyRow(
                    Modifier.padding(bottom = 24.dp),
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    items(recent, key = { it.id }) { Choice(d.source, it, 196.dp) }
                }
            }
            ActionButton(
                "Search YouTube",
                icon = Icons.Rounded.Search,
                main = true,
                enabled = screen != null,
                onClick = search,
            )
        }
        if (source.screens.isNotEmpty())
            Words("Play on", Type.label, soft, Modifier.padding(top = 24.dp, bottom = 4.dp))
        source.screens.forEach { s ->
            val each = states[s] ?: return@forEach
            DeviceRow(
                Icons.Rounded.Tv,
                each.name,
                s == screen,
                p.blue,
                if (each.reachable) null else "Unavailable",
            ) {
                picked = s
                source.chosen.value = s
            }
        }
        if (screen != null && state != null)
            key(screen) {
                Volume("${d.source}/${screen.id}/volume", state.volume, p.blue, state.scale) {
                    engine.tryVideos(d.source) { screen.setVolume(it) }
                }
            }
    }
}

/** A place to type what to watch, and the videos found. */
@Composable
internal fun VideoSearchDetail(d: Detail.VideoSearch) {
    val engine = LocalEngine.current
    val open = LocalOpen.current
    val source = engine.source<Videos>(d.source)
    var found by remember { mutableStateOf<List<Video>?>(null) }
    var problem by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(Unit) {
        if (d.text.isEmpty()) return@LaunchedEffect
        try {
            found = source.search(d.text)
        } catch (e: VideoProblem) {
            problem = e.message
        }
    }
    Column(Modifier.width(720.dp)) {
        Heading("What to watch?", "Videos from YouTube")
        SearchField(d.text, "A title, a topic or a channel") { open(d.copy(text = it)) }
        if (d.text.isEmpty()) return@Column
        val videos = found
        if (videos.isNullOrEmpty())
            Words(
                problem ?: if (videos == null) "Searching…" else "Nothing was found",
                Type.body,
                soft,
                Modifier.padding(top = 20.dp),
                2,
            )
        else
            Column(
                Modifier.padding(top = 12.dp)
                    .heightIn(max = 460.dp)
                    .verticalScroll(rememberScrollState()),
            ) {
                videos.forEach { video ->
                    VideoRow(source, video) {
                        engine.videos(d.source) { play(video) }
                        open(Detail.Videos(d.source))
                    }
                }
            }
    }
}

@Composable
private fun VideoRow(finder: VideoFinder, video: Video, onClick: () -> Unit) =
    Row(
        Modifier.fillMaxWidth().press(onClick = onClick).padding(vertical = 10.dp),
        Arrangement.spacedBy(18.dp),
        Alignment.CenterVertically,
    ) {
        Still(finder, video, 160.dp)
        Column(Modifier.weight(1f)) {
            Words(video.title, Type.title, lines = 2)
            Words(video.about, Type.body, soft)
        }
    }

/** A video that started, next to a spoken answer. */
@Composable
internal fun WatchingCard(card: AnswerCard.Watching, modifier: Modifier) =
    Row(modifier, Arrangement.spacedBy(16.dp), Alignment.CenterVertically) {
        Still(card.finder, card.video, 128.dp)
        Column {
            Words(card.video.title, Type.title, lines = 2)
            Words("${card.video.by} · YouTube · ${card.screen}", Type.label, soft)
        }
    }
