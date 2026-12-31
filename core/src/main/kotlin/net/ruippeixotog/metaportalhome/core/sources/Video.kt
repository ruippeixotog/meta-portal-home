package net.ruippeixotog.metaportalhome.core.sources

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update

/** A video, by its [id] on YouTube. */
data class Video(
    val id: String,
    val title: String,
    /** The name of its channel. */
    val by: String,
    val art: String? = null,
    /** Whether it is being broadcast now. */
    val live: Boolean = false,
)

/**
 * What a screen is showing. [position] is null when it isn't known, as in a live broadcast, and
 * [art] is for its [VideoScreen.image].
 */
data class Showing(
    val title: String,
    val by: String?,
    val playing: Boolean,
    val position: Position? = null,
    val art: String? = null,
)

/**
 * How a screen is. [now] is null unless it shows a YouTube video. [volume] is a percentage on its
 * [scale], and null when it can't be changed.
 */
data class ScreenState(
    val name: String,
    val reachable: Boolean,
    val now: Showing? = null,
    val volume: Int? = null,
    val scale: VolumeScale = VolumeScale(),
)

/** A request for a video that failed, with a [message] fit to show on screen. */
class VideoProblem(message: String) : Exception(message)

/** Something that can show videos. Requests throw a [VideoProblem]. */
interface VideoScreen {
    val id: String

    /** Gives the present state at once, and then every change. */
    val state: Flow<ScreenState>

    suspend fun play(video: Video)

    suspend fun resume()

    suspend fun pause()

    /** Ends the video. */
    suspend fun stop()

    /** Moves to a [time] of the video, in milliseconds. */
    suspend fun seek(time: Long)

    /** Sets a percentage on the [ScreenState.scale]. */
    suspend fun setVolume(percent: Int)

    /** A picture of what it is showing, by its [Showing.art]. */
    suspend fun image(art: String): ByteArray?
}

interface VideoFinder {
    /** The best matches for some [words]. Throws a [VideoProblem]. */
    suspend fun search(words: String): List<Video>

    /** A video's picture, by its [Video.art]. */
    suspend fun image(url: String): ByteArray?
}

/** Finds videos, and plays them on [screens], which are made when they are first needed. */
class Videos(finder: VideoFinder, screens: Lazy<List<VideoScreen>>) :
    Source, VideoFinder by finder {
    val screens: List<VideoScreen> by screens

    /** The videos started from here, the latest first. They are kept only in memory. */
    val recent = MutableStateFlow<List<Video>>(emptyList())

    /** The video that a screen was asked for and hasn't started yet. */
    val starting = MutableStateFlow<Video?>(null)

    /** Every screen as it is now. */
    val states: Flow<Map<VideoScreen, ScreenState>> by lazy {
        if (this.screens.isEmpty()) flowOf(emptyMap())
        else combine(this.screens.map { s -> s.state.map { s to it } }) { it.toMap() }
    }

    /** The screen used last, or null for the first one. */
    val chosen = MutableStateFlow<VideoScreen?>(null)

    /** Where videos play when nobody says where, or null without any screens. */
    val screen: VideoScreen?
        get() = chosen.value ?: screens.firstOrNull()

    /** Plays a video [on] a screen, and gives that screen. */
    suspend fun play(video: Video, on: VideoScreen? = screen): VideoScreen {
        val target = on ?: throw VideoProblem(NO_SCREEN)
        starting.value = video
        try {
            target.play(video)
        } finally {
            starting.value = null
        }
        chosen.value = target
        recent.update { old -> (listOf(video) + old).distinctBy { it.id }.take(RECENT) }
        return target
    }

    /** The only screen that is playing a video, or else that has one paused, or else [screen]. */
    fun active(states: Map<VideoScreen, ScreenState>): VideoScreen? {
        val showing = states.filterValues { it.now != null }
        val playing = showing.filterValues { it.now?.playing == true }
        return playing.ifEmpty { showing }.keys.singleOrNull() ?: screen
    }

    companion object {
        const val NO_SCREEN = "No TV set up. Add one to the layout"
        private const val RECENT = 12
    }
}
