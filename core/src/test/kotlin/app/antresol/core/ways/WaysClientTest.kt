package app.antresol.core.ways

import app.antresol.core.api.AntresolClient
import app.antresol.core.api.ApiException
import app.antresol.core.api.ServerLanguage
import app.antresol.core.model.CardCall
import app.antresol.core.model.InputPlay
import app.antresol.core.model.InputProgressBody
import app.antresol.core.model.PlayRequest
import app.antresol.core.model.PlaybackCaps
import app.antresol.core.model.RunRequest
import app.antresol.core.model.StepRequest
import app.antresol.core.model.WayCancelRequest
import app.antresol.core.model.WayProgressBody
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import java.util.concurrent.TimeUnit

/** The `x/app` calls and the core's input player: paths, queries, bodies and how answers are read. */
class WaysClientTest {
    private lateinit var server: MockWebServer
    private lateinit var client: AntresolClient

    @Before
    fun setUp() {
        server = MockWebServer().apply { start() }
        client = AntresolClient(server.url("/").toString(), language = { ServerLanguage.RU }, token = "tok")
    }

    @After
    fun tearDown() = server.shutdown()

    private fun enqueue(body: String = "", code: Int = 200) {
        server.enqueue(MockResponse().setResponseCode(code).setBody(body))
    }

    private fun json(request: RecordedRequest): JsonObject = Json.parseToJsonElement(request.body.readUtf8()).jsonObject

    @Test
    fun discoveryCallsKeepTheLanguageAndTheToken() = runTest {
        enqueue("""[{"id":"alpha","entry":"/e.js"}]""")
        enqueue("""{"v":1,"ways":[{"id":"w","label":"Way","kinds":["movie"]}],"search":{"label":"Find"}}""")
        assertEquals(listOf("alpha"), client.addonsWeb().map { it.id })
        val info = client.appInfo("alpha")
        assertEquals("Find", info.search?.label)
        assertEquals(listOf("movie"), info.ways.single().kinds)

        val first = server.takeRequest()
        assertEquals("GET /api/addons/web", "${first.method} ${first.path}")
        assertEquals("ru", first.getHeader("Accept-Language"))
        assertEquals("Bearer tok", first.getHeader("Authorization"))
        assertEquals("/api/addons/alpha/x/app", server.takeRequest().path)
    }

    /** The calls that may take long go through another client, which must say the same about the app as the usual one. */
    @Test
    fun slowCallsKeepTheLanguageAndTheToken() = runTest {
        enqueue("""{"title":"Source"}""")
        client.wayStep("alpha", StepRequest("watch", "movie", 603))
        val step = server.takeRequest()
        assertEquals("ru", step.getHeader("Accept-Language"))
        assertEquals("Bearer tok", step.getHeader("Authorization"))
    }

    @Test
    fun addonIdIsASegmentOfItsOwn() = runTest {
        enqueue("""{"v":1}""")
        client.appInfo("a b/c")
        assertEquals("/api/addons/a%20b%2Fc/x/app", server.takeRequest().path)
    }

    @Test
    fun searchStepRunStateAndCancelShapes() = runTest {
        enqueue("""{"titles":[]}""")
        client.waySearch("alpha", "the matrix & more")
        assertEquals("/api/addons/alpha/x/app/search?q=the%20matrix%20%26%20more", server.takeRequest().path)

        enqueue("""{"title":"Source","rows":[{"ref":"r","label":"One","final":true}]}""")
        val step = client.wayStep("alpha", StepRequest("watch", "series", 1399, season = 2, ref = "prev"))
        assertTrue(step.rows.single().isFinal)
        val stepRequest = server.takeRequest()
        assertEquals("POST", stepRequest.method)
        assertEquals("/api/addons/alpha/x/app/step", stepRequest.path)
        assertTrue(stepRequest.getHeader("Content-Type")!!.startsWith("application/json"))
        val stepBody = json(stepRequest)
        assertEquals("watch", stepBody["way"]!!.jsonPrimitive.content)
        assertEquals("series", stepBody["kind"]!!.jsonPrimitive.content)
        assertEquals("1399", stepBody["tmdbId"]!!.jsonPrimitive.content)
        assertEquals("2", stepBody["season"]!!.jsonPrimitive.content)
        assertEquals("prev", stepBody["ref"]!!.jsonPrimitive.content)
        assertFalse("an absent episode is not sent", stepBody.containsKey("episode"))

        enqueue("""{"pick":true}""")
        assertTrue(client.wayRun("alpha", RunRequest("watch", "movie", 603, quick = true, maxHeight = 1080)).pick)
        val run = server.takeRequest()
        assertEquals("/api/addons/alpha/x/app/run", run.path)
        val runBody = json(run)
        assertTrue(runBody["quick"]!!.jsonPrimitive.boolean)
        assertEquals("1080", runBody["maxHeight"]!!.jsonPrimitive.content)
        assertFalse(runBody.containsKey("ref"))
        assertFalse(runBody.containsKey("refresh"))

        enqueue("""{"ways":{"keep":{"active":true,"fraction":0.5}}}""")
        assertEquals(0.5, client.wayState("alpha", "series", 1399, season = 1).ways.getValue("keep").fraction!!, 0.0)
        assertEquals("/api/addons/alpha/x/app/state?kind=series&tmdbId=1399&season=1", server.takeRequest().path)

        enqueue("""{"done":"Cancelled"}""")
        assertEquals("Cancelled", client.wayCancel("alpha", WayCancelRequest("keep", "movie", 603)).done)
        val cancel = server.takeRequest()
        assertEquals("POST /api/addons/alpha/x/app/cancel", "${cancel.method} ${cancel.path}")
        assertEquals("keep", json(cancel)["way"]!!.jsonPrimitive.content)
    }

    @Test
    fun cardCallsSendWayAndRefOnly() = runTest {
        enqueue("""{"title":"Quality","rows":[{"ref":"c-idle:1080","label":"1080p","final":true}]}""")
        assertEquals("c-idle:1080", client.cardStep("alpha", CardCall("fetch", "c-idle")).rows.single().ref)
        enqueue("""{"done":"Download started"}""")
        assertEquals("Download started", client.cardRun("alpha", CardCall("fetch", "c-idle:1080")).done)
        enqueue("""{"ways":{"fetch":{"active":false,"libraryItemId":43}}}""")
        assertEquals(43L, client.cardState("alpha", "r&1+2#3").ways.getValue("fetch").libraryItemId)
        enqueue("""{"done":"Cancelled"}""")
        assertEquals("Cancelled", client.cardCancel("alpha", CardCall("fetch", "c-idle")).done)

        for ((path, ref) in listOf("step" to "c-idle", "run" to "c-idle:1080")) {
            val request = server.takeRequest()
            assertEquals("POST /api/addons/alpha/x/app/$path", "${request.method} ${request.path}")
            assertEquals("ru", request.getHeader("Accept-Language"))
            val body = json(request)
            assertEquals(setOf("way", "ref"), body.keys)
            assertEquals("fetch", body["way"]!!.jsonPrimitive.content)
            assertEquals(ref, body["ref"]!!.jsonPrimitive.content)
        }
        val state = server.takeRequest()
        assertEquals("GET", state.method)
        assertEquals("/api/addons/alpha/x/app/state", state.requestUrl!!.encodedPath)
        assertEquals(setOf("ref"), state.requestUrl!!.queryParameterNames)
        assertEquals("r&1+2#3", state.requestUrl!!.queryParameter("ref"))
        val cancel = server.takeRequest()
        assertEquals("POST /api/addons/alpha/x/app/cancel", "${cancel.method} ${cancel.path}")
        assertEquals(setOf("way", "ref"), json(cancel).keys)
    }

    @Test
    fun theSearchTextIsEncodedWhole() = runTest {
        val hostile = "https://example.com/v?x=1&y=a+b%20#t=5 мир"
        for (query in listOf(hostile, hostile + "a+&%#".repeat(400))) {
            enqueue("""{"titles":[]}""")
            client.waySearch("alpha", query)
            val request = server.takeRequest()
            val sent = request.path!!
            assertTrue(sent, sent.startsWith("/api/addons/alpha/x/app/search?q="))
            val encoded = sent.substringAfter("?q=")
            for (escape in listOf("%2B", "%26", "%23", "%2520", "%3F", "%3D")) assertTrue("$escape in $encoded", escape in encoded)
            for (raw in listOf("+", "&", "#", " ", "?")) assertFalse("a raw '$raw' in $encoded", raw in encoded)
            assertEquals(query, request.requestUrl!!.queryParameter("q"))
        }
    }

    @Test
    fun aSearchSlowerThanTheUsualTimeoutIsWaitedFor() = runTest {
        val impatient = OkHttpClient.Builder().readTimeout(200, TimeUnit.MILLISECONDS).build()
        val slow = AntresolClient(server.url("/").toString(), impatient, language = { ServerLanguage.RU }, token = "tok")
        server.enqueue(MockResponse().setBody("""{"titles":[]}""").setBodyDelay(600, TimeUnit.MILLISECONDS))
        assertTrue(slow.waySearch("alpha", "clip").titles.isEmpty())
        val request = server.takeRequest()
        assertEquals("ru", request.getHeader("Accept-Language"))
        assertEquals("Bearer tok", request.getHeader("Authorization"))
    }

    @Test
    fun progressAndStopOfAStreamTheAddonServes() = runTest {
        enqueue(code = 204)
        client.wayProgress(
            "alpha",
            WayProgressBody("sess1", "watch", "series", 1399, season = 1, episode = 3, positionMs = 61_000, durationMs = 2_700_000, finished = true),
        )
        val put = server.takeRequest()
        assertEquals("PUT /api/addons/alpha/x/app/progress", "${put.method} ${put.path}")
        val body = json(put)
        assertEquals("sess1", body["session"]!!.jsonPrimitive.content)
        assertEquals("3", body["episode"]!!.jsonPrimitive.content)
        assertEquals("61000", body["positionMs"]!!.jsonPrimitive.content)
        assertTrue(body["finished"]!!.jsonPrimitive.boolean)

        enqueue(code = 204)
        client.wayStop("alpha", "sess1")
        val delete = server.takeRequest()
        assertEquals("DELETE /api/addons/alpha/x/app/play/sess1", "${delete.method} ${delete.path}")
    }

    @Test
    fun aRunAsksForAnotherQualityOfTheStreamThatPlaysAndReadsItsRefBack() = runTest {
        enqueue(
            """{"play":{"url":"/m/s2/video.mp4","kind":"mp4","session":"s2","durationMs":30000,
                "quality":{"options":["1080p","720p","1080p"],"current":"720p"},"ref":"again-ref"}}""",
        )
        val result = client.wayRun(
            "alpha",
            RunRequest(way = "watch", kind = "movie", tmdbId = 603, ref = "again-ref", startSec = 61.5, quality = "720p", refresh = true),
        )
        val body = json(server.takeRequest())
        assertEquals("720p", body["quality"]!!.jsonPrimitive.content)
        assertEquals("again-ref", body["ref"]!!.jsonPrimitive.content)
        assertEquals("61.5", body["startSec"]!!.jsonPrimitive.content)
        val play = result.play!!
        assertEquals("again-ref", play.ref)
        assertEquals("720p", play.quality.current)
        // Two names (the duplicate counted once) and a ref to play one with: a choice.
        assertEquals(listOf("1080p", "720p"), play.qualityChoice)

        // A run that asks for none leaves the field out.
        enqueue("""{"done":"ok"}""")
        client.wayRun("alpha", RunRequest(way = "watch", kind = "movie", tmdbId = 603, quick = true))
        assertFalse(json(server.takeRequest()).containsKey("quality"))
    }

    @Test
    fun aStreamIsAQualityChoiceOnlyWithTwoNamesAndARef() {
        val options = app.antresol.core.model.WayQuality(listOf("1080p", "720p"), "1080p")
        assertEquals(emptyList<String>(), app.antresol.core.model.WayPlay(quality = options).qualityChoice)
        assertEquals(emptyList<String>(), app.antresol.core.model.WayPlay(quality = options, ref = " ").qualityChoice)
        assertEquals(
            emptyList<String>(),
            app.antresol.core.model.WayPlay(quality = app.antresol.core.model.WayQuality(listOf("1080p"), "1080p"), ref = "r").qualityChoice,
        )
        assertEquals(listOf("1080p", "720p"), app.antresol.core.model.WayPlay(quality = options, ref = "r").qualityChoice)
    }

    @Test
    fun aWayMayCarryAHintOfItsOwn() = runTest {
        enqueue("""{"v":1,"ways":[{"id":"w","label":"Way","hint":"Starts right away","kinds":["movie"]},{"id":"x","label":"Other"}]}""")
        val ways = client.appInfo("alpha").ways
        assertEquals("Starts right away", ways[0].hint)
        assertNull(ways[1].hint)
    }

    @Test
    fun anAddonThatDoesNotSpeakTheProtocolIsA404() = runTest {
        enqueue("""{"error":"not found"}""", code = 404)
        try {
            client.appInfo("gamma")
            fail("expected a 404")
        } catch (e: ApiException) {
            assertTrue(e.isNotFound)
        }
    }

    @Test
    fun inputPlayAnswers202WhileItIsPreparedAndThenAsPlay() = runTest {
        enqueue("""{"pending":true}""", code = 202)
        enqueue("""{"mode":"direct","url":"/api/play/input/in-1/direct","startSec":5,"durationMs":60000}""")
        val request = PlayRequest(PlaybackCaps.EXOPLAYER_BASELINE, startSec = 5.0)
        assertEquals(InputPlay.Pending, client.inputPlay("in-1", request))
        val ready = client.inputPlay("in-1", request) as InputPlay.Ready
        assertEquals("/api/play/input/in-1/direct", ready.play.url)
        assertFalse(ready.play.isHls)
        val post = server.takeRequest()
        assertEquals("POST /api/play/input/in-1", "${post.method} ${post.path}")
        assertTrue(json(post).containsKey("caps"))
    }

    @Test
    fun inputInfoProgressAndTitle() = runTest {
        enqueue("""{"id":"in-1","addonId":"alpha","name":"A/B.mkv","itemId":7,"slow":false,"startSec":3.5}""")
        assertEquals(3.5, client.inputInfo("in-1").startSec, 0.0)
        assertEquals("/api/play/input/in-1", server.takeRequest().path)

        enqueue(code = 204)
        client.inputProgress("in-1", InputProgressBody(1000, 5000, keepalive = true))
        val put = server.takeRequest()
        assertEquals("PUT /api/play/input/in-1/progress", "${put.method} ${put.path}")
        assertTrue(json(put)["keepalive"]!!.jsonPrimitive.boolean)

        enqueue("""{"tmdbId":603,"kind":"movie","title":"The Matrix","inLibrary":true,"libraryItemId":42}""")
        val title = client.title("movie", 603)
        assertEquals(42L, title.libraryItemId)
        assertEquals("/api/title/movie/603", server.takeRequest().path)
        assertNull(server.takeRequest(10, TimeUnit.MILLISECONDS))
    }

    @Test
    fun theSearchKindIsSentOnlyWhenGiven() = runTest {
        enqueue("""{"titles":[]}""")
        client.waySearch("alpha", "crime and punishment", "book,audiobook")
        val narrowed = server.takeRequest().requestUrl!!
        assertEquals("crime and punishment", narrowed.queryParameter("q"))
        assertEquals("book,audiobook", narrowed.queryParameter("kind"))

        enqueue("""{"titles":[]}""")
        client.waySearch("alpha", "crime")
        val plain = server.takeRequest()
        assertEquals("/api/addons/alpha/x/app/search?q=crime", plain.path)
    }
}
