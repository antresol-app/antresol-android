package app.antresol.core.api

import app.antresol.core.model.asChoice
import app.antresol.core.model.AudioTrack
import app.antresol.core.model.AutoSkipRequest
import app.antresol.core.model.DeviceInfo
import app.antresol.core.model.OfferCaps
import app.antresol.core.model.OffersRequest
import app.antresol.core.model.PlayRequest
import app.antresol.core.model.PlaybackCaps
import app.antresol.core.model.PlaylistPatch
import app.antresol.core.model.ProfileMember
import app.antresol.core.model.ProgressUpdate
import app.antresol.core.model.ShuffleSource
import app.antresol.core.model.TrackChoice
import app.antresol.core.session.TvSignInMode
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.int
import kotlinx.serialization.json.JsonElement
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
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test

/** Request shape tests against a mock server: headers, paths, query strings and bodies. */
class AntresolClientTest {
    private lateinit var server: MockWebServer
    private lateinit var client: AntresolClient
    private var unauthorizedCalls = 0

    @Before
    fun setUp() {
        server = MockWebServer().apply { start() }
        client = AntresolClient(
            baseUrl = server.url("/").toString(),
            language = { ServerLanguage.RU },
            onUnauthorized = { unauthorizedCalls++ },
        )
    }

    @After
    fun tearDown() = server.shutdown()

    private fun enqueue(body: String = "", code: Int = 200, headers: Map<String, String> = emptyMap()) {
        val response = MockResponse().setResponseCode(code).setBody(body)
        headers.forEach { (k, v) -> response.addHeader(k, v) }
        server.enqueue(response)
    }

    private fun takeJson(request: RecordedRequest): JsonObject = Json.parseToJsonElement(request.body.readUtf8()).jsonObject

    @Test
    fun theCatalogueCalls() = runTest {
        enqueue("""{"genres":[{"id":"g","label":"Drama"}],"sorts":[]}""")
        assertEquals("Drama", client.catalogOptions("alpha", "movie").genres.single().label)
        assertEquals("/api/addons/alpha/x/app/catalog?kind=movie", server.takeRequest().path)

        enqueue("""{"items":[{"ref":"r","title":"T","year":2024,"poster":"/api/addons/alpha/x/img/1","badges":["4K"]}],"cursor":"a+b/c="}""")
        val page = client.catalogItems("alpha", "series", "g", null, "x y&z")
        assertEquals("a+b/c=", page.cursor)
        assertEquals(listOf("4K"), page.items.single().badges)
        val asked = server.takeRequest().requestUrl!!
        assertEquals("/api/addons/alpha/x/app/catalog/items", asked.encodedPath)
        assertEquals("series", asked.queryParameter("kind"))
        assertEquals("x y&z", asked.queryParameter("cursor"))
        assertNull(asked.queryParameter("sort"))

        enqueue("""{"way":"watch","ref":"r2"}""")
        val opened = client.catalogOpen("alpha", "movie", "r")
        assertEquals(0, opened.tmdbId)
        assertEquals("watch", opened.way)
        val open = server.takeRequest()
        assertEquals("/api/addons/alpha/x/app/catalog/open", open.path)
        assertEquals("r", takeJson(open)["ref"]!!.jsonPrimitive.content)
    }

    @Test
    fun titleOffersSendsTheCapsAndReadsTheRankedRows() = runTest {
        enqueue(
            """{"offers":[{"addonId":"alpha","label":"Source","way":"watch","ref":"r1","class":2160,"plays":"yes","start":"prepare",
                "height":2160,"codec":"hevc","hdr":true,"dv":false,"ts":false,"bitrateKbps":20000,"sizeBytes":1000,
                "voice":"","voiceLang":"ru","dub":"multi","original":false,"studio":"Studio","server":false,"note":""}],"more":true}""",
        )
        val answer = client.titleOffers(
            "series", 1399,
            OffersRequest(OfferCaps(videoCodecs = listOf("h264", "hevc"), maxHeights = mapOf("h264" to 1080), dvProfiles = emptyList()), 1, 2),
        )
        val offer = answer.offers.single()
        assertEquals(2160, offer.resolution)
        assertTrue(offer.prepares)
        assertEquals("multi", offer.dub)
        assertTrue(answer.more)

        val request = server.takeRequest()
        assertEquals("POST", request.method)
        assertEquals("/api/title/series/1399/offers", request.path)
        val body = takeJson(request)
        assertEquals(1, body["season"]!!.jsonPrimitive.int)
        assertEquals(2, body["episode"]!!.jsonPrimitive.int)
        val caps = body["caps"]!!.jsonObject
        assertEquals(1080, caps["maxHeights"]!!.jsonObject["h264"]!!.jsonPrimitive.int)
        // Empty is «no Dolby Vision», absent is «not said».
        assertEquals("[]", caps["dvProfiles"].toString())
        assertFalse("maxHeight" in caps)
        assertFalse("hdr" in caps)
    }

    @Test
    fun signInSendsDeviceObjectAndStoresToken() = runTest {
        enqueue("""{"token":"tok123","user":{"id":1,"name":"Admin","avatar":"grad-1","isAdmin":true}}""")
        val response = client.signIn(1, "admin123", DeviceInfo("abcd-1234-efgh", "TV", "Model", "0.1.0"))
        assertEquals("tok123", response.token)
        assertEquals("tok123", client.token)

        val request = server.takeRequest()
        assertEquals("POST", request.method)
        assertEquals("/api/auth/token", request.path)
        assertTrue(request.getHeader("Content-Type")!!.startsWith("application/json"))
        assertNull(request.getHeader("Authorization"))
        assertNull(request.getHeader("Origin"))
        assertEquals("ru", request.getHeader("Accept-Language"))
        val body = takeJson(request)
        assertEquals(1, body["userId"]!!.jsonPrimitive.int)
        assertEquals("admin123", body["password"]!!.jsonPrimitive.content)
        assertEquals("abcd-1234-efgh", body["device"]!!.jsonObject["id"]!!.jsonPrimitive.content)
    }

    @Test
    fun signInAndPairingBodiesCarryThePlatform() = runTest {
        enqueue("""{"token":"tok123","user":{"id":1,"name":"Admin","avatar":"grad-1","isAdmin":true}}""")
        client.signIn(1, "admin123", DeviceInfo("abcd-1234-efgh", "TV", "Model", "0.1.0", DeviceInfo.ANDROID_TV))
        assertEquals("androidtv", takeJson(server.takeRequest())["device"]!!.jsonObject["platform"]!!.jsonPrimitive.content)

        enqueue("""{"code":"ABC234","secret":"s","expiresAt":"2026-12-06T12:05:00Z","interval":2,"url":"http://x/pair"}""")
        client.pairStart(DeviceInfo("abcd-1234-efgh", "TV", "Model", "0.1.0", DeviceInfo.ANDROID_TV))
        val request = server.takeRequest()
        assertEquals("/api/auth/pair/start", request.path)
        assertEquals("androidtv", takeJson(request)["device"]!!.jsonObject["platform"]!!.jsonPrimitive.content)
    }

    @Test
    fun tvSignInModeOnlyTakesA404ForAnOlderServer() = runTest {
        enqueue("""{"tvRememberProfiles":true}""")
        assertEquals(TvSignInMode.Remember, client.tvSignInModeOrNull())
        assertEquals("/api/auth/tv-signin", server.takeRequest().path)
        enqueue("""{"tvRememberProfiles":false}""")
        assertEquals(TvSignInMode.Ask, client.tvSignInModeOrNull())
        enqueue("""{"error":"not found"}""", 404)
        assertEquals(TvSignInMode.Legacy, client.tvSignInModeOrNull())
        enqueue("""{"error":"no"}""", 500)
        assertNull(client.tvSignInModeOrNull())
        enqueue("not json")
        assertNull(client.tvSignInModeOrNull())
    }

    @Test
    fun familyProfilesAndTheirMembers() = runTest {
        enqueue("""[{"id":1,"name":"Pavel","hasPassword":true},{"id":5,"name":"Family","isFamily":true},{"id":3,"name":"Kiddo","isKid":true}]""")
        val profiles = client.profiles()
        assertFalse(profiles[0].isFamily || profiles[0].isKid)
        assertTrue(profiles[1].isFamily)
        assertTrue(profiles[2].isKid)
        server.takeRequest()

        enqueue("""[{"id":1,"name":"Pavel","avatar":"grad-1","photo":"","hasPassword":true},{"id":2,"name":"Daria"}]""")
        assertEquals(
            listOf(ProfileMember(1, "Pavel", "grad-1", "", hasPassword = true), ProfileMember(2, "Daria")),
            client.familyMembers(5),
        )
        assertEquals("/api/profiles/5/members", server.takeRequest().path)
    }

    @Test
    fun aMembersPasswordSignInNamesTheMember() = runTest {
        enqueue("""{"token":"tok","user":{"id":5,"name":"Family"}}""")
        client.signIn(5, "pw", DeviceInfo("abcd-1234-efgh"), memberId = 2)
        val body = takeJson(server.takeRequest())
        assertEquals(5, body["userId"]!!.jsonPrimitive.int)
        assertEquals(2, body["memberId"]!!.jsonPrimitive.int)
        enqueue("""{"token":"tok","user":{"id":5,"name":"Family"}}""")
        client.signIn(5, "pw", DeviceInfo("abcd-1234-efgh"))
        assertFalse("memberId" in takeJson(server.takeRequest()))
    }

    @Test
    fun thePhoneSignsInAsAndroidAndIsNotATv() = runTest {
        assertEquals("android", DeviceInfo.ANDROID)
        enqueue("""{"token":"tok123","user":{"id":1,"name":"Admin","avatar":"grad-1","isAdmin":true}}""")
        client.signIn(1, "admin123", DeviceInfo("abcd-1234-efgh", "Pixel 8", "Pixel 8", "0.1.0", DeviceInfo.ANDROID))
        assertEquals("android", takeJson(server.takeRequest())["device"]!!.jsonObject["platform"]!!.jsonPrimitive.content)
    }

    @Test
    fun reportPlatformPatchesTheDeviceAndOlderServersAreAnAnswer() = runTest {
        client.token = "secret"
        enqueue("", 204)
        assertTrue(client.reportPlatform("androidtv"))
        val request = server.takeRequest()
        assertEquals("PATCH", request.method)
        assertEquals("/api/me/device", request.path)
        assertEquals("Bearer secret", request.getHeader("Authorization"))
        assertEquals("androidtv", takeJson(request)["platform"]!!.jsonPrimitive.content)

        for (status in listOf(404, 405)) {
            enqueue("""{"error":"no"}""", status)
            assertFalse("$status is an older server, not an error", client.reportPlatform("androidtv"))
        }
        for (status in listOf(400, 403, 500)) {
            enqueue("""{"error":"no"}""", status)
            try {
                client.reportPlatform("androidtv")
                fail("$status must throw")
            } catch (e: ApiException) {
                assertEquals(status, e.status)
            }
        }
    }

    @Test
    fun passwordlessSignInOmitsPassword() = runTest {
        enqueue("""{"token":"t","user":{"id":2}}""")
        client.signIn(2, "", DeviceInfo("abcd-1234-efgh"))
        assertFalse(takeJson(server.takeRequest()).containsKey("password"))
    }

    @Test
    fun authenticatedCallsCarryBearer() = runTest {
        client.token = "secret"
        enqueue("""{"id":1,"name":"Admin"}""")
        client.me()
        val request = server.takeRequest()
        assertEquals("Bearer secret", request.getHeader("Authorization"))
        assertEquals("/api/me", request.path)
    }

    @Test
    fun wrongPasswordDoesNotTriggerUnauthorizedCallback() = runTest {
        enqueue("""{"error":"Wrong password"}""", code = 401)
        try {
            client.signIn(1, "nope", DeviceInfo("abcd-1234-efgh"))
            fail("expected ApiException")
        } catch (e: ApiException) {
            assertEquals(401, e.status)
            assertEquals("Wrong password", e.message)
        }
        assertEquals(0, unauthorizedCalls)
    }

    @Test
    fun revokedTokenTriggersUnauthorizedCallback() = runTest {
        client.token = "revoked"
        enqueue("""{"error":"Sign in required"}""", code = 401)
        runCatching { client.home() }
        assertEquals(1, unauthorizedCalls)
    }

    @Test
    fun errorsCarryCodeAndRetryAfter() = runTest {
        client.token = "t"
        enqueue("""{"error":"busy","code":"x"}""", code = 429, headers = mapOf("Retry-After" to "3"))
        try {
            client.play(5, PlayRequest(PlaybackCaps.EXOPLAYER_BASELINE))
            fail("expected ApiException")
        } catch (e: ApiException) {
            assertTrue(e.isTooManySessions)
            assertEquals("x", e.code)
            assertEquals(3L, e.retryAfterSec)
        }
    }

    @Test
    fun nonJsonErrorFallsBackToStatus() = runTest {
        enqueue("404 page not found", code = 404)
        try {
            client.health()
            fail("expected ApiException")
        } catch (e: ApiException) {
            assertEquals("HTTP 404", e.message)
        }
    }

    @Test
    fun playBodyOmitsNullsAndKeepsCaps() = runTest {
        client.token = "t"
        enqueue("""{"mode":"direct","url":"/api/stream/12","startSec":30,"durationMs":60046}""")
        val play = client.play(12, PlayRequest(PlaybackCaps.EXOPLAYER_BASELINE, startSec = 30.0, audioIndex = 2))
        assertEquals("/api/stream/12", play.url)
        val request = server.takeRequest()
        assertEquals("/api/play/12", request.path)
        val body = takeJson(request)
        assertEquals(setOf("caps", "startSec", "audioIndex"), body.keys)
        assertEquals(listOf("mp4", "mov", "mkv", "webm"), (body["caps"]!!.jsonObject["containers"] as List<*>).map { (it as JsonElement).jsonPrimitive.content })
        assertFalse(body["caps"]!!.jsonObject.containsKey("maxHeight"))
    }

    @Test
    fun bodilessMutationsSendNoContentType() = runTest {
        client.token = "t"
        enqueue(code = 204)
        client.addToWatchlist(7)
        val request = server.takeRequest()
        assertEquals("POST", request.method)
        assertEquals("/api/watchlist/7", request.path)
        assertNull(request.getHeader("Content-Type"))
    }

    @Test
    fun hlsKeepaliveAndStop() = runTest {
        client.token = "t"
        enqueue("""{"segments":10,"running":true,"paused":false}""")
        enqueue(code = 204)
        assertEquals(10, client.hlsKeepalive("abc").segments)
        client.hlsStop("abc")
        assertEquals("PUT /api/hls/abc", server.takeRequest().let { "${it.method} ${it.path}" })
        assertEquals("DELETE /api/hls/abc", server.takeRequest().let { "${it.method} ${it.path}" })
    }

    @Test
    fun progressBodies() = runTest {
        client.token = "t"
        enqueue(code = 204)
        enqueue(code = 204)
        enqueue(code = 204)
        client.saveProgress(19, ProgressUpdate.playback(15000, 60046))
        client.saveProgress(21, ProgressUpdate.reader("page:2", 0.6667))
        client.setWatched(19, false)
        assertEquals(setOf("positionMs", "durationMs"), takeJson(server.takeRequest()).keys)
        assertEquals(setOf("locator", "fraction"), takeJson(server.takeRequest()).keys)
        val watched = server.takeRequest()
        assertEquals("/api/items/19/watched", watched.path)
        assertEquals("false", takeJson(watched)["watched"]!!.jsonPrimitive.content)
    }

    @Test
    fun listQueries() = runTest {
        client.token = "t"
        repeat(5) { enqueue("""{"items":[],"total":0}""") }
        enqueue("""{"tracks":[]}""")
        enqueue("""{"library":[]}""")
        client.items(kind = "movie", sort = "title", limit = 50, offset = 100)
        client.albums(sort = "year", genre = "Hip Hop", artistId = 13, starred = true)
        client.artists()
        client.songs(starred = true)
        client.books(kind = "audiobook", sort = "author")
        client.shuffle(ShuffleSource.Genre("Rock"))
        client.search("Big Buck")
        assertEquals("/api/items?kind=movie&sort=title&limit=50&offset=100", server.takeRequest().path)
        assertEquals("/api/music/albums?sort=year&genre=Hip%20Hop&artist=13&starred=1&limit=120&offset=0", server.takeRequest().path)
        assertEquals("/api/music/artists?limit=120&offset=0", server.takeRequest().path)
        assertEquals("/api/music/songs?starred=1&limit=120&offset=0", server.takeRequest().path)
        assertEquals("/api/books?kind=audiobook&sort=author&limit=120&offset=0", server.takeRequest().path)
        assertEquals("/api/music/shuffle?source=genre&genre=Rock", server.takeRequest().path)
        assertEquals("/api/search?q=Big%20Buck", server.takeRequest().path)
    }

    @Test
    fun trailers() = runTest {
        client.token = "t"
        enqueue("""{"trailers":[{"name":"T","site":"YouTube","key":"k1","type":"Trailer"}]}""")
        val list = client.trailers(42)
        assertEquals("/api/items/42/trailers", server.takeRequest().path)
        assertEquals("k1", list.trailers.single().key)
    }

    @Test
    fun trailerPlayPostsThePlayPath() = runTest {
        client.token = "t"
        enqueue("""{"url":"/api/trailers/k1.mp4?mk=m","durationMs":120000}""")
        val answer = client.trailerPlay("/api/trailers/k1/play")
        val request = server.takeRequest()
        assertEquals("POST", request.method)
        assertEquals("/api/trailers/k1/play", request.path)
        assertEquals("Bearer t", request.getHeader("Authorization"))
        assertEquals("/api/trailers/k1.mp4?mk=m", answer.url)
        assertEquals(120000L, answer.durationMs)
    }

    @Test
    fun trailerPlaybackWaitsOutABusyServer() = runTest {
        client.token = "t"
        enqueue("""{"error":"busy"}""", code = 503, headers = mapOf("Retry-After" to "3"))
        enqueue("""{"error":"busy"}""", code = 503)
        enqueue("""{"url":"/api/trailers/k1.mp4?mk=m","durationMs":1}""")
        val waits = ArrayList<Long>()
        val answer = app.antresol.core.playback.TrailerPlayback.open(client, "/api/trailers/k1/play", now = { waits.sum() }) { waits += it }
        assertEquals("/api/trailers/k1.mp4?mk=m", answer.url)
        // Retry-After first, then the default step.
        assertEquals(listOf(3_000L, 2_000L), waits)
        assertEquals(3, server.requestCount)
    }

    @Test
    fun trailerPlaybackGivesUpAfterTheBudget() = runTest {
        client.token = "t"
        repeat(20) { enqueue("""{"error":"busy"}""", code = 503, headers = mapOf("Retry-After" to "2")) }
        val waits = ArrayList<Long>()
        // The server holds each request for 15 s before it says it is busy.
        val now = { server.requestCount * 15_000L + waits.sum() }
        try {
            app.antresol.core.playback.TrailerPlayback.open(client, "/api/trailers/k1/play", budgetMs = 60_000, now = now) { waits += it }
            fail("expected TrailerBusyException")
        } catch (e: app.antresol.core.playback.TrailerBusyException) {
            assertEquals(listOf(2_000L, 2_000L, 2_000L), waits)
            assertEquals(4, server.requestCount)
        }
    }

    @Test
    fun trailerPlaybackFailures() = runTest {
        client.token = "t"
        enqueue("""{"error":"Не удалось загрузить трейлер"}""", code = 502)
        try {
            app.antresol.core.playback.TrailerPlayback.open(client, "/api/trailers/k1/play") { fail("no retry on 502") }
            fail("expected ApiException")
        } catch (e: ApiException) {
            assertEquals(502, e.status)
            assertEquals("Не удалось загрузить трейлер", e.message)
        }
        enqueue("""{"error":"not found"}""", code = 404)
        try {
            app.antresol.core.playback.TrailerPlayback.open(client, "/api/trailers/zz/play") { fail("no retry on 404") }
            fail("expected TrailerUnavailableException")
        } catch (e: app.antresol.core.playback.TrailerUnavailableException) {
            assertEquals(404, (e.cause as ApiException).status)
        }
    }

    @Test
    fun channelCalls() = runTest {
        client.token = "t"
        enqueue("""{"channels":[{"id":2,"number":10,"name":"Comedy","category":"Movies","logo":1,"rules":{"order":"shuffle"}}],"canManage":true}""")
        enqueue("""{"channel":{"id":2,"number":10,"name":"Comedy"},"programs":[{"itemId":6,"title":"A","start":"2026-01-01T10:00:00Z","end":"2026-01-01T10:30:00Z"}]}""")
        val list = client.channels()
        val guide = client.channelGuide(2)
        assertEquals("Comedy", list.channels.single().name)
        assertNull(list.channels.single().now)
        assertEquals(6L, guide.programs.single().itemId)
        val first = server.takeRequest()
        assertEquals("/api/channels", first.path)
        assertEquals("Bearer t", first.getHeader("Authorization"))
        assertEquals("/api/channels/2/guide?hours=6", server.takeRequest().path)
    }

    @Test
    fun openLiveChannelSignsThePlaylistAndReportsStarting() = runTest {
        client.token = "t"
        val expires = java.time.Instant.now().plus(java.time.Duration.ofHours(12)).toString()
        enqueue("""{"key":"k1","expiresAt":"$expires"}""")
        enqueue("""{"error":"Starting"}""", code = 503, headers = mapOf("Retry-After" to "2"))
        enqueue("#EXTM3U\n")
        try {
            client.openLiveChannel(4)
            fail("503 expected")
        } catch (e: ApiException) {
            assertEquals(503, e.status)
            assertEquals(2L, e.retryAfterSec)
            assertEquals("Starting", e.message)
        }
        val url = client.openLiveChannel(4)
        assertTrue(url.endsWith("/api/channels/live/4/index.m3u8?mk=k1"))
        assertEquals("/api/auth/media-key", server.takeRequest().path)
        assertEquals("/api/channels/live/4/index.m3u8?mk=k1", server.takeRequest().path)
        // The cached key is reused for the second attempt.
        assertEquals("/api/channels/live/4/index.m3u8?mk=k1", server.takeRequest().path)
    }

    @Test
    fun liveChannelQualityGoesToTheMasterAndTheQualityEndpoint() = runTest {
        client.token = "t"
        val expires = java.time.Instant.now().plus(java.time.Duration.ofHours(12)).toString()
        enqueue("""{"key":"k1","expiresAt":"$expires"}""")
        enqueue("#EXTM3U\n", headers = mapOf("X-Antresol-Quality" to "720"))
        enqueue("""{"selected":"auto","applied":"720","remote":true}""")
        val url = client.openLiveChannel(4, "720")
        assertTrue(url, url.endsWith("/api/channels/live/4/index.m3u8?q=720&mk=k1"))
        val info = client.liveQuality("auto")
        assertEquals(app.antresol.core.model.QualityInfo("auto", "720", true), info)
        assertEquals("/api/auth/media-key", server.takeRequest().path)
        assertEquals("/api/channels/live/4/index.m3u8?q=720&mk=k1", server.takeRequest().path)
        val quality = server.takeRequest()
        assertEquals("/api/channels/live/quality?q=auto", quality.path)
        assertEquals("Bearer t", quality.getHeader("Authorization"))
    }

    @Test
    fun lyricsNotFoundIsNull() = runTest {
        client.token = "t"
        enqueue("""{"error":"No lyrics"}""", code = 404)
        assertNull(client.lyrics(16))
    }

    @Test
    fun playlistMutations() = runTest {
        client.token = "t"
        val playlist = """{"id":1,"name":"Mix","trackCount":2,"durationMs":1,"cover":"","covers":[],"updatedAt":""}"""
        enqueue(playlist)
        enqueue(playlist)
        enqueue(code = 204)
        enqueue(code = 204)
        enqueue(code = 204)
        client.createPlaylist("Mix", listOf(15, 16))
        client.updatePlaylist(1, PlaylistPatch(order = listOf(1, 0)))
        client.deletePlaylist(1)
        client.star(14)
        client.recordPlay(15)
        val create = server.takeRequest()
        assertEquals("POST /api/music/playlists", "${create.method} ${create.path}")
        assertEquals(listOf(15, 16), (takeJson(create)["trackIds"] as List<*>).map { (it as JsonElement).jsonPrimitive.int })
        val patch = server.takeRequest()
        assertEquals("PATCH", patch.method)
        assertEquals(setOf("order"), takeJson(patch).keys)
        assertEquals("DELETE /api/music/playlists/1", server.takeRequest().let { "${it.method} ${it.path}" })
        assertEquals("POST /api/music/star/14", server.takeRequest().let { "${it.method} ${it.path}" })
        val play = server.takeRequest()
        assertEquals("/api/music/plays", play.path)
        assertEquals(setOf("trackId"), takeJson(play).keys)
    }

    @Test
    fun subtitlesAreFetchedWithBearer() = runTest {
        client.token = "t"
        enqueue("WEBVTT\n\n00:00.000 --> 00:01.000\nHi\n")
        val vtt = client.subtitlePart("/api/subs/12/1000.vtt?src=b70596c2", asksAgain = false).text
        assertTrue(vtt.startsWith("WEBVTT"))
        val request = server.takeRequest()
        assertEquals("/api/subs/12/1000.vtt?src=b70596c2", request.path)
        assertEquals("Bearer t", request.getHeader("Authorization"))
    }

    @Test
    fun logoutForgetsToken() = runTest {
        client.token = "t"
        enqueue(code = 204)
        client.logout()
        assertNull(client.token)
        assertEquals("/api/logout", server.takeRequest().path)
    }

    @Test
    fun aSubtitleAnswerSaysWhetherItIsPartial() = runTest {
        client.token = "t"
        enqueue("WEBVTT\n\n00:00.000 --> 00:01.000\nHi\n", headers = mapOf("X-Vault-Partial" to "1", "Retry-After" to "5"))
        enqueue("WEBVTT\n\n00:00.000 --> 00:01.000\nHi\n")
        val part = client.subtitlePart("/api/subs/12/6.vtt")
        assertTrue(part.partial)
        assertEquals(5L, part.retryAfterSec)
        val whole = client.subtitlePart("/api/subs/12/6.vtt")
        assertFalse(whole.partial)
        assertNull(whole.retryAfterSec)
    }

    @Test
    fun aSubtitleRequestSaysItAsksAgainForPartialAnswers() = runTest {
        client.token = "t"
        enqueue("WEBVTT\n")
        enqueue("WEBVTT\n")
        client.subtitlePart("/api/subs/12/6.vtt")
        client.subtitlePart("/api/subs/12/6.vtt", asksAgain = false) // one answer: held by the server until whole
        assertEquals("external-audio,subs-partial", server.takeRequest().getHeader("X-Vault-Caps"))
        // a request that does not ask again carries the usual one, which the client's own interceptor adds (slow calls too)
        assertEquals("external-audio", server.takeRequest().getHeader("X-Vault-Caps"))
    }

    @Test
    fun noSubtitleCueYetIsA503WithRetryAfter() = runTest {
        client.token = "t"
        enqueue("""{"error":"busy"}""", code = 503, headers = mapOf("Retry-After" to "5"))
        try {
            client.subtitlePart("/api/subs/12/6.vtt")
            fail("expected 503")
        } catch (e: ApiException) {
            assertEquals(503, e.status)
            assertEquals(5L, e.retryAfterSec)
        }
    }

    @Test
    fun tokenIsNeverSentToAnotherHost() = runTest {
        val other = MockWebServer().apply { start() }
        try {
            other.enqueue(MockResponse().setBody("WEBVTT"))
            client.token = "tok"
            assertEquals("WEBVTT", client.subtitlePart(other.url("/subs/1.vtt").toString(), asksAgain = false).text)
            assertNull(other.takeRequest().getHeader("Authorization"))
        } finally {
            other.shutdown()
        }
    }

    @Test
    fun channelRoundThreeCalls() = runTest {
        repeat(3) { enqueue(code = 204) }
        enqueue("""{"from":"2026-11-11T18:30:00Z","to":"2026-11-12T00:30:00Z","channels":[]}""")
        enqueue("""{"audioLangs":["ru"],"subMode":"foreign","subLangs":["ru"],"preferCleaned":true}""")
        client.setChannelFavorite(5, true)
        client.setChannelFavorite(5, false)
        client.setLastChannel(7)
        client.channelEpg("2026-11-11T18:30:00Z", hours = 99)
        val prefs = client.playbackPrefs()

        val fav = server.takeRequest()
        assertEquals("PUT", fav.method)
        assertEquals("/api/channels/5/favorite", fav.path)
        assertEquals("external-audio", fav.getHeader("X-Vault-Caps"))
        assertEquals("DELETE", server.takeRequest().method)
        val last = server.takeRequest()
        assertEquals("/api/channels/last", last.path)
        assertEquals(7, takeJson(last)["channelId"]!!.jsonPrimitive.int)
        val epg = server.takeRequest().requestUrl!!
        assertEquals("/api/channels/epg", epg.encodedPath)
        assertEquals("2026-11-11T18:30:00Z", epg.queryParameter("from"))
        assertEquals("24", epg.queryParameter("hours"))
        assertEquals("foreign", prefs.subMode)
        assertTrue(prefs.preferCleaned)
    }

    @Test
    fun aVoicePickedInAnEpisodeIsSentByLanguageAndTitle() = runTest {
        repeat(2) { enqueue(code = 204) }
        client.rememberAudio(12, AudioTrack(index = 2, lang = "rus", title = "Studio").asChoice())
        client.rememberAudio(12, AudioTrack(index = 2000, lang = "rus", title = "Studio", kind = "cleaned").asChoice())

        val put = server.takeRequest()
        assertEquals("PUT /api/items/12/track-prefs", "${put.method} ${put.path}")
        assertEquals("""{"audio":{"lang":"rus","title":"Studio"}}""", put.body.readUtf8())
        assertEquals("""{"audio":{"lang":"rus","title":"Studio","kind":"cleaned"}}""", server.takeRequest().body.readUtf8())
    }

    @Test
    fun trackPrefsAreReadAndSubtitleChoicesSent() = runTest {
        enqueue("""{"prefs":{"audioLangs":["ru"],"subMode":"off","subLangs":[]},"series":null,"offsets":{}}""")
        repeat(2) { enqueue(code = 204) }
        assertEquals(listOf("ru"), client.trackPrefs(12).prefs.audioLangs)
        client.rememberSubtitle(12, TrackChoice("eng", "Full (SDH)"))
        client.rememberSubtitle(12, null)

        assertEquals("/api/items/12/track-prefs", server.takeRequest().path)
        val put = server.takeRequest()
        assertEquals("PUT /api/items/12/track-prefs", "${put.method} ${put.path}")
        assertEquals("""{"subtitle":{"lang":"eng","title":"Full (SDH)"}}""", put.body.readUtf8())
        assertEquals("""{"subtitleOff":true}""", server.takeRequest().body.readUtf8())
    }

    @Test
    fun aCastMembersIdAndThePersonsPage() = runTest {
        enqueue("""{"id":7,"kind":"movie","cast":[{"id":31,"name":"A"},{"name":"B"}]}""")
        enqueue("""{"url":"https://www.imdb.com/name/nm0000031/"}""")
        assertEquals(listOf(31L, null), client.item(7).cast.map { it.id })
        assertEquals("https://www.imdb.com/name/nm0000031/", client.personUrl(31))
        server.takeRequest()
        assertEquals("/api/people/31", server.takeRequest().path)
    }

    @Test
    fun autoSkipIsReadAndSavedPartially() = runTest {
        enqueue("""{"audioLangs":["ru"],"subMode":"off","subLangs":["ru"]}""")
        enqueue("""{"audioLangs":["ru"],"subMode":"off","subLangs":["ru"],"autoSkip":{"recap":false,"intro":true,"credits":false}}""")
        // an older server has no autoSkip: all off
        val old = client.playbackPrefs()
        assertFalse(old.autoSkip.recap || old.autoSkip.intro || old.autoSkip.credits)

        val saved = client.setAutoSkip(AutoSkipRequest(intro = true))

        server.takeRequest()
        val put = server.takeRequest()
        assertEquals("PUT", put.method)
        assertEquals("/api/me/playback-prefs/auto-skip", put.path)
        // only the kind that changed: the others stay on the server
        assertEquals("""{"intro":true}""", put.body.readUtf8())
        assertTrue(saved.autoSkip.intro)
        assertFalse(saved.autoSkip.recap)
    }

    @Test
    fun separateHistoryCallsHaveTheWebsShapes() = runTest {
        enqueue("""{"items":[{"id":12,"name":"Гостиная","avatar":"grad-2","devices":[{"id":5,"kind":"native","name":"TV","model":"X"}]}]}""")
        enqueue("""{"id":13,"name":"Кухня","avatar":"grad-3","devices":[]}""", code = 201)
        enqueue("""{"id":5,"history":{"id":13,"name":"Кухня"}}""")
        enqueue("""{"id":5,"history":null}""")
        enqueue("""{"id":7,"name":"A","deviceHistory":{"id":13,"name":"Кухня"}}""")

        val list = client.managedAccounts()
        assertEquals(12L, list.items.single().id)
        assertEquals("TV", list.items.single().devices.single().name)
        val created = client.createManagedAccount("Кухня")
        val on = client.setDeviceHistory(app.antresol.core.model.DeviceHistoryRequest(separate = true, accountId = created.id))
        assertEquals("Кухня", on.history?.name)
        val off = client.setDeviceHistory(app.antresol.core.model.DeviceHistoryRequest(separate = false, merge = true))
        assertNull(off.history)
        assertEquals(13L, client.me().deviceHistory?.id)

        assertEquals("/api/me/managed", server.takeRequest().path)
        val post = server.takeRequest()
        assertEquals("POST", post.method)
        assertEquals("/api/me/managed", post.path)
        assertEquals("Кухня", takeJson(post)["name"]!!.jsonPrimitive.content)
        val put = server.takeRequest()
        assertEquals("PUT", put.method)
        assertEquals("/api/me/devices/current/history", put.path)
        val onBody = takeJson(put)
        assertEquals("true", onBody["separate"]!!.jsonPrimitive.content)
        assertEquals(13, onBody["accountId"]!!.jsonPrimitive.int)
        val offBody = takeJson(server.takeRequest())
        assertEquals("false", offBody["separate"]!!.jsonPrimitive.content)
        assertEquals("true", offBody["merge"]!!.jsonPrimitive.content)
    }

    /**
     * «Вышло новое» as servers write it (v0.8.2 and later): a followed title off the library is a TMDB card with id 0
     * (no `id` would be the same), so two of them share kind and id. The apps' shelf rows are keyed by kind and id and
     * crashed on the repeated key; Home gives the apps only cards they can open, each once.
     */
    @Test
    fun homeLeavesOutCardsOffTheLibraryAndRepeats() = runTest {
        enqueue(
            """{"hero":[{"id":5,"kind":"series","title":"Show"}],"shelves":[
              {"id":"continue","title":"Continue","cards":[{"id":7,"kind":"movie","title":"Film"}]},
              {"id":"tracked-new","title":"New Releases","cards":[
                {"id":5,"kind":"series","title":"Show","subtitle":"S2 · E1"},
                {"id":0,"kind":"series","title":"Far Show","tmdbKind":"series","tmdbId":9001,"season":2,"episode":1},
                {"id":0,"kind":"series","title":"Other Far Show","tmdbKind":"series","tmdbId":9002,"season":1,"episode":3},
                {"kind":"movie","title":"Far Film","tmdbKind":"movie","tmdbId":9003}]},
              {"id":"watchlist","title":"Want","cards":[{"id":0,"kind":"movie","title":"Far Film"}]},
              {"id":"recent-movies","title":"Movies","cards":[{"id":7,"kind":"movie","title":"Film"},{"id":7,"kind":"movie","title":"Film"},{"id":7,"kind":"episode","title":"E"}]}
            ]}""",
        )
        val home = client.home()
        assertEquals(listOf("continue", "tracked-new", "recent-movies"), home.shelves.map { it.id })
        assertEquals(listOf(5L), home.shelves[1].cards.map { it.id })
        assertEquals(listOf("movie" to 7L, "episode" to 7L), home.shelves[2].cards.map { it.kind to it.id })
        assertEquals(listOf(5L), home.hero.map { it.id })
    }
}
