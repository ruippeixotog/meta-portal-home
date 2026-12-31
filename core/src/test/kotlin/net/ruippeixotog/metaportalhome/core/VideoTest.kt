package net.ruippeixotog.metaportalhome.core

import java.io.IOException
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import net.ruippeixotog.metaportalhome.core.sources.CastScreen
import net.ruippeixotog.metaportalhome.core.sources.DemoHome
import net.ruippeixotog.metaportalhome.core.sources.DemoScreen
import net.ruippeixotog.metaportalhome.core.sources.DemoVideos
import net.ruippeixotog.metaportalhome.core.sources.Entity
import net.ruippeixotog.metaportalhome.core.sources.HomeSource
import net.ruippeixotog.metaportalhome.core.sources.Position
import net.ruippeixotog.metaportalhome.core.sources.ScreenState
import net.ruippeixotog.metaportalhome.core.sources.Showing
import net.ruippeixotog.metaportalhome.core.sources.Video
import net.ruippeixotog.metaportalhome.core.sources.VideoProblem
import net.ruippeixotog.metaportalhome.core.sources.Videos
import net.ruippeixotog.metaportalhome.core.sources.VolumeScale
import net.ruippeixotog.metaportalhome.core.sources.YouTube
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest

private fun result(id: String, title: String, broadcast: String = "none") =
    """{"id":{"kind":"youtube#video","videoId":"$id"},"snippet":{"title":"$title","channelTitle":"Q&amp;A",
    "liveBroadcastContent":"$broadcast","thumbnails":{"default":{"url":"http://art/s"},"medium":{"url":"http://art/$id"}}}}"""

class YouTubeTest {
    private fun search(answer: MockResponse): Pair<Result<List<Video>>, RecordedRequest> {
        val server = MockWebServer()
        server.enqueue(answer)
        server.start()
        try {
            val youtube = YouTube(OkHttpClient(), "secret", server.url("/").toString())
            return runBlocking { runCatching { youtube.search("bread & butter") } } to
                server.takeRequest()
        } finally {
            server.shutdown()
        }
    }

    @Test
    fun `finds videos that can be watched now`() {
        val items =
            listOf(
                result("a", "Tom &amp; Jerry&#39;s &quot;best&quot; &amp;lt;3"),
                result("b", "Soon", "upcoming"),
                result("c", "Harbour", "live"),
                """{"id":{"kind":"youtube#channel"},"snippet":{"title":"A channel"}}""",
            )
        val (found, request) = search(MockResponse().setBody("""{"items":$items}"""))
        assertEquals(
            listOf(
                Video("a", "Tom & Jerry's \"best\" &lt;3", "Q&A", "http://art/a"),
                Video("c", "Harbour", "Q&A", "http://art/c", live = true),
            ),
            found.getOrThrow(),
        )
        assertEquals("bread & butter", request.requestUrl!!.queryParameter("q"))
        assertEquals("video", request.requestUrl!!.queryParameter("type"))
        assertEquals("secret", request.getHeader("X-Goog-Api-Key"))
        assertFalse("secret" in request.path!!)
    }

    @Test
    fun `says why a search is refused`() {
        fun problem(code: Int, reason: String): String? {
            val body = """{"error":{"code":$code,"errors":[{"reason":"$reason"}]}}"""
            val answer = MockResponse().setResponseCode(code).setBody(body)
            return assertFailsWith<VideoProblem> { search(answer).first.getOrThrow() }.message
        }
        assertEquals("YouTube allows no more searches today", problem(403, "quotaExceeded"))
        assertEquals(
            "The YouTube Data API isn’t turned on for the layout’s key",
            problem(403, "accessNotConfigured"),
        )
        assertEquals("YouTube refused the layout’s key", problem(400, "badRequest"))
        assertEquals("YouTube returned 500", problem(500, "backendError"))
    }
}

class CastScreenTest {
    /** A home with one TV, which notes what it is asked to do. */
    private class Home(state: String, attributes: String = "{}", val broken: Boolean = false) :
        HomeSource by DemoHome(ConfigParser.parse("pages: [{title: Home, widgets: []}]")) {
        val calls = mutableListOf<String>()
        override val states =
            MutableStateFlow(
                mapOf(TV to Entity(TV, state, parseObject(attributes))),
            )

        override suspend fun call(
            domain: String,
            service: String,
            entity: String,
            data: Map<String, JsonElement>,
        ) {
            if (broken) throw IOException("Not connected")
            calls += "$domain.$service $entity ${JsonObject(data)}"
        }
    }

    private fun state(home: Home, id: String = TV) = runBlocking {
        CastScreen(home, id).state.first()
    }

    @Test
    fun `asks the TV's own app to play a video, and controls it`() = runBlocking {
        val home = Home("off")
        val tv = CastScreen(home, TV)
        tv.play(Video("abc", "Title", "Channel"))
        tv.pause()
        tv.resume()
        tv.seek(90_500)
        tv.stop()
        tv.setVolume(35)
        assertEquals(
            listOf(
                """media_player.play_media $TV {"media_content_type":"cast","media_content_id":"{\"app_name\":\"youtube\",\"media_id\":\"abc\"}"}""",
                "media_player.media_pause $TV {}",
                "media_player.media_play $TV {}",
                """media_player.media_seek $TV {"seek_position":90.5}""",
                "media_player.media_stop $TV {}",
                """media_player.volume_set $TV {"volume_level":0.35}""",
            ),
            home.calls,
        )
    }

    @Test
    fun `shows only what the YouTube app plays`() {
        fun attributes(app: String) =
            """{"friendly_name":"TV","volume_level":0.4,"app_name":"$app","media_title":"Title","media_artist":"Channel","entity_picture":"/art"}"""
        assertEquals(
            ScreenState("TV", true, Showing("Title", "Channel", true, art = "/art"), 40),
            state(Home("playing", attributes("YouTube"))),
        )
        assertEquals(false, state(Home("paused", attributes("YouTube"))).now?.playing)
        assertNull(state(Home("idle", attributes("YouTube"))).now)
        assertNull(state(Home("playing", attributes("Films"))).now)
    }

    @Test
    fun `stays under the loudest it may go`() = runBlocking {
        val home = Home("playing", """{"volume_level":0.1}""")
        val tv = CastScreen(home, TV, VolumeScale(20))
        assertEquals(50, tv.state.first().volume)
        tv.setVolume(100)
        tv.setVolume(500)
        assertEquals(
            List(2) { """media_player.volume_set $TV {"volume_level":0.2}""" },
            home.calls,
        )
        val loud = Home("playing", """{"volume_level":0.9}""")
        assertEquals(100, CastScreen(loud, TV, VolumeScale(20)).state.first().volume)
    }

    @Test
    fun `knows how far a video is, unless it is live`() {
        fun position(length: String) =
            state(
                    Home(
                        "playing",
                        """{"app_name":"YouTube","media_position":12.5,"media_duration":$length,"media_position_updated_at":"2026-01-01T00:00:00+00:00"}""",
                    ),
                )
                .now
                ?.position
        assertEquals(Position(12_500, 634_000, 1_767_225_600_000), position("634"))
        assertNull(position("null"))
        assertNull(position("0"))
    }

    @Test
    fun `says why a TV can't play`() = runBlocking {
        val video = Video("abc", "Title", "Channel")
        suspend fun problem(home: Home, id: String = TV) =
            assertFailsWith<VideoProblem> { CastScreen(home, id).play(video) }.message
        assertEquals("Tv is unavailable", problem(Home("unavailable")))
        assertEquals("Gone is unavailable", problem(Home("off"), "media_player.gone"))
        assertEquals(
            "Tv can’t be controlled: Not connected",
            problem(Home("off", broken = true)),
        )
        assertEquals(ScreenState("Gone", false), state(Home("off"), "media_player.gone"))
    }

    private companion object {
        const val TV = "media_player.tv"
    }
}

class VideosTest {
    private val first = DemoScreen("First")
    private val second = DemoScreen("Second")
    private val videos = Videos(DemoVideos(), lazyOf(listOf(first, second)))
    private val a = Video("a", "A", "")
    private val b = Video("b", "B", "")

    @Test
    fun `plays on the screen used last`() = runBlocking {
        videos.play(a)
        assertEquals("A", first.state.value.now?.title)
        videos.play(b, second)
        videos.play(a)
        assertEquals("A", second.state.value.now?.title)
        assertEquals(listOf(a, b), videos.recent.value)
    }

    @Test
    fun `controls the screen that is playing, or else is paused`() = runBlocking {
        assertEquals(first, videos.active(videos.states.first()))
        second.play(a)
        second.pause()
        assertEquals(second, videos.active(videos.states.first()))
        first.play(b)
        assertEquals(first, videos.active(videos.states.first()))
    }

    @Test
    fun `needs a screen`() {
        val none = Videos(DemoVideos(), lazyOf(emptyList()))
        assertFailsWith<VideoProblem> { runBlocking { none.play(a) } }
        assertEquals(emptyList(), none.recent.value)
    }
}
