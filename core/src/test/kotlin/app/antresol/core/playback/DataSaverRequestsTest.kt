package app.antresol.core.playback

import app.antresol.core.api.AntresolClient
import app.antresol.core.api.ServerLanguage
import app.antresol.core.model.InputPlay
import app.antresol.core.model.PlayRequest
import app.antresol.core.model.PlaybackCaps
import app.antresol.core.model.Quality
import app.antresol.core.model.RunRequest
import app.antresol.core.ways.inputVideoApi
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * «Экономия трафика» on the wire: every request of the client that carries a video quality or a height cap
 * (`/api/play`, the core's input player, a live channel's `q`, its quality info, an addon way's run) asks for 480p
 * while the saver is on, and goes back to the saved choice when it is off, with no new client.
 */
class DataSaverRequestsTest {
    private lateinit var server: MockWebServer
    private lateinit var client: AntresolClient
    private var saver = false

    @Before
    fun setUp() {
        server = MockWebServer().apply { start() }
        client = AntresolClient(
            baseUrl = server.url("/").toString(),
            language = { ServerLanguage.EN },
            token = "t",
            dataSaver = { saver },
        )
    }

    @After
    fun tearDown() = server.shutdown()

    private fun enqueue(body: String = "") {
        server.enqueue(MockResponse().setResponseCode(200).setBody(body))
    }

    private fun json(request: RecordedRequest): JsonObject = Json.parseToJsonElement(request.body.readUtf8()).jsonObject

    private fun enqueueMediaKey() {
        val expires = java.time.Instant.now().plus(java.time.Duration.ofHours(12)).toString()
        enqueue("""{"key":"k1","expiresAt":"$expires"}""")
    }

    private val hls = """{"mode":"transcode","url":"/api/hls/s1/index.m3u8","durationMs":60000}"""

    @Test
    fun playAsksForFourEightyAndCapsWhileItIsOn() = runTest {
        saver = true
        enqueue(hls)
        client.play(5, PlayRequest(PlaybackCaps.EXOPLAYER_BASELINE, quality = Quality.ORIGINAL))
        val request = server.takeRequest()
        assertEquals("/api/play/5", request.path)
        val body = json(request)
        assertEquals("480", body["quality"]!!.jsonPrimitive.content)
        val caps = body["caps"]!!.jsonObject
        assertEquals("480", caps["maxHeight"]!!.jsonPrimitive.content)
        assertEquals("2000000", caps["maxBitrate"]!!.jsonPrimitive.content)
    }

    @Test
    fun playKeepsTheChosenQualityAndTheCapsWhileItIsOff() = runTest {
        enqueue(hls)
        client.play(5, PlayRequest(PlaybackCaps.EXOPLAYER_BASELINE, quality = Quality.P720))
        val body = json(server.takeRequest())
        assertEquals("720", body["quality"]!!.jsonPrimitive.content)
        assertFalse(body["caps"]!!.jsonObject.containsKey("maxHeight"))
        assertFalse(body["caps"]!!.jsonObject.containsKey("maxBitrate"))
    }

    @Test
    fun theSwitchNeedsNoNewClientAndTheSavedQualityComesBack() = runTest {
        // the film player's session: its own choice is "auto" (the request omits it) and it is never rewritten
        val session = VideoSession(client.videoApi(), fileId = 9, caps = PlaybackCaps.EXOPLAYER_BASELINE, quality = Quality.P1080)
        enqueue(hls)
        enqueueMediaKey()
        session.open(0)
        assertEquals("1080", json(server.takeRequest())["quality"]!!.jsonPrimitive.content)
        server.takeRequest() // the media key

        saver = true
        enqueue(hls)
        session.open(30_000)
        val saved = json(server.takeRequest())
        assertEquals("480", saved["quality"]!!.jsonPrimitive.content)
        assertEquals("480", saved["caps"]!!.jsonObject["maxHeight"]!!.jsonPrimitive.content)
        assertEquals("2000000", saved["caps"]!!.jsonObject["maxBitrate"]!!.jsonPrimitive.content)
        // what the session holds is still the choice, and the caps it holds are the device's
        assertEquals(Quality.P1080, session.quality)
        assertNull(session.caps.maxHeight)

        saver = false
        enqueue(hls)
        session.open(60_000)
        val back = json(server.takeRequest())
        assertEquals("1080", back["quality"]!!.jsonPrimitive.content)
        assertFalse(back["caps"]!!.jsonObject.containsKey("maxHeight"))
    }

    @Test
    fun anAutoSessionAsksForFourEightyToo() = runTest {
        saver = true
        val session = VideoSession(client.videoApi(), fileId = 9, caps = PlaybackCaps.EXOPLAYER_BASELINE)
        enqueue(hls)
        enqueueMediaKey()
        session.open(0)
        assertEquals("480", json(server.takeRequest())["quality"]!!.jsonPrimitive.content)
        assertEquals(Quality.AUTO, session.quality)
    }

    @Test
    fun theInputPlayerAsksForFourEightyToo() = runTest {
        saver = true
        enqueue(hls)
        enqueueMediaKey()
        val session = VideoSession(client.inputVideoApi("in-1"), 0L, PlaybackCaps.EXOPLAYER_BASELINE, quality = Quality.ORIGINAL)
        session.open(0)
        val request = server.takeRequest()
        assertEquals("/api/play/input/in-1", request.path)
        val body = json(request)
        assertEquals("480", body["quality"]!!.jsonPrimitive.content)
        assertEquals("480", body["caps"]!!.jsonObject["maxHeight"]!!.jsonPrimitive.content)
        assertEquals("2000000", body["caps"]!!.jsonObject["maxBitrate"]!!.jsonPrimitive.content)

        saver = false
        enqueue(hls)
        val ready = client.inputPlay("in-1", PlayRequest(PlaybackCaps.EXOPLAYER_BASELINE, quality = Quality.P720))
        assertTrue(ready is InputPlay.Ready)
        server.takeRequest() // the media key
        assertEquals("720", json(server.takeRequest())["quality"]!!.jsonPrimitive.content)
    }

    @Test
    fun aLiveChannelAsksForFourEightyWhateverTheQuality() = runTest {
        saver = true
        val chosen = listOf(Quality.AUTO, Quality.ORIGINAL, Quality.P1080, Quality.P720, Quality.P480)
        enqueueMediaKey()
        repeat(chosen.size + 1) { enqueue("#EXTM3U\n") }
        for (quality in chosen) {
            val url = client.openLiveChannel(4, quality)
            assertTrue("$quality: $url", url.endsWith("/api/channels/live/4/index.m3u8?q=480&mk=k1"))
        }
        // the default argument is «Авто» too
        assertTrue(client.openLiveChannel(4).endsWith("/api/channels/live/4/index.m3u8?q=480&mk=k1"))
        val paths = (0 until server.requestCount).map { server.takeRequest().path }
        assertEquals("/api/auth/media-key", paths.first())
        assertTrue(paths.drop(1).all { it == "/api/channels/live/4/index.m3u8?q=480&mk=k1" })
        assertEquals(chosen.size + 1, paths.size - 1)
    }

    @Test
    fun aLiveChannelKeepsTheQualityWhileItIsOff() = runTest {
        enqueueMediaKey()
        enqueue("#EXTM3U\n")
        enqueue("#EXTM3U\n")
        assertTrue(client.openLiveChannel(4, Quality.P720).endsWith("/api/channels/live/4/index.m3u8?q=720&mk=k1"))
        // «Авто» sends no q, as before
        assertTrue(client.openLiveChannel(4).endsWith("/api/channels/live/4/index.m3u8?mk=k1"))
    }

    @Test
    fun theQualityInfoRequestAsksAboutFourEighty() = runTest {
        saver = true
        enqueue("""{"selected":"480","applied":"480","remote":true}""")
        val info = client.liveQuality(Quality.AUTO)
        assertEquals("480", info.applied)
        val request = server.takeRequest()
        assertEquals("/api/channels/live/quality?q=480", request.path)

        saver = false
        enqueue("""{"selected":"auto","applied":"720","remote":true}""")
        client.liveQuality(Quality.AUTO)
        assertEquals("/api/channels/live/quality?q=auto", server.takeRequest().path)
    }

    @Test
    fun anAddonWayGetsTheHeightCap() = runTest {
        saver = true
        enqueue("""{"done":"ok"}""")
        client.wayRun("alpha", RunRequest(way = "watch", kind = "movie", tmdbId = 603, quick = true, maxHeight = 1080, quality = "720p"))
        var body = json(server.takeRequest())
        assertEquals("480", body["maxHeight"]!!.jsonPrimitive.content)
        // the addon's own quality name is the addon's: not rewritten
        assertEquals("720p", body["quality"]!!.jsonPrimitive.content)

        enqueue("""{"done":"ok"}""")
        client.wayRun("alpha", RunRequest(way = "watch", kind = "movie", tmdbId = 603, quick = true))
        assertEquals("480", json(server.takeRequest())["maxHeight"]!!.jsonPrimitive.content)

        enqueue("""{"done":"ok"}""")
        client.wayRun("alpha", RunRequest(way = "watch", kind = "movie", tmdbId = 603, quick = true, maxHeight = 360))
        assertEquals("360", json(server.takeRequest())["maxHeight"]!!.jsonPrimitive.content)

        saver = false
        enqueue("""{"done":"ok"}""")
        client.wayRun("alpha", RunRequest(way = "watch", kind = "movie", tmdbId = 603, quick = true))
        body = json(server.takeRequest())
        assertFalse(body.containsKey("maxHeight"))
    }

    @Test
    fun aPinnedClientFollowsTheSwitchToo() = runTest {
        val pinned = client.pinned()
        assertFalse(pinned.dataSaverOn)
        saver = true
        assertTrue(pinned.dataSaverOn)
        enqueue(hls)
        pinned.play(5, PlayRequest(PlaybackCaps.EXOPLAYER_BASELINE))
        assertEquals("480", json(server.takeRequest())["quality"]!!.jsonPrimitive.content)
    }
}
