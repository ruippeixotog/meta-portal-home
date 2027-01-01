package net.ruippeixotog.metaportalhome.core.sources

import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import net.ruippeixotog.metaportalhome.core.AuthException
import net.ruippeixotog.metaportalhome.core.Session
import net.ruippeixotog.metaportalhome.core.emptyObject
import net.ruippeixotog.metaportalhome.core.flag
import net.ruippeixotog.metaportalhome.core.num
import net.ruippeixotog.metaportalhome.core.obj
import net.ruippeixotog.metaportalhome.core.objects
import net.ruippeixotog.metaportalhome.core.parseObject
import net.ruippeixotog.metaportalhome.core.picture
import net.ruippeixotog.metaportalhome.core.query
import net.ruippeixotog.metaportalhome.core.str
import net.ruippeixotog.metaportalhome.core.toBody
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request

/**
 * Spotify's Web API. It controls any speaker that Spotify lists for the account, which needs
 * Premium. Some speakers are only listed after playing something from the Spotify app.
 */
class Spotify(
    private val http: OkHttpClient,
    private val session: Session,
    /** The name of the speaker to start on, when nothing has played yet. */
    private val first: String? = null,
    /** The loudest that speakers may go, by their names, on Spotify's scale of 0 to 100. */
    private val maxVolumes: Map<String, Int> = emptyMap(),
    private val base: String = "https://api.spotify.com",
) : MusicSource {
    override val status = MutableStateFlow(Status.CONNECTING)
    override val playback = MutableStateFlow<Playback?>(null)
    override val speakers = MutableStateFlow<List<Speaker>>(emptyList())
    override val playlists = MutableStateFlow<List<Music>>(emptyList())
    override val recent = MutableStateFlow<List<Music>>(emptyList())
    override val topArtists = MutableStateFlow<List<Music>>(emptyList())
    override val podcasts = MutableStateFlow<List<Music>>(emptyList())
    @Volatile private var chosen: String? = null
    private val changed = Channel<Unit>(Channel.CONFLATED)

    override val speaker: Speaker?
        get() =
            playback.value?.speaker
                ?: speakers.value.find { it.id == chosen }
                ?: first?.let { speakers.value.named(it, Speaker::name) }
                ?: speakers.value.singleOrNull()

    override suspend fun run() {
        var listedAt = 0L
        var podcastsAt = 0L
        while (true) {
            var wait = IDLE_MS
            try {
                if (!session.signedIn) throw AuthException("Not signed in")
                if (System.currentTimeMillis() - listedAt > LISTS_MS) {
                    refreshSpeakers()
                    playlists.value = readPlaylists()
                    refreshHistory()
                    listedAt = System.currentTimeMillis()
                }
                val before = playback.value
                playback.value = readPlayback()
                if (before != null && playback.value == null) refreshHistory()
                status.value = Status.ONLINE
                val finished = before?.song?.uri.takeIf { it != playback.value?.song?.uri }
                if (
                    finished?.let(::isEpisode) == true ||
                        System.currentTimeMillis() - podcastsAt > PODCASTS_MS
                ) {
                    podcastsAt = System.currentTimeMillis()
                    refreshPodcasts()
                }
                playback.value
                    ?.takeIf { it.playing }
                    ?.let {
                        val left = it.position.length - it.position.now(playing = true)
                        wait = (left + 500).coerceIn(1_000, PLAYING_MS)
                    }
            } catch (_: AuthException) {
                status.value = Status.SIGN_IN
                playback.value = null
                listedAt = 0
                podcastsAt = 0
                wait = 1_500
            } catch (e: Busy) {
                wait = e.seconds * 1_000
            } catch (_: MusicProblem) {
                status.value = Status.OFFLINE
            } catch (_: IOException) {
                status.value = Status.OFFLINE
            }
            if (withTimeoutOrNull(wait) { changed.receive() } != null) delay(SETTLE_MS)
        }
    }

    private suspend fun readPlayback(): Playback? {
        val o = request("GET", "me/player", "additional_types" to "track,episode")
        val item = o.obj("item") ?: return null
        val song = music(item) ?: return null
        return Playback(
            song = song,
            playing = o.flag("is_playing"),
            position =
                Position(
                    o.num("progress_ms")?.toLong() ?: 0,
                    item.num("duration_ms")?.toLong() ?: 0,
                ),
            speaker = o.obj("device")?.let(::speaker),
            shuffled = o.flag("shuffle_state").takeUnless { isEpisode(song.uri) },
        )
    }

    /** Speakers that refuse requests are left out. */
    private fun speaker(o: JsonObject): Speaker? {
        if (o.flag("is_restricted")) return null
        val name = o.str("name") ?: return null
        val level = o.num("volume_percent")?.toInt()?.takeIf { o.str("supports_volume") != "false" }
        val max = maxVolumes.entries.toList().named(name) { it.key }?.value
        val scale = max?.let(::VolumeScale) ?: VolumeScale()
        return Speaker(o.str("id") ?: return null, name, level?.let(scale::percent), scale)
    }

    private suspend fun readPlaylists() =
        request("GET", "me/playlists", "limit" to "50").objects("items").mapNotNull(::music)

    /** A sign-in from before these permissions were asked for is refused, and leaves them empty. */
    private suspend fun refreshHistory() {
        try {
            recent.value =
                recent(
                    request("GET", "me/player/recently-played", "limit" to "50"),
                    playlists.value,
                )
            topArtists.value =
                request(
                        "GET",
                        "me/top/artists",
                        "time_range" to "short_term",
                        "limit" to "$HISTORY",
                    )
                    .objects("items")
                    .mapNotNull(::music)
        } catch (_: MusicProblem) {}
    }

    private suspend fun refreshPodcasts() {
        try {
            podcasts.value =
                request("GET", "me/shows", "limit" to "$HISTORY")
                    .objects("items")
                    .mapNotNull { it.obj("show") }
                    .mapNotNull { show ->
                        val id = show.str("id") ?: return@mapNotNull null
                        episode(show, request("GET", "shows/$id/episodes", "limit" to "10"))
                    }
                    .sortedByDescending { (released, _) -> released }
                    .map { (_, episode) -> episode }
        } catch (_: MusicProblem) {}
    }

    override suspend fun refreshSpeakers() {
        speakers.value =
            request("GET", "me/player/devices").objects("devices").mapNotNull(::speaker)
    }

    override suspend fun search(words: String, kind: MusicKind): List<Music> {
        val type = if (kind == MusicKind.SONG) "track" else kind.name.lowercase()
        return request("GET", "search", "q" to words, "type" to type, "limit" to "5")
            .obj("${type}s")
            ?.objects("items")
            .orEmpty()
            .mapNotNull(::music)
    }

    override suspend fun play(music: Music, on: Speaker?, shuffle: Boolean?) {
        val speaker = on ?: target()
        val reached = if (isEpisode(music.uri)) reached(music) else 0
        val body = buildJsonObject {
            if (reached > 0) put("position_ms", reached)
            if (music.album != null) {
                // Goes on with the rest of the album.
                put("context_uri", music.album)
                putJsonObject("offset") { put("uri", music.uri) }
            } else if (":track:" in music.uri || isEpisode(music.uri))
                putJsonArray("uris") { add(music.uri) }
            else put("context_uri", music.uri)
        }
        val shuffled = if (isEpisode(music.uri)) null else shuffle ?: (":album:" !in music.uri)
        // Shuffle decides which song comes first, so it is set before playing. A speaker that isn't
        // active may refuse it until it plays.
        val ready = shuffled == null || trySetShuffled(shuffled, speaker)
        command("PUT", "play", speaker, body)
        chosen = speaker.id
        if (!ready) {
            delay(SETTLE_MS)
            trySetShuffled(shuffled, speaker)
        }
    }

    /** Whether [speaker] accepted it. */
    private suspend fun trySetShuffled(on: Boolean, speaker: Speaker): Boolean =
        try {
            shuffle(on, speaker)
            true
        } catch (_: MusicProblem) {
            false
        }

    private suspend fun shuffle(on: Boolean, speaker: Speaker? = null) =
        command("PUT", "shuffle", speaker, null, "state" to "$on")

    override suspend fun setShuffled(on: Boolean) {
        shuffle(on)
        show { it.copy(shuffled = on) }
    }

    /** How far into an episode the person is, in milliseconds. */
    private suspend fun reached(episode: Music): Long =
        try {
            request("GET", "episodes/${episode.uri.substringAfterLast(':')}")
                .obj("resume_point")
                ?.takeIf { !it.flag("fully_played") }
                ?.num("resume_position_ms")
                ?.toLong() ?: 0
        } catch (_: MusicProblem) {
            0
        }

    override suspend fun resume(on: Speaker?) {
        if (on != null) chosen = on.id
        if (on != null && playback.value != null) transfer(on, play = true)
        else setPlaying(true) { command("PUT", "play", on ?: target()) }
        show { it.copy(playing = true) }
    }

    override suspend fun pause() {
        setPlaying(false) { command("PUT", "pause") }
        show { it.copy(playing = false) }
    }

    /** Spotify refuses to play what is already playing, and to pause what is already paused. */
    private suspend fun setPlaying(playing: Boolean, change: suspend () -> Unit) {
        try {
            change()
        } catch (e: MusicProblem) {
            if (readPlayback()?.playing != playing) throw e
        }
    }

    override suspend fun next() = command("POST", "next")

    override suspend fun previous() = command("POST", "previous")

    override suspend fun setVolume(percent: Int) {
        val speaker = target()
        if (speaker.volume == null)
            throw MusicProblem("${speaker.name}’s volume can’t be changed here")
        val level = speaker.scale.level(percent)
        command("PUT", "volume", speaker, null, "volume_percent" to "$level")
        show { it.copy(speaker = it.speaker?.copy(volume = speaker.scale.percent(level))) }
    }

    override suspend fun moveTo(speaker: Speaker) {
        chosen = speaker.id
        if (playback.value != null) transfer(speaker)
    }

    /** Without [play], music that is paused stays paused. */
    private suspend fun transfer(speaker: Speaker, play: Boolean = false) {
        request(
            "PUT",
            "me/player",
            body =
                buildJsonObject {
                    putJsonArray("device_ids") { add(speaker.id) }
                    if (play) put("play", true)
                },
        )
        show { it.copy(speaker = speaker) }
        changed.trySend(Unit)
    }

    override suspend fun image(url: String): ByteArray? = http.picture(url)

    private suspend fun target(): Speaker {
        speaker?.let {
            return it
        }
        refreshSpeakers()
        return speaker
            ?: throw MusicProblem(
                if (speakers.value.isEmpty()) NO_SPEAKER else "Choose a speaker first",
            )
    }

    private fun show(change: (Playback) -> Playback) = playback.update { old ->
        old?.let { change(it.copy(position = it.position.renewed(it.playing))) }
    }

    private suspend fun command(
        method: String,
        path: String,
        speaker: Speaker? = null,
        body: JsonObject? = null,
        vararg query: Pair<String, String>,
    ) {
        val on = listOfNotNull(speaker?.let { "device_id" to it.id })
        request(method, "me/player/$path", *query, *on.toTypedArray(), body = body)
        changed.trySend(Unit)
    }

    private suspend fun request(
        method: String,
        path: String,
        vararg query: Pair<String, String>,
        body: JsonObject? = null,
    ): JsonObject {
        val access = session.access()
        val url = base.toHttpUrl().newBuilder().addPathSegments("v1/$path").query(*query).build()
        val request =
            Request.Builder()
                .url(url)
                .header("Authorization", "Bearer $access")
                .method(method, if (method == "GET") null else (body ?: emptyObject).toBody())
                .build()
        return withContext(Dispatchers.IO) {
            http.newCall(request).execute().use { response ->
                val text = response.body?.string().orEmpty()
                val answer = runCatching { parseObject(text) }.getOrDefault(emptyObject)
                when {
                    response.isSuccessful -> answer
                    response.code == 429 ->
                        throw Busy(response.header("Retry-After")?.toLongOrNull() ?: 30)
                    else -> throw problem(response.code, answer.obj("error"))
                }
            }
        }
    }

    /** Spotify asks to wait before the next request. */
    private class Busy(val seconds: Long) : IOException("Spotify is busy. Try again in a while")

    companion object {
        private const val PLAYING_MS = 5_000L
        private const val IDLE_MS = 20_000L
        private const val LISTS_MS = 5 * 60_000L

        private const val PODCASTS_MS = 60 * 60_000L

        /** How many recent albums, top artists and podcasts to offer. */
        private const val HISTORY = 12

        /** How long Spotify takes to report what a request changed. */
        private const val SETTLE_MS = 600L
        private const val NO_SPEAKER =
            "Spotify lists no speakers. Play something once on the speaker from the Spotify app"

        private fun problem(code: Int, error: JsonObject?) =
            MusicProblem(
                when {
                    error?.str("reason") == "PREMIUM_REQUIRED" -> "This needs Spotify Premium"
                    error?.str("reason") == "NO_ACTIVE_DEVICE" || code == 404 -> NO_SPEAKER
                    code == 401 -> "Spotify needs signing in again"
                    code == 403 -> "Spotify doesn’t allow that right now"
                    else -> "Spotify returned $code"
                },
            )

        private fun art(o: JsonObject?) = o?.objects("images")?.firstOrNull()?.str("url")

        fun music(o: JsonObject): Music? {
            val album = o.obj("album")
            val show = o.obj("show")
            return Music(
                uri = o.str("uri") ?: return null,
                title = o.str("name") ?: return null,
                by =
                    o.objects("artists")
                        .mapNotNull { it.str("name") }
                        .joinToString(", ")
                        .ifEmpty {
                            show?.str("name") ?: o.obj("owner")?.str("display_name").orEmpty()
                        },
                art = art(o) ?: art(album) ?: art(show),
                album = album?.str("uri"),
            )
        }

        /**
         * The playlists and albums that the songs of a history were played from. Spotify names a
         * playlist only by its address, so one that isn't in [playlists] counts as the song's
         * album.
         */
        fun recent(o: JsonObject, playlists: List<Music>): List<Music> =
            o.objects("items")
                .mapNotNull { played ->
                    val from = played.obj("context")?.str("uri")
                    playlists.find { it.uri == from }
                        ?: played.obj("track")?.obj("album")?.let(::music)
                }
                .distinctBy { it.uri }
                .take(HISTORY)

        private fun isEpisode(uri: String) = ":episode:" in uri

        /** The latest unfinished one of a podcast's [episodes], after its release date. */
        fun episode(show: JsonObject, episodes: JsonObject): Pair<String, Music>? {
            val latest =
                episodes.objects("items").firstOrNull {
                    it.obj("resume_point")?.flag("fully_played") != true
                } ?: return null
            val episode = music(latest) ?: return null
            return latest.str("release_date").orEmpty() to
                episode.copy(by = show.str("name").orEmpty(), art = episode.art ?: art(show))
        }
    }
}
