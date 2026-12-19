package app.antresol.core.together

import app.antresol.core.api.AntresolClient
import app.antresol.core.api.ApiException
import app.antresol.core.api.ServerLanguage
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.decodeFromJsonElement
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

    private fun json(state: TogetherState): String = AntresolClient.json.encodeToString(TogetherState.serializer(), state)

    private fun assertAsksAs(request: RecordedRequest, method: String, path: String) {
        assertEquals(method, request.method)
        assertEquals(path, request.path)
        assertEquals("Bearer tok", request.getHeader("Authorization"))
    }

    /**
     * What the server writes, kept in `api-samples/together-*.json` (the same files are in the iOS app's tests): the
     * session of Мама (profile 2) who asked Дядя (profile 3) to watch Шрек (title 42).
     */
    private fun sample(name: String): String =
        requireNotNull(javaClass.classLoader.getResource("api-samples/$name.json")) { "$name missing" }.readText()

    private val mama = TogetherProfile(2, "Мама", "grad-1", "/api/profiles/2/photo?v=3")
    private val shrek = TogetherItem(42, "Шрек", "/api/images/0123456789abcdef0123456789abcdef01234567.jpg")

    /** The state a session starts with: the title, paused at 0, by the host, seq 0. */
    private val startState = TogetherState(42, 0.0, 1.0, false, 1_797_541_200_000, 2, 0)

    /** The state Мама put at seq 2. */
    private val heldState = TogetherState(42, 120.5, 1.0, true, 1_797_541_260_000, 2, 2)

    /** Our own state to offer: seq 3, a little further on. */
    private val state = TogetherState(42, 130.0, 1.0, true, 1_797_541_270_000, 3, 3)

    /** The members of the session before and after Дядя's join. */
    private fun members(papa: String) = listOf(
        TogetherMember(2, "Мама", "grad-1", "/api/profiles/2/photo?v=3", TogetherStatus.JOINED),
        TogetherMember(3, "Дядя", "grad-3", "", papa),
    )

    private fun assertView(view: TogetherSessionView, from: TogetherProfile?, papa: String, state: TogetherState, serverMs: Long) {
        assertEquals(9L, view.id)
        assertEquals(shrek, view.item)
        assertEquals(mama, view.host)
        assertEquals(from, view.from)
        assertEquals(members(papa), view.members)
        assertEquals(state, view.state)
        assertEquals(serverMs, view.serverMs)
    }

    /** The host's view of the session just made (`POST /api/me/together`, `GET /api/me/together/{id}`). */
    private fun assertHostView(view: TogetherSessionView) =
        assertView(view, null, TogetherStatus.INVITED, startState, 1_797_541_200_321)

    /** Дядя's view of it while the invitation stands: the same, and who asked. */
    private fun assertInvitedView(view: TogetherSessionView) =
        assertView(view, mama, TogetherStatus.INVITED, startState, 1_797_541_200_654)

    // config

    @Test
    fun configSaysWhetherTheVoiceServiceIsThere() = runTest {
        enqueue(sample("together-config"))
        val config = api.config()
        assertTrue(config.available)
        assertNull(config.admin)
        assertAsksAs(server.takeRequest(), "GET", "/api/me/together/config")
    }

    @Test
    fun configGivesAnAdminTheComposeBlockAndTheReason() = runTest {
        enqueue(sample("together-config-admin-down"))
        val config = api.config()
        assertFalse(config.available)
        assertTrue(config.admin!!.block.startsWith("# The voice service, beside the Antresol service in the compose file:\n  together-voice:\n"))
        assertTrue(config.admin!!.block.contains("image: livekit/livekit-server:v1.14.1"))
        assertEquals("Голосовой сервис не отвечает", config.admin?.reason)
    }

    @Test
    fun anAdminOfAServerWhoseVoiceServiceAnswersGetsNoReason() = runTest {
        enqueue(sample("together-config-admin"))
        val config = api.config()
        assertTrue(config.available)
        assertEquals("", config.admin?.reason)
        assertTrue(config.admin!!.block.contains("VAULT_TOGETHER_RTC_URL: http://host.docker.internal:7880"))
    }

    // The voice's report goes as the server's validator takes it: its field names, nothing unread, no unknown field.
    @Test
    fun theVoiceDiagIsPostedWithOnlyWhatWasRead() = runTest {
        enqueue("", 204)
        api.diag(
            9,
            VoiceDiag(
                input = "builtin_mic",
                out = "builtin_speaker",
                mode = "in_communication",
                vp = "hw",
                echoIn = true,
                rate = 48_000.0,
                voices = listOf(VoiceDiagIn(jbMs = 40.5, e2eMs = 150.0)),
            ),
        )
        val request = server.takeRequest()
        assertAsksAs(request, "POST", "/api/me/together/9/diag")
        val body = json(request)
        assertEquals("android", body["platform"]!!.jsonPrimitive.content)
        assertEquals("builtin_mic", body["in"]!!.jsonPrimitive.content)
        assertEquals("builtin_speaker", body["out"]!!.jsonPrimitive.content)
        assertEquals("true", body["echoIn"]!!.jsonPrimitive.content)
        val voice = Json.decodeFromJsonElement<List<JsonObject>>(body.getValue("voices")).single()
        assertEquals(setOf("jbMs", "e2eMs"), voice.keys)
        assertEquals(
            setOf("platform", "in", "out", "mode", "vp", "echoIn", "rate", "voices"),
            body.keys,
        )
    }

    @Test
    fun aTooFrequentVoiceDiagIsRefusedWithTheServersWait() = runTest {
        enqueue("""{"error":"Слишком часто"}""", 429)
        try {
            api.diag(9, VoiceDiag())
            fail("a 429 is an error")
        } catch (e: ApiException) {
            assertEquals(429, e.status)
        }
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
        enqueue(sample("together-people"))
        val people = api.people(42)
        assertEquals(
            listOf(
                TogetherPerson(3, "Дядя", "grad-3", "", isKid = false, ok = true),
                TogetherPerson(5, "Мара", "grad-4", "/api/profiles/5/photo?v=2", isKid = false, ok = true),
                TogetherPerson(4, "Вася", "grad-2", "", isKid = true, ok = false, reason = "не подходит по возрасту"),
            ),
            people,
        )
        assertNull(people[0].reason)
        assertAsksAs(server.takeRequest(), "GET", "/api/me/together/people?item=42")
    }

    // create

    @Test
    fun createSendsTheTitleAndTheInvitedAndReadsTheSession() = runTest {
        enqueue(sample("together-session"), 201)
        assertHostView(api.create(42, listOf(3)))
        val request = server.takeRequest()
        assertAsksAs(request, "POST", "/api/me/together")
        assertTrue(request.getHeader("Content-Type")!!.startsWith("application/json"))
        val body = json(request)
        assertEquals(setOf("itemId", "invite"), body.keys)
        assertEquals(42L, body.getValue("itemId").jsonPrimitive.long)
        assertEquals("[3]", body.getValue("invite").toString())
    }

    @Test
    fun aRefusedCreateCarriesTheServersText() = runTest {
        enqueue("""{"error":"Позвать «Вася» нельзя: не подходит по возрасту"}""", 403)
        try {
            api.create(42, listOf(4))
            fail("a 403 must throw")
        } catch (e: ApiException) {
            assertEquals(403, e.status)
            assertEquals("Позвать «Вася» нельзя: не подходит по возрасту", e.message)
        }
    }

    @Test
    fun aCreateOfTooManyIsRefusedWith409() = runTest {
        enqueue("""{"error":"В сеансе не больше четырёх участников"}""", 409)
        try {
            api.create(42, listOf(3, 4, 5, 6))
            fail("a 409 must throw")
        } catch (e: ApiException) {
            assertEquals(409, e.status)
            assertEquals("В сеансе не больше четырёх участников", e.message)
        }
    }

    @Test
    fun aServerWithoutAVoiceServiceRefusesWith503() = runTest {
        enqueue("""{"error":"Голосовой сервис не настроен"}""", 503)
        try {
            api.create(42, listOf(3))
            fail("a 503 must throw")
        } catch (e: ApiException) {
            assertEquals(503, e.status)
            assertEquals("Голосовой сервис не настроен", e.message)
        }
    }

    // sessions

    @Test
    fun aSessionIsReadWithItsMembersAndHeldState() = runTest {
        enqueue(sample("together-session"))
        assertHostView(api.session(9))
        assertAsksAs(server.takeRequest(), "GET", "/api/me/together/9")
    }

    @Test
    fun anInvitedProfileSeesWhoAskedIt() = runTest {
        enqueue(sample("together-session-invited"))
        assertInvitedView(api.session(9))
    }

    @Test
    fun aTitleTheProfileMayNotSeeComesWithoutText() = runTest {
        enqueue("""{"id":9,"item":{"id":42,"title":"","poster":""},"host":{"id":2,"name":"Мама","avatar":"grad-1"},"members":[],"state":${json(startState)},"serverMs":5}""")
        assertEquals(TogetherItem(42, "", ""), api.session(9).item)
    }

    @Test
    fun mineListsTheSessionsForTheBanner() = runTest {
        enqueue(sample("together-sessions"))
        val sessions = api.mine()
        assertEquals(listOf(9L, 12L), sessions.map { it.id })
        assertInvitedView(sessions[0])
        assertEquals(mama, sessions[0].from)
        assertNull(sessions[1].from)
        assertEquals(listOf(TogetherStatus.JOINED, TogetherStatus.JOINED), sessions[1].members.map { it.status })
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
        enqueue(sample("together-join"))
        val join = api.join(9)
        assertView(join.session, null, TogetherStatus.JOINED, heldState, 1_797_541_261_000)
        assertEquals("https://antresol.example/api/together/rtc", join.rtc.url)
        assertEquals("token-example", join.rtc.token)
        val request = server.takeRequest()
        assertAsksAs(request, "POST", "/api/me/together/9/join")
        assertEquals(0L, request.bodySize)
    }

    @Test
    fun aFullSessionRefusesTheJoinWith409() = runTest {
        enqueue("""{"error":"Сеанс заполнен"}""", 409)
        try {
            api.join(9)
            fail("a 409 must throw")
        } catch (e: ApiException) {
            assertEquals(409, e.status)
            assertEquals("Сеанс заполнен", e.message)
        }
    }

    @Test
    fun anOldInvitationRefusesTheJoinWith410() = runTest {
        enqueue("""{"error":"Приглашение устарело"}""", 410)
        try {
            api.join(9)
            fail("a 410 must throw")
        } catch (e: ApiException) {
            assertEquals(410, e.status)
            assertEquals("Приглашение устарело", e.message)
        }
    }

    @Test
    fun aTitleTheProfileMayNotWatchRefusesTheJoinWith403() = runTest {
        enqueue("""{"error":"Этот тайтл вам недоступен: не подходит по возрасту"}""", 403)
        try {
            api.join(9)
            fail("a 403 must throw")
        } catch (e: ApiException) {
            assertEquals(403, e.status)
            assertEquals("Этот тайтл вам недоступен: не подходит по возрасту", e.message)
        }
    }

    @Test
    fun leaveAndDeclineAnswerWithoutABody() = runTest {
        enqueue(code = 204)
        api.leave(9)
        enqueue(code = 204)
        api.decline(9)
        assertAsksAs(server.takeRequest(), "POST", "/api/me/together/9/leave")
        assertAsksAs(server.takeRequest(), "POST", "/api/me/together/9/decline")
    }

    @Test
    fun aJoinedProfileCannotDeclineWith409() = runTest {
        enqueue("""{"error":"Вы уже в сеансе"}""", 409)
        try {
            api.decline(9)
            fail("a 409 must throw")
        } catch (e: ApiException) {
            assertEquals(409, e.status)
            assertEquals("Вы уже в сеансе", e.message)
        }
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
        // the server answers 200 with the state it holds: the profile that put it is `by`, the seq is the one sent
        enqueue(sample("together-state"))
        val result = api.putState(9, heldState.copy(by = 0))
        assertEquals(TogetherStateResult.Accepted(heldState), result)
        val request = server.takeRequest()
        assertAsksAs(request, "PUT", "/api/me/together/9/state")
        val body = json(request)
        assertEquals(setOf("itemId", "position", "rate", "playing", "atMs", "by", "seq"), body.keys)
        assertEquals(2L, body.getValue("seq").jsonPrimitive.long)
        assertEquals(42L, body.getValue("itemId").jsonPrimitive.long)
        assertEquals(1_797_541_260_000, body.getValue("atMs").jsonPrimitive.long)
    }

    @Test
    fun aStaleStateComesBackWithTheServersOwn() = runTest {
        enqueue(sample("together-state-stale"), 409)
        val result = api.putState(9, state.copy(seq = 1))
        assertTrue(result is TogetherStateResult.Stale)
        assertEquals(heldState, result.state)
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

    @Test
    fun anInvitedProfileMayNotPutAState() = runTest {
        enqueue("""{"error":"Вы не в сеансе"}""", 403)
        try {
            api.putState(9, state)
            fail("a 403 must throw")
        } catch (e: ApiException) {
            assertEquals(403, e.status)
            assertEquals("Вы не в сеансе", e.message)
        }
    }

    // clock

    @Test
    fun clockIsTheServersMilliseconds() = runTest {
        enqueue(sample("together-clock"))
        assertEquals(1_797_541_200_123, api.clock())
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
