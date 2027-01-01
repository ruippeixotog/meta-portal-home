package net.ruippeixotog.metaportalhome.core

import java.util.concurrent.CopyOnWriteArrayList
import kotlin.test.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import kotlinx.serialization.json.*
import net.ruippeixotog.metaportalhome.core.sources.*
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest

private val devices =
    """{"devices":[{"id":"L","name":"Living room","volume_percent":40,"supports_volume":true,"is_restricted":false},
        {"id":"K","name":"Kitchen speaker","volume_percent":null,"supports_volume":false},
        {"id":"X","name":"Car","is_restricted":true},{"id":null,"name":"Nameless"}]}"""
private val playing =
    """{"is_playing":true,"shuffle_state":true,"progress_ms":1000,"device":{"id":"L","name":"Living room","volume_percent":40},
        "item":{"uri":"spotify:track:1","name":"One","duration_ms":200000,"artists":[{"name":"A"},{"name":"B"}],
        "album":{"uri":"spotify:album:9","images":[{"url":"http://art/1"}]}}}"""

/** Runs [block] with a source that reads from a server answering like Spotify's. */
internal fun spotify(
    now: String? = playing,
    speaker: String? = null,
    maxVolumes: Map<String, Int> = emptyMap(),
    answer: (RecordedRequest) -> MockResponse? = { null },
    block: suspend (Spotify, List<String>, MemoryStore) -> Unit,
) = runBlocking {
    val seen = CopyOnWriteArrayList<String>()
    val server = MockWebServer()
    server.dispatcher =
        object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val path = request.path!!.removePrefix("/v1/")
                if (request.method != "GET" || path.startsWith("search"))
                    seen += "${request.method} $path ${request.body.readUtf8()}".trim()
                answer(request)?.let {
                    return it
                }
                return MockResponse()
                    .setBody(
                        when {
                            path.startsWith("me/player/devices") -> devices
                            path.startsWith("me/player?") && request.method == "GET" ->
                                now ?: return MockResponse().setResponseCode(204)
                            path.startsWith("me/playlists") ->
                                """{"items":[null,{"uri":"spotify:playlist:d","name":"Dinner","owner":{"display_name":"Me"}}]}"""
                            path.startsWith("me/player/recently-played") ->
                                """{"items":[{"context":{"uri":"spotify:album:9"},"track":$recentSong},{"context":null,"track":$recentSong},
                                    {"context":{"uri":"spotify:playlist:d"},"track":$recentSong},{"context":{"uri":"spotify:playlist:unknown"},"track":$recentSong}]}"""
                            path.startsWith("me/shows") ->
                                """{"items":[{"show":{"id":"a","name":"Weekly","images":[{"url":"http://art/a"}]}},
                                    {"show":{"id":"b","name":"Daily"}},{"show":{"id":"c","name":"Finished"}}]}"""
                            path.startsWith("shows/a/") ->
                                """{"items":[{"uri":"spotify:episode:a2","name":"A2","release_date":"2026-12-10","resume_point":{"fully_played":true}},
                                    {"uri":"spotify:episode:a1","name":"A1","release_date":"2026-12-03","resume_point":{"fully_played":false}}]}"""
                            path.startsWith("shows/b/") ->
                                """{"items":[null,{"uri":"spotify:episode:b1","name":"B1","release_date":"2026-12-22"}]}"""
                            path.startsWith("shows/c/") ->
                                """{"items":[{"uri":"spotify:episode:c1","name":"C1","resume_point":{"fully_played":true}}]}"""
                            path.startsWith("episodes/a1") ->
                                """{"resume_point":{"fully_played":false,"resume_position_ms":90000}}"""
                            path.startsWith("me/top/artists") ->
                                """{"items":[{"uri":"spotify:artist:1","name":"RAYE","images":[{"url":"http://art/2"}]}]}"""
                            path.startsWith("search") ->
                                """{"tracks":{"items":[{"uri":"spotify:track:2","name":"Two","artists":[{"name":"C"}],"album":{"uri":"spotify:album:8"}}]},
                                    "playlists":{"items":[null,{"uri":"spotify:playlist:s","name":"Jazz"}]}}"""
                            else -> ""
                        },
                    )
            }
        }
    server.start()
    val store = MemoryStore()
    store.put("k", Token("r", "a", Long.MAX_VALUE))
    val http = OkHttpClient()
    val source =
        Spotify(
            http,
            Session(http, OAuthService.spotify("id"), "k", store),
            speaker,
            maxVolumes,
            server.url("/").toString(),
        )
    val job = launch(Dispatchers.Default) { source.run() }
    try {
        withTimeout(8_000) { block(source, seen, store) }
    } finally {
        job.cancelAndJoin()
        server.shutdown()
    }
}

private const val recentSong =
    """{"uri":"spotify:track:1","name":"One","album":{"uri":"spotify:album:9","name":"Nine","artists":[{"name":"A"}],"images":[{"url":"http://art/1"}]}}"""

class SpotifyTest {
    @Test
    fun `offers unfinished episodes, and plays from where they were left`() =
        spotify { source, seen, _ ->
            val podcasts = source.podcasts.first { it.isNotEmpty() }
            assertEquals(
                listOf("B1" to "Daily", "A1" to "Weekly"),
                podcasts.map { it.title to it.by },
            )
            assertEquals("http://art/a", podcasts[1].art)
            source.play(podcasts[1])
            assertContains(
                seen.last(),
                """{"position_ms":90000,"uris":["spotify:episode:a1"]}""",
            )
            source.play(podcasts[0])
            assertContains(seen.last(), """{"uris":["spotify:episode:b1"]}""")
            assertTrue(seen.none { "shuffle" in it })
        }

    @Test
    fun `offers what was played last, and the top artists`() {
        spotify { source, seen, _ ->
            source.status.first { it == Status.ONLINE }
            val recent = source.recent.first { it.isNotEmpty() }
            assertEquals(listOf("Nine", "Dinner"), recent.map { it.title })
            assertEquals("A" to "http://art/1", recent[0].by to recent[0].art)
            assertEquals(
                listOf("RAYE"),
                source.topArtists.first { it.isNotEmpty() }.map { it.title },
            )
            source.play(recent[0])
            assertContains(seen.last(), """{"context_uri":"spotify:album:9"}""")
        }
        // A sign-in from before the permission was asked for.
        val refuse = { r: RecordedRequest ->
            if ("recently-played" in r.path!!) MockResponse().setResponseCode(403) else null
        }
        spotify(answer = refuse) { source, _, _ ->
            source.status.first { it == Status.ONLINE }
            assertTrue(source.recent.value.isEmpty())
            assertEquals(listOf("Dinner"), source.playlists.value.map { it.title })
        }
    }

    @Test
    fun `reads what is playing, the speakers and the playlists`() = spotify { source, _, _ ->
        source.status.first { it == Status.ONLINE }
        val now = source.playback.value!!
        assertEquals("One", now.song.title)
        assertEquals("A, B", now.song.by)
        assertEquals("http://art/1", now.song.art)
        assertEquals(40, now.speaker?.volume)
        assertEquals(4000, Position(1000, 200_000, at = 0).now(true, 3000))
        assertEquals(1000, Position(1000, 200_000, at = 0).now(false, 3000))
        assertEquals(200_000, now.position.now(true, Long.MAX_VALUE / 2))
        assertEquals(
            listOf("Living room" to 40, "Kitchen speaker" to null),
            source.speakers.value.map { it.name to it.volume },
        )
        assertEquals(listOf("Dinner"), source.playlists.value.map { it.title })
    }

    private suspend fun Spotify.speaker(name: String) =
        speakers.first { it.isNotEmpty() }.first { it.name == name }

    @Test
    fun `plays on a given speaker, and stays with it`() =
        spotify(now = null) { source, seen, _ ->
            source.status.first { it == Status.ONLINE }
            val song = source.search("two", MusicKind.SONG).single()
            assertEquals("Two" to "C", song.title to song.by)
            source.play(song, source.speaker("Kitchen speaker"))
            assertEquals(
                """PUT me/player/play?device_id=K {"context_uri":"spotify:album:8","offset":{"uri":"spotify:track:2"}}""",
                seen.last(),
            )
            assertEquals("Kitchen speaker", source.speaker?.name)
            source.play(source.playlists.value.single())
            assertEquals(
                """PUT me/player/play?device_id=K {"context_uri":"spotify:playlist:d"}""",
                seen.last(),
            )
        }

    @Test
    fun `shuffles everything but albums`() = spotify { source, seen, _ ->
        source.status.first { it == Status.ONLINE }
        for ((uri, shuffled) in
            listOf(
                "playlist:d" to true,
                "artist:1" to true,
                "track:2" to true,
                "album:8" to false,
            )) {
            source.play(Music("spotify:$uri", "A", ""))
            val (shuffle, play) = seen.takeLast(2)
            assertEquals("PUT me/player/shuffle?state=$shuffled&device_id=L {}", shuffle)
            assertContains(play, "me/player/play")
        }
    }

    @Test
    fun `shows and changes shuffle, except for episodes`() {
        spotify { source, seen, _ ->
            assertEquals(true, source.playback.first { it != null }?.shuffled)
            source.setShuffled(false)
            assertEquals("PUT me/player/shuffle?state=false {}", seen.single())
            assertEquals(false, source.playback.value?.shuffled)
        }
        spotify(now = playing.replace("spotify:track:1", "spotify:episode:1")) { source, _, _ ->
            assertNull(source.playback.first { it != null }?.shuffled)
        }
    }

    @Test
    fun `shuffles after playing on a speaker that refuses it before`() {
        var active = false
        val refuse = { r: RecordedRequest ->
            if ("player/play?" in r.path!!) active = true
            if ("shuffle" in r.path!! && !active) MockResponse().setResponseCode(404) else null
        }
        spotify(answer = refuse) { source, seen, _ ->
            source.status.first { it == Status.ONLINE }
            source.play(Music("spotify:playlist:d", "A", ""))
            assertEquals(
                listOf("shuffle", "play", "shuffle"),
                seen.map { it.substringAfter("player/").substringBefore("?") },
            )
        }
    }

    @Test
    fun `pauses, sets the volume and moves`() = spotify { source, seen, _ ->
        source.status.first { it == Status.ONLINE }
        source.pause()
        source.setVolume(120)
        source.moveTo(source.speaker("Kitchen speaker"))
        assertEquals(
            listOf(
                "PUT me/player/pause {}",
                "PUT me/player/volume?volume_percent=100&device_id=L {}",
                """PUT me/player {"device_ids":["K"]}""",
            ),
            seen,
        )
    }

    @Test
    fun `keeps a speaker's volume within its limit`() =
        spotify(maxVolumes = mapOf("living room" to 20)) { source, seen, _ ->
            source.status.first { it == Status.ONLINE }
            assertEquals(100, source.speaker?.volume)
            assertEquals(100, source.speaker("Living room").volume)
            for ((asked, sent, shown) in
                listOf(Triple(50, 10, 50), Triple(52, 10, 50), Triple(120, 20, 100))) {
                source.setVolume(asked)
                assertEquals(
                    "PUT me/player/volume?volume_percent=$sent&device_id=L {}",
                    seen.last(),
                )
                assertEquals(shown, source.speaker?.volume)
            }
        }

    @Test
    fun `steps through every volume level of a speaker`() {
        for (max in 1..100) {
            val scale = VolumeScale(max)
            for (level in 0..max) {
                val percent = scale.percent(level)
                assertEquals(level, scale.level(percent))
                assertEquals(minOf(level + 1, max), scale.level(scale.step(percent, 1)))
                assertEquals(maxOf(level - 1, 0), scale.level(scale.step(percent, -1)))
            }
        }
    }

    @Test
    fun `volume limits must be from 1 to 100`() {
        for (max in listOf(0, 101)) {
            assertFailsWith<ConfigException> {
                ConfigParser.parse(
                    "sources: {m: {type: spotify, client_id: x, max_volume: {A: $max}}}\npages: [{title: A, widgets: []}]",
                )
            }
        }
    }

    @Test
    fun `accepts being told to play what is playing`() {
        val refuse = { r: RecordedRequest ->
            if (r.method == "GET") null
            else MockResponse().setResponseCode(403).setBody("""{"error":{"status":403}}""")
        }
        spotify(answer = refuse) { source, _, _ ->
            source.status.first { it == Status.ONLINE }
            source.resume()
            assertFailsWith<MusicProblem> { source.pause() }
        }
    }

    @Test
    fun `explains what Spotify refuses`() {
        fun refusal(code: Int, reason: String): String {
            var message = ""
            val refuse = { r: RecordedRequest ->
                if (r.method == "GET") null
                else
                    MockResponse()
                        .setResponseCode(code)
                        .setBody("""{"error":{"status":$code,"reason":"$reason"}}""")
            }
            spotify(answer = refuse) { source, _, _ ->
                source.status.first { it == Status.ONLINE }
                message = assertFailsWith<MusicProblem> { source.next() }.message.orEmpty()
            }
            return message
        }
        assertContains(refusal(403, "PREMIUM_REQUIRED"), "Premium")
        assertContains(refusal(404, "NO_ACTIVE_DEVICE"), "no speakers")
    }

    @Test
    fun `starts on the layout's speaker, and asks when there are several`() {
        spotify(now = null, speaker = "living room") { source, seen, _ ->
            source.status.first { it == Status.ONLINE }
            source.play(Music("spotify:artist:1", "A", ""))
            assertContains(seen.last(), "device_id=L")
        }
        spotify(now = null) { source, _, _ ->
            source.status.first { it == Status.ONLINE }
            assertFailsWith<MusicProblem> { source.resume() }
        }
    }

    @Test
    fun `asks for a sign-in, and carries on after it`() = spotify { source, _, store ->
        store.put("k", null)
        source.status.first { it == Status.ONLINE || it == Status.SIGN_IN }
        source.status.first { it == Status.SIGN_IN || store.get("k") == null }
        store.put("k", Token("r", "a", Long.MAX_VALUE))
        source.status.first { it == Status.ONLINE }
        assertEquals("One", source.playback.first { it != null }?.song?.title)
    }

    @Test
    fun `finds names without accents or case`() {
        val names = listOf("Sala de Estar", "Cozinha", "Quarto São João", "Quarto")
        fun find(words: String) = names.named(words) { it }
        assertEquals("Cozinha", find("cozinha"))
        assertEquals("Quarto São João", find("sao joao"))
        assertEquals("Quarto", find("quarto"))
        assertEquals("Sala de Estar", find("Sala"))
        assertNull(find("garagem"))
        assertNull(find(" "))
    }

    @Test
    fun `a phone signs in through the page that passes it on`() = runBlocking {
        val server = MockWebServer()
        server.enqueue(
            MockResponse()
                .setBody("""{"access_token":"a","refresh_token":"r","expires_in":3600}"""),
        )
        server.start()
        val http = OkHttpClient.Builder().followRedirects(false).build()
        val service =
            OAuthService.spotify("id", "https://example.org/sign-in.html")
                .copy(tokenUrl = server.url("/token").toString())
        val redirect = "redirect_uri=https%3A%2F%2Fexample.org%2Fsign-in.html"
        val device = "http://127.0.0.1:48198"
        val token =
            OAuthLogin(http, service, 48198, java.net.InetAddress.getByName("127.0.0.1")).run { url
                ->
                launch(Dispatchers.IO) {
                    fun visit(address: String) =
                        http.newCall(okhttp3.Request.Builder().url(address).build()).execute().use {
                            it.code to it.header("Location")
                        }
                    assertEquals(404, visit("$device/other").first)
                    val (status, location) = visit(url)
                    assertEquals(302, status)
                    assertContains(location!!, redirect)
                    val state = Regex("state=([^&]+)").find(location)!!.groupValues[1]
                    assertTrue(
                        java.net.URLDecoder.decode(state, "UTF-8").startsWith("127.0.0.1:48198~"),
                    )
                    assertEquals(200, visit("$device/callback?code=good&state=$state").first)
                }
            }
        assertEquals("r", token.refresh)
        assertContains(server.takeRequest().body.readUtf8(), redirect)
        server.shutdown()
    }

    @Test
    fun `the phone page must be secure`() {
        assertFailsWith<ConfigException> {
            ConfigParser.parse(
                "sources: {m: {type: spotify, client_id: x, phone_page: 'http://a.b/c'}}\npages: [{title: A, widgets: []}]",
            )
        }
    }
}
