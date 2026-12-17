package app.antresol.core.together

import app.antresol.core.api.AntresolClient
import app.antresol.core.api.ApiException
import app.antresol.core.api.ServerLanguage
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test

/** The calls of «Смотреть вместе» against the answers the server writes. */
class TogetherApiTest {
    private lateinit var server: MockWebServer
    private lateinit var api: TogetherApi
    private val unauthorized = mutableListOf<String>()

    @Before
    fun setUp() {
        server = MockWebServer().apply { start() }
        val client = AntresolClient(
            server.url("/").toString(),
            language = { ServerLanguage.RU },
            token = "tok",
            onUnauthorized = { unauthorized += it },
        )
        api = client.togetherApi()
    }

    @After
    fun tearDown() = server.shutdown()

    private fun enqueue(body: String = "", code: Int = 200) {
        server.enqueue(MockResponse().setResponseCode(code).setBody(body))
    }

    private fun json(request: RecordedRequest): JsonObject = Json.parseToJsonElement(request.body.readUtf8()).jsonObject

    private fun assertAsksAs(request: RecordedRequest, method: String, path: String) {
        assertEquals(method, request.method)
        assertEquals(path, request.path)
        assertEquals("Bearer tok", request.getHeader("Authorization"))
    }

    private val stateJson = """{"itemId":42,"position":61.5,"rate":1,"playing":true,"atMs":1700000000123,"by":2,"seq":5}"""
    private val state = TogetherState(42, 61.5, 1.0, true, 1_700_000_000_123, 2, 5)

    private val viewJson = """
        {"id":9,"item":{"id":42,"title":"Фильм","poster":"p/42.jpg"},
         "host":{"id":2,"name":"Алекс","avatar":"grad-1","photo":"/api/profiles/2/photo?v=3"},
         "members":[{"id":2,"name":"Алекс","avatar":"grad-1","status":"joined"},
                    {"id":3,"name":"Мария","avatar":"grad-4","photo":"","status":"invited"}],
         "state":$stateJson,"serverMs":1700000000999}
    """.trimIndent()

    private fun assertView(view: TogetherSessionView) {
        assertEquals(9L, view.id)
        assertEquals(TogetherItem(42, "Фильм", "p/42.jpg"), view.item)
        assertEquals(TogetherProfile(2, "Алекс", "grad-1", "/api/profiles/2/photo?v=3"), view.host)
        assertEquals(listOf(2L, 3L), view.members.map { it.id })
        assertEquals(listOf(TogetherStatus.JOINED, TogetherStatus.INVITED), view.members.map { it.status })
        assertEquals("Мария", view.members[1].name)
        assertEquals(state, view.state)
        assertEquals(1_700_000_000_999, view.serverMs)
    }

    // config

    @Test
    fun configSaysWhetherTheVoiceServiceIsThere() = runTest {
        enqueue("""{"available":true}""")
        val config = api.config()
        assertTrue(config.available)
        assertNull(config.admin)
        assertAsksAs(server.takeRequest(), "GET", "/api/me/together/config")
    }

    @Test
    fun configGivesAnAdminTheComposeBlockAndTheReason() = runTest {
        enqueue("""{"available":false,"admin":{"block":"services:\n  together-voice: {}","reason":"no answer"}}""")
        val config = api.config()
        assertFalse(config.available)
        assertEquals("services:\n  together-voice: {}", config.admin?.block)
        assertEquals("no answer", config.admin?.reason)
    }

    @Test
    fun aServerWithoutTheFeatureIsNotAvailable() = runTest {
        for (status in listOf(404, 405)) {
            enqueue("""{"error":"not found"}""", status)
            assertFalse(api.config().available)
        }
    }

    // people

    @Test
    fun peopleAreListedForATitleWithTheReasonsOfTheGreyOnes() = runTest {
        enqueue(
            """[{"id":3,"name":"Мария","avatar":"grad-4","photo":"","isKid":false,"ok":true},
                {"id":4,"name":"Саша","avatar":"grad-2","photo":"/api/profiles/4/photo","isKid":true,"ok":false,"reason":"не подходит по возрасту"}]""",
        )
        val people = api.people(42)
        assertEquals(listOf(3L, 4L), people.map { it.id })
        assertTrue(people[0].ok)
        assertNull(people[0].reason)
        assertFalse(people[0].isKid)
        assertFalse(people[1].ok)
        assertTrue(people[1].isKid)
        assertEquals("не подходит по возрасту", people[1].reason)
        assertEquals("/api/profiles/4/photo", people[1].photo)
        assertAsksAs(server.takeRequest(), "GET", "/api/me/together/people?item=42")
    }

    // create

    @Test
    fun createSendsTheTitleAndTheInvitedAndReadsTheSession() = runTest {
        enqueue(viewJson, 201)
        assertView(api.create(42, listOf(3, 4)))
        val request = server.takeRequest()
        assertAsksAs(request, "POST", "/api/me/together")
        assertTrue(request.getHeader("Content-Type")!!.startsWith("application/json"))
        val body = json(request)
        assertEquals(setOf("itemId", "invite"), body.keys)
        assertEquals(42L, body.getValue("itemId").jsonPrimitive.long)
        assertEquals("[3,4]", body.getValue("invite").toString())
    }

    @Test
    fun aRefusedCreateCarriesTheServersText() = runTest {
        enqueue("""{"error":"Саше нельзя: не подходит по возрасту"}""", 403)
        try {
            api.create(42, listOf(4))
            fail("a 403 must throw")
        } catch (e: ApiException) {
            assertEquals(403, e.status)
            assertEquals("Саше нельзя: не подходит по возрасту", e.message)
        }
    }

    // sessions

    @Test
    fun theHostMayComeAsABareIdAndItemFieldsMayBeMissing() = runTest {
        enqueue("""{"id":9,"host":2,"item":{"id":42},"members":[],"state":$stateJson,"serverMs":5}""")
        val view = api.session(9)
        assertEquals(TogetherProfile(id = 2), view.host)
        assertEquals(TogetherItem(id = 42), view.item)
        assertAsksAs(server.takeRequest(), "GET", "/api/me/together/9")
    }

    @Test
    fun sessionWithoutAStateCarriesTheDefault() = runTest {
        enqueue("""{"id":9,"serverMs":5,"state":null,"host":null}""")
        val view = api.session(9)
        assertEquals(TogetherState(), view.state)
        assertEquals(TogetherProfile(), view.host)
    }

    @Test
    fun mineListsTheSessionsForTheBanner() = runTest {
        enqueue("[$viewJson,$viewJson]")
        val sessions = api.mine()
        assertEquals(2, sessions.size)
        assertView(sessions[0])
        assertAsksAs(server.takeRequest(), "GET", "/api/me/together")
    }

    @Test
    fun noSessionsIsAnEmptyList() = runTest {
        enqueue("[]")
        assertTrue(api.mine().isEmpty())
    }

    // join, leave, decline, invite

    @Test
    fun joinGivesTheSessionAndTheVoiceRoom() = runTest {
        enqueue("""{"session":$viewJson,"rtc":{"url":"https://example.test/api/together/rtc","token":"jwt.part.sig"}}""")
        val join = api.join(9)
        assertView(join.session)
        assertEquals(TogetherRtc("https://example.test/api/together/rtc", "jwt.part.sig"), join.rtc)
        val request = server.takeRequest()
        assertAsksAs(request, "POST", "/api/me/together/9/join")
        assertEquals(0L, request.bodySize)
    }

    @Test
    fun aFullSessionRefusesTheJoinWith409() = runTest {
        enqueue("""{"error":"Все места заняты"}""", 409)
        try {
            api.join(9)
            fail("a 409 must throw")
        } catch (e: ApiException) {
            assertEquals(409, e.status)
            assertEquals("Все места заняты", e.message)
        }
    }

    @Test
    fun leaveAndDeclineAnswerWithoutABody() = runTest {
        enqueue(code = 204)
        api.leave(9)
        enqueue("{}")
        api.decline(9)
        assertAsksAs(server.takeRequest(), "POST", "/api/me/together/9/leave")
        assertAsksAs(server.takeRequest(), "POST", "/api/me/together/9/decline")
    }

    @Test
    fun inviteSendsTheUsers() = runTest {
        enqueue(code = 204)
        api.invite(9, listOf(5, 6))
        val request = server.takeRequest()
        assertAsksAs(request, "POST", "/api/me/together/9/invite")
        val body = json(request)
        assertEquals(setOf("users"), body.keys)
        assertEquals("[5,6]", body.getValue("users").toString())
    }

    // state

    @Test
    fun aStateTheServerKeptComesBackAsAccepted() = runTest {
        enqueue(stateJson)
        val result = api.putState(9, state)
        assertEquals(TogetherStateResult.Accepted(state), result)
        val request = server.takeRequest()
        assertAsksAs(request, "PUT", "/api/me/together/9/state")
        val body = json(request)
        assertEquals(setOf("itemId", "position", "rate", "playing", "atMs", "by", "seq"), body.keys)
        assertEquals(5L, body.getValue("seq").jsonPrimitive.long)
        assertEquals(1_700_000_000_123, body.getValue("atMs").jsonPrimitive.long)
    }

    @Test
    fun anAnswerWithoutABodyKeepsTheStateAsSent() = runTest {
        enqueue(code = 204)
        assertEquals(TogetherStateResult.Accepted(state), api.putState(9, state))
    }

    @Test
    fun aStaleStateComesBackWithTheServersOwn() = runTest {
        enqueue("""{"itemId":42,"position":70.0,"rate":1,"playing":false,"atMs":1700000001000,"by":3,"seq":6}""", 409)
        val result = api.putState(9, state)
        assertTrue(result is TogetherStateResult.Stale)
        assertEquals(6L, result.state.seq)
        assertEquals(3L, result.state.by)
        assertFalse(result.state.playing)
    }

    @Test
    fun a409ThatIsNoStateIsAnError() = runTest {
        enqueue("""{"error":"Сеанс закрыт"}""", 409)
        try {
            api.putState(9, state)
            fail("a 409 with an error text must throw")
        } catch (e: ApiException) {
            assertEquals(409, e.status)
            assertEquals("Сеанс закрыт", e.message)
        }
    }

    // clock

    @Test
    fun clockIsTheServersMilliseconds() = runTest {
        enqueue("""{"serverMs":1700000000555}""")
        assertEquals(1_700_000_000_555, api.clock())
        assertAsksAs(server.takeRequest(), "GET", "/api/me/together/clock")
    }

    @Test
    fun sampleClockTakesTheDevicesClockBeforeAndAfter() = runTest {
        enqueue("""{"serverMs":5000}""")
        val times = ArrayDeque(listOf(1_000L, 1_080L))
        val sample = api.sampleClock { times.removeFirst() }
        assertEquals(ClockSample(sentMs = 1_000, serverMs = 5_000, recvMs = 1_080), sample)
        assertEquals(3_960.0, estimateOffset(listOf(sample)), 1e-9)
    }

    // errors

    @Test
    fun aRefusedTokenIsReportedAsTheClientsOwnCallsDo() = runTest {
        enqueue("""{"error":"unauthorized"}""", 401)
        try {
            api.mine()
            fail("a 401 must throw")
        } catch (e: ApiException) {
            assertTrue(e.isUnauthorized)
        }
        assertEquals(listOf("tok"), unauthorized)
    }

    @Test
    fun aBodyThatIsNotTheExpectedJsonIsAnApiException() = runTest {
        enqueue("<html>captive portal</html>")
        try {
            api.session(9)
            fail("an unreadable body must throw")
        } catch (e: ApiException) {
            assertEquals(200, e.status)
            assertNotNull(e.message)
        }
    }
}
