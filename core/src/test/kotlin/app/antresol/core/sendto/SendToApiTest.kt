package app.antresol.core.sendto

import app.antresol.core.api.AntresolClient
import app.antresol.core.api.ApiException
import app.antresol.core.api.ServerLanguage
import app.antresol.core.model.OfferItem
import app.antresol.core.model.OfferOnline
import app.antresol.core.model.SendBody
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test

/** «Продолжить на TV», the sending side of [SendToApi]: the TVs the profile may send to, and the send. */
class SendToApiTest {
    private lateinit var server: MockWebServer
    private lateinit var api: SendToApi

    @Before
    fun setUp() {
        server = MockWebServer().apply { start() }
        val client = AntresolClient(server.url("/").toString(), language = { ServerLanguage.RU }, token = "tok")
        api = client.sendToApi()
    }

    @After
    fun tearDown() = server.shutdown()

    private fun enqueue(body: String = "", code: Int = 200) {
        server.enqueue(MockResponse().setResponseCode(code).setBody(body))
    }

    private fun json(request: RecordedRequest): JsonObject = Json.parseToJsonElement(request.body.readUtf8()).jsonObject

    /** `GET /api/sendto/targets` as the server writes it (core v0.8.44): the last used first. */
    private val targetsJson = """
        {"targets":[
          {"deviceKey":"tv-key-1","name":"Гостиная","model":"AppleTV14,1","platform":"tvos",
           "profile":{"id":2,"name":"Семья","avatar":"grad-3","photo":"/api/profiles/2/photo?v=4"},
           "lastSeen":"2026-12-07T09:58:12.123456789Z","lastUsed":"2026-12-06T20:15:00Z"},
          {"deviceKey":"tv-key-2","name":"Проектор","model":"Android TV","platform":"androidtv",
           "profile":{"id":1,"name":"Алекс","avatar":"grad-1"},
           "lastSeen":"2026-12-07T10:01:00.5Z","lastUsed":null},
          {"deviceKey":"tv-key-3","name":"Спальня","model":"AppleTV11,1","platform":"tvos",
           "profile":{"id":1,"name":"Алекс","avatar":"grad-1"},
           "lastSeen":"2026-12-05T07:00:00Z","lastUsed":null}
        ]}
    """.trimIndent()

    private val sentJson = """{"id":17,"deviceName":"Гостиная","expiresAt":"2026-12-07T10:30:00.123Z"}"""

    // targets

    @Test
    fun targetsKeepTheServersOrder() = runTest {
        enqueue(targetsJson)
        val targets = api.targets()
        assertEquals(listOf("tv-key-1", "tv-key-2", "tv-key-3"), targets.map { it.deviceKey })
        assertEquals(listOf("Гостиная", "Проектор", "Спальня"), targets.map { it.name })

        val first = targets[0]
        assertEquals("AppleTV14,1", first.model)
        assertEquals("tvos", first.platform)
        assertEquals(2L, first.profile.id)
        assertEquals("Семья", first.profile.name)
        assertEquals("grad-3", first.profile.avatar)
        assertEquals("/api/profiles/2/photo?v=4", first.profile.photo)
        assertEquals("2026-12-07T09:58:12.123456789Z", first.lastSeen)
        assertEquals("2026-12-06T20:15:00Z", first.lastUsed)
        // never sent to: no lastUsed, and a profile without a photo
        assertNull(targets[1].lastUsed)
        assertEquals("", targets[1].profile.photo)
        assertEquals("androidtv", targets[1].platform)

        val request = server.takeRequest()
        assertEquals("GET", request.method)
        assertEquals("/api/sendto/targets", request.path)
        assertEquals("Bearer tok", request.getHeader("Authorization"))
    }

    @Test
    fun noTargetsIsAnEmptyList() = runTest {
        enqueue("""{"targets":[]}""")
        assertTrue(api.targets().isEmpty())
        enqueue("{}")
        assertTrue(api.targets().isEmpty())
    }

    /** A server without the call has no TVs to offer: no button, and no error either. */
    @Test
    fun aServerWithoutTheCallHasNoTargets() = runTest {
        for (status in listOf(404, 405)) {
            enqueue("""{"error":"not found"}""", status)
            assertEquals(emptyList<Any>(), api.targets())
        }
    }

    @Test
    fun otherFailuresOfTheListThrow() = runTest {
        for (status in listOf(401, 403, 500)) {
            enqueue("""{"error":"no"}""", status)
            try {
                api.targets()
                fail("$status must throw")
            } catch (e: ApiException) {
                assertEquals(status, e.status)
            }
        }
    }

    // send

    @Test
    fun sendingALibraryTitleCarriesItemAndPosition() = runTest {
        enqueue(sentJson)
        val result = api.send(SendBody(deviceKey = "tv-key-1", item = OfferItem(4521), positionMs = 1_305_000))
        assertEquals(17L, result.id)
        assertEquals("Гостиная", result.deviceName)
        assertEquals("2026-12-07T10:30:00.123Z", result.expiresAt)

        val request = server.takeRequest()
        assertEquals("POST", request.method)
        assertEquals("/api/sendto", request.path)
        assertEquals("Bearer tok", request.getHeader("Authorization"))
        assertTrue(request.getHeader("Content-Type")!!.startsWith("application/json"))
        val body = json(request)
        assertEquals(setOf("deviceKey", "item", "positionMs"), body.keys)
        assertEquals("tv-key-1", body["deviceKey"]!!.jsonPrimitive.content)
        assertEquals(4521, body["item"]!!.jsonObject["id"]!!.jsonPrimitive.int)
        assertEquals(1_305_000, body["positionMs"]!!.jsonPrimitive.int)
    }

    @Test
    fun sendingAnOnlineTitleCarriesTheRefAndWhatTheSenderShows() = runTest {
        enqueue(sentJson)
        val online = OfferOnline(
            addon = "addon-7", way = "watch", kind = "series", tmdbId = 1399, season = 2, episode = 3,
            ref = "play:abc/def==", title = "Игра престолов", poster = "/api/images/poster/abc123",
        )
        api.send(SendBody(deviceKey = "tv-key-2", online = online, positionMs = 61_500))

        val body = json(server.takeRequest())
        assertEquals(setOf("deviceKey", "online", "positionMs"), body.keys)
        assertEquals(61_500, body["positionMs"]!!.jsonPrimitive.int)
        val sent = body["online"]!!.jsonObject
        assertEquals("addon-7", sent["addon"]!!.jsonPrimitive.content)
        assertEquals("watch", sent["way"]!!.jsonPrimitive.content)
        assertEquals("series", sent["kind"]!!.jsonPrimitive.content)
        assertEquals(1399, sent["tmdbId"]!!.jsonPrimitive.int)
        assertEquals(2, sent["season"]!!.jsonPrimitive.int)
        assertEquals(3, sent["episode"]!!.jsonPrimitive.int)
        assertEquals("play:abc/def==", sent["ref"]!!.jsonPrimitive.content)
        assertEquals("Игра престолов", sent["title"]!!.jsonPrimitive.content)
        assertEquals("/api/images/poster/abc123", sent["poster"]!!.jsonPrimitive.content)
    }

    /** A title or poster the sender did not give is left out; a movie's season and episode are 0, as the server reads them. */
    @Test
    fun aMovieLeavesOutWhatTheSenderDidNotGive() = runTest {
        enqueue(sentJson)
        val online = OfferOnline(addon = "addon-7", way = "watch", kind = "movie", tmdbId = 603, ref = "play:xyz")
        api.send(SendBody(deviceKey = "tv-key-2", online = online, positionMs = 0))
        val sent = json(server.takeRequest())["online"]!!.jsonObject
        assertEquals(setOf("addon", "way", "kind", "tmdbId", "season", "episode", "ref"), sent.keys)
        assertEquals(0, sent["season"]!!.jsonPrimitive.int)
        assertEquals(0, sent["episode"]!!.jsonPrimitive.int)
    }

    /** Exactly one of `item` and `online`: a body that carries both or neither cannot be built. */
    @Test
    fun aSendCarriesExactlyOneOfItemAndOnline() {
        val online = OfferOnline(addon = "a", ref = "r")
        for (build in listOf<() -> SendBody>(
            { SendBody(deviceKey = "k") },
            { SendBody(deviceKey = "k", item = OfferItem(1), online = online) },
        )) {
            try {
                build()
                fail("neither and both must be refused")
            } catch (_: IllegalArgumentException) {
            }
        }
        try {
            SendBody(deviceKey = "k", item = OfferItem(1), positionMs = -1)
            fail("a position is not negative")
        } catch (_: IllegalArgumentException) {
        }
    }

    /**
     * The server refuses a TV whose profile may not play it, with the reason in its words: the text comes
     * through whole, for the toast.
     */
    @Test
    fun aRefusalCarriesTheServersText() = runTest {
        val text = "На «Проектор» нельзя: не подходит по возрасту"
        enqueue("""{"error":"$text"}""", 403)
        try {
            api.send(SendBody(deviceKey = "tv-key-2", item = OfferItem(9), positionMs = 1000))
            fail("403 must throw")
        } catch (e: ApiException) {
            assertEquals(403, e.status)
            assertEquals(text, e.message)
        }
    }

    @Test
    fun otherRefusalsCarryTheirTextToo() = runTest {
        for ((status, text) in listOf(404 to "Устройство не найдено", 503 to "Не удалось проверить возрастной рейтинг")) {
            enqueue("""{"error":"$text"}""", status)
            try {
                api.send(SendBody(deviceKey = "k", item = OfferItem(9)))
                fail("$status must throw")
            } catch (e: ApiException) {
                assertEquals(status, e.status)
                assertEquals(text, e.message)
            }
        }
    }
}
