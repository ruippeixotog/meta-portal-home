package net.ruippeixotog.metaportalhome.core.assistant

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.jsonObject
import net.ruippeixotog.metaportalhome.core.assistant.tools.Card
import net.ruippeixotog.metaportalhome.core.assistant.tools.ToolResult
import net.ruippeixotog.metaportalhome.core.assistant.tools.videoTools
import net.ruippeixotog.metaportalhome.core.parseObject
import net.ruippeixotog.metaportalhome.core.sources.DemoScreen
import net.ruippeixotog.metaportalhome.core.sources.DemoVideos
import net.ruippeixotog.metaportalhome.core.sources.Video
import net.ruippeixotog.metaportalhome.core.sources.Videos
import net.ruippeixotog.metaportalhome.core.str

class VideoToolsTest {
    private val living = DemoScreen("Living room TV")
    private val bedroom = DemoScreen("Bedroom TV")
    private val videos = Videos(DemoVideos(), lazyOf(listOf(living, bedroom)))

    private fun run(tool: String, args: String): ToolResult = runBlocking {
        videoTools(videos)
            .first { it.name == tool }
            .run(parseObject(args)) { error("Needs no approval") }
    }

    private fun error(tool: String, args: String) = run(tool, args).answer.jsonObject.str("error")

    @Test
    fun `plays the best match on the screen they name`() {
        val result = run("play_video", """{"query":"bunny","screen":"the bedroom TV"}""")
        assertEquals("Big Buck Bunny", bedroom.state.value.now?.title)
        assertNull(living.state.value.now)
        assertEquals("Bedroom TV", result.answer.jsonObject.str("screen"))
        assertEquals("Big Buck Bunny", assertIs<Card.Watching>(result.card).video.title)
    }

    @Test
    fun `controls whichever screen is playing`() {
        assertEquals(
            "Living room TV isn't showing a YouTube video",
            error("control_video", """{"action":"pause"}"""),
        )
        run("play_video", """{"query":"bunny","screen":"bedroom"}""")
        run("control_video", """{"action":"pause"}""")
        assertEquals(false, bedroom.state.value.now?.playing)
        run("control_video", """{"action":"resume"}""")
        assertEquals(true, bedroom.state.value.now?.playing)
        run("control_video", """{"action":"set_volume","volume":15}""")
        assertEquals(15, bedroom.state.value.volume)
        run("control_video", """{"action":"stop"}""")
        assertNull(bedroom.state.value.now)
    }

    @Test
    fun `moves through a video, but not through a broadcast`() {
        fun move(action: String, seconds: Int): Long? {
            run("control_video", """{"action":"$action","seconds":$seconds}""")
            return living.state.value.now?.position?.time
        }
        run("play_video", """{"query":"bunny"}""")
        run("control_video", """{"action":"pause"}""")
        assertEquals(90_000, move("seek", 90))
        assertEquals(60_000, move("skip", -30))
        assertEquals(0, move("skip", -300))
        assertEquals(634_000, move("seek", 9_000))
        runBlocking { living.play(Video("live", "Harbour", "", live = true)) }
        assertEquals(
            "This video can't be skipped through",
            error("control_video", """{"action":"skip","seconds":30}"""),
        )
    }

    @Test
    fun `an unknown screen plays nothing`() {
        assertEquals(
            "There is no screen called attic, only: Living room TV, Bedroom TV",
            error("play_video", """{"query":"bunny","screen":"attic"}"""),
        )
        assertNull(living.state.value.now)
    }

    @Test
    fun `offers nothing without a screen`() = runBlocking {
        assertTrue(videoTools(Videos(DemoVideos(), lazyOf(emptyList()))).isEmpty())
    }
}
