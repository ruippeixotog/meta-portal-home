package net.ruippeixotog.metaportalhome.core.sources

import java.text.Normalizer
import kotlin.math.roundToInt
import kotlinx.coroutines.flow.StateFlow

/** Something that can be played, by its [uri]. */
data class Music(
    val uri: String,
    val title: String,
    /** The artist, the podcast, or who made the playlist. */
    val by: String,
    val art: String? = null,
    /** The album a song is from. */
    val album: String? = null,
)

enum class MusicKind {
    SONG,
    ARTIST,
    ALBUM,
    PLAYLIST,
}

/** Turns a speaker's own volume levels, from 0 to [max], into percentages of [max] and back. */
data class VolumeScale(val max: Int = 100) {
    /** Levels above [max], set from elsewhere, count as 100%. */
    fun percent(level: Int) = (level.coerceIn(0, max) * 100f / max).roundToInt()

    fun level(percent: Int) = (percent.coerceIn(0, 100) * max / 100f).roundToInt()

    /** The percentage some [levels] above or below another. */
    fun step(percent: Int, levels: Int) = percent(level(percent) + levels)
}

/** A device that can play. [volume] is a percentage on its [scale], and null when it is fixed. */
data class Speaker(
    val id: String,
    val name: String,
    val volume: Int?,
    val scale: VolumeScale = VolumeScale(),
)

/** What is playing or paused. [position] is in milliseconds, as it was [at] a system time. */
data class Playback(
    val song: Music,
    val playing: Boolean,
    val position: Long,
    val length: Long,
    val at: Long,
    val speaker: Speaker?,
) {
    fun positionNow(now: Long = System.currentTimeMillis()) =
        (if (playing) position + now - at else position).coerceIn(0, length)
}

/** A request that failed, with a [message] fit to show on screen. */
class MusicProblem(message: String) : Exception(message)

/** Plays music on speakers of its own. Requests throw [MusicProblem]. */
interface MusicSource : Source {
    /** Null when nothing is playing or paused. */
    val playback: StateFlow<Playback?>
    val speakers: StateFlow<List<Speaker>>
    val playlists: StateFlow<List<Music>>

    /** The albums and playlists played last, the latest first. */
    val recent: StateFlow<List<Music>>

    /** The artists played most in the last weeks. */
    val topArtists: StateFlow<List<Music>>

    /** The latest unfinished episode of each podcast that is followed, the newest first. */
    val podcasts: StateFlow<List<Music>>

    /** Where music starts: the present speaker, else the last one or the layout's. */
    val speaker: Speaker?

    suspend fun refreshSpeakers()

    /** The best matches for some words. */
    suspend fun search(words: String, kind: MusicKind): List<Music>

    suspend fun play(music: Music, on: Speaker? = null)

    /** Goes on with what was playing, on another speaker if [on] is given. */
    suspend fun resume(on: Speaker? = null)

    suspend fun pause()

    suspend fun next()

    suspend fun previous()

    suspend fun setVolume(percent: Int)

    /** Moves what is playing to another speaker, or picks where to start. */
    suspend fun moveTo(speaker: Speaker)

    suspend fun image(url: String): ByteArray?
}

private fun plain(text: String) =
    Normalizer.normalize(text, Normalizer.Form.NFD)
        .replace(Regex("\\p{M}"), "")
        .lowercase()
        .replace(Regex("[^\\p{L}\\p{N}]+"), " ")
        .trim()

/** The one whose name is [words], or else the only one whose name shares all of either's words. */
fun <T> List<T>.named(words: String, name: (T) -> String): T? {
    val wanted = plain(words)
    if (wanted.isEmpty()) return null
    firstOrNull { plain(name(it)) == wanted }
        ?.let {
            return it
        }
    val parts = wanted.split(' ').toSet()
    return filter {
        val own = plain(name(it)).split(' ').toSet()
        own.containsAll(parts) || parts.containsAll(own)
    }
        .singleOrNull()
}
