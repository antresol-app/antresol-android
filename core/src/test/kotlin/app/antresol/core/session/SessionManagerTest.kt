package app.antresol.core.session

import app.antresol.core.api.ApiException
import app.antresol.core.model.DeviceInfo
import app.antresol.core.model.Profile
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import okhttp3.mockwebserver.Dispatcher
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

class SessionManagerTest {
    private lateinit var server: MockWebServer
    private lateinit var baseUrl: String
    private val store = InMemorySessionStore(deviceId = "test-device-0001")

    private val admin = Profile(1, "Admin", "grad-1", hasPassword = true)
    private val kid = Profile(2, "Kiddo", "grad-4", hasPassword = false)

    @Before
    fun setUp() {
        server = MockWebServer().apply { start() }
        baseUrl = server.url("/").toString().trimEnd('/')
    }

    @After
    fun tearDown() = server.shutdown()

    private fun enqueue(body: String, code: Int = 200) =
        server.enqueue(MockResponse().setResponseCode(code).setBody(body))

    private fun TestScope.manager(platform: String = "") = SessionManager(
        store = store,
        deviceInfo = { DeviceInfo(it, "Android TV (Test)", "Test", "0.1.0", platform) },
        language = { "en" },
        scope = this,
    )

    /** Lets a 401's `/api/me` check (real network on MockWebServer) finish after [requests] requests. */
    private suspend fun TestScope.settle(manager: SessionManager, requests: Int) {
        repeat(300) {
            advanceUntilIdle()
            if (server.requestCount >= requests && !manager.checkingSession()) return
            withContext(Dispatchers.IO) { Thread.sleep(10) }
        }
        fail("the session check did not finish")
    }

    private fun signedInAdmin(token: String = "tok"): StoredSession {
        val session = StoredSession(baseUrl, "srv1", 1, token, "Admin", "grad-1")
        kotlinx.coroutines.runBlocking { store.update { it.connected(baseUrl, "srv1").signedIn(session) } }
        return session
    }

    private fun user(id: Long, name: String) =
        """{"id":$id,"name":"$name","avatar":"grad-1","hasPassword":true,"isAdmin":true}"""

    @Test
    fun emptyStoreNeedsServer() = runTest {
        val manager = manager()
        manager.restore()
        assertEquals(AuthState.NoServer, manager.state.value)
    }

    @Test
    fun connectValidatesHealthAndSetup() = runTest {
        val manager = manager()
        enqueue("""{"ok":true,"serverId":"srv1","version":"0.3.0"}""")
        enqueue("""{"needsSetup":false,"remote":false}""")
        manager.connect(baseUrl)
        assertEquals(AuthState.ChooseProfile(baseUrl, "srv1"), manager.state.value)
        assertEquals("/api/health", server.takeRequest().path)
        assertEquals("/api/setup", server.takeRequest().path)
        assertEquals("srv1", store.load().serverId)
    }

    @Test
    fun connectRejectsServerWithoutSetup() = runTest {
        val manager = manager()
        enqueue("""{"ok":true,"serverId":"srv1","version":"0.3.0"}""")
        enqueue("""{"needsSetup":true,"remote":false}""")
        try {
            manager.connect(baseUrl)
            fail("expected ServerNeedsSetupException")
        } catch (_: ServerNeedsSetupException) {
        }
        assertNull(store.load().serverUrl)
    }

    @Test
    fun signInPersistsTokenAndDeviceName() = runTest {
        val manager = manager()
        store.update { it.connected(baseUrl, "srv1") }
        manager.restore()
        enqueue("""{"token":"tok-admin","user":${user(1, "Admin")}}""")
        manager.signIn(admin, "admin123")
        val state = manager.state.value as AuthState.SignedIn
        assertEquals("tok-admin", state.session.token)
        assertEquals("tok-admin", store.load().active?.token)
        val body = server.takeRequest().body.readUtf8()
        assertTrue(body.contains("\"name\":\"Android TV (Test)\""))
        assertTrue(body.contains("\"id\":\"test-device-0001\""))
    }

    @Test
    fun restoreValidatesTokenAnd401ReturnsToProfiles() = runTest {
        store.update { it.connected(baseUrl, "srv1").signedIn(StoredSession(baseUrl, "srv1", 1, "old", "Admin", "grad-1")) }
        val manager = manager()
        enqueue("""{"error":"Sign in required"}""", 401)
        // the 401 is checked with /api/me once more: it says 401 too
        enqueue("""{"error":"Sign in required"}""", 401)
        manager.restore()
        settle(manager, 2)
        assertEquals(AuthState.ChooseProfile(baseUrl, "srv1", AuthNotice.SessionExpired), manager.state.value)
        assertNull(store.load().active)
        assertNull(store.load().tokenFor("srv1", 1))
        assertEquals("Bearer old", server.takeRequest().getHeader("Authorization"))
    }

    @Test
    fun refreshUserKeepsANewPhoto() = runTest {
        // A photo set on the web reaches the stored session on the next /api/me, so the top bar shows it
        // at once on the next launch too; removing it brings the letter back.
        store.update { it.connected(baseUrl, "srv1").signedIn(StoredSession(baseUrl, "srv1", 1, "tok", "Admin", "grad-1")) }
        val manager = manager()
        enqueue("""{"id":1,"name":"Admin","avatar":"grad-1","photo":"/api/profiles/1/photo?v=7"}""")
        manager.restore()
        assertEquals("/api/profiles/1/photo?v=7", store.load().active?.photo)
        assertEquals("/api/profiles/1/photo?v=7", (manager.state.value as AuthState.SignedIn).user?.photo)
        enqueue("""{"id":1,"name":"Admin","avatar":"grad-1"}""")
        manager.refreshUser()
        assertEquals("", store.load().active?.photo)
    }

    @Test
    fun restoreOfflineKeepsStoredSession() = runTest {
        val session = StoredSession(baseUrl, "srv1", 1, "tok", "Admin", "grad-1")
        store.update { it.connected(baseUrl, "srv1").signedIn(session) }
        server.shutdown()
        val manager = manager()
        manager.restore()
        assertEquals(AuthState.SignedIn(session, null), manager.state.value)
    }

    @Test
    fun resumeAsksForPasswordButSignsInPasswordlessProfiles() = runTest {
        val manager = manager()
        store.update { it.connected(baseUrl, "srv1") }
        manager.restore()
        assertFalse(manager.resume(admin))
        enqueue("""{"token":"tok-kid","user":${user(2, "Kiddo")}}""")
        assertTrue(manager.resume(kid))
        assertEquals("tok-kid", (manager.state.value as AuthState.SignedIn).session.token)

        // Picking the profile «Switch Profile» was opened from just goes back to it.
        manager.switchProfile()
        val asked = server.requestCount
        assertTrue(manager.resume(kid))
        assertEquals("tok-kid", (manager.state.value as AuthState.SignedIn).session.token)
        assertEquals(asked, server.requestCount)
    }

    @Test
    fun switchingBackToAPasswordlessProfileReusesItsSavedToken() = runTest {
        val manager = manager()
        store.update { it.connected(baseUrl, "srv1") }
        manager.restore()
        enqueue("""{"token":"tok-kid","user":${user(2, "Kiddo").replace("\"hasPassword\":true", "\"hasPassword\":false")}}""")
        assertTrue(manager.resume(kid))
        manager.switchProfile()
        enqueue("""{"token":"tok-admin","user":${user(1, "Admin")}}""")
        manager.signIn(admin, "secret")
        assertEquals(1L, (manager.state.value as AuthState.SignedIn).session.userId)
        // the kid token stays saved (no logout); switching to it again checks it with /api/me
        manager.switchProfile()
        enqueue(user(2, "Kiddo"))
        enqueue("", 204) // the admin token (a password profile) is revoked
        assertTrue(manager.resume(kid))
        server.takeRequest(); server.takeRequest()
        assertEquals("Bearer tok-kid", server.takeRequest().getHeader("Authorization"))
        assertEquals("tok-kid", (manager.state.value as AuthState.SignedIn).session.token)
        assertEquals("/api/logout", server.takeRequest().path)
        assertNull(store.load().tokenFor("srv1", 1))
    }

    @Test
    fun switchThenCancelKeepsTheSession() = runTest {
        val session = signedInAdmin()
        val manager = manager()
        enqueue(user(1, "Admin"))
        manager.restore()
        val signedIn = manager.state.value as AuthState.SignedIn
        manager.switchProfile()
        val chooser = manager.state.value as AuthState.ChooseProfile
        assertEquals(signedIn, chooser.switchingFrom)
        // nothing revoked or forgotten: a restart now is still signed in
        assertEquals(session, store.load().active)
        assertEquals("tok", manager.client?.token)
        assertTrue(manager.cancelSwitch())
        assertEquals(signedIn, manager.state.value)
        assertEquals(1, server.requestCount)
        assertFalse(manager.cancelSwitch())
    }

    /** The server has been asked [count] times (the slow `/api/me` is on its way, so what comes next is not before it). */
    private suspend fun awaitRequests(count: Int) {
        repeat(500) {
            if (server.requestCount >= count) return
            withContext(Dispatchers.IO) { Thread.sleep(10) }
        }
        fail("the server was not asked")
    }

    /**
     * A start that asks «Who's watching?» does not wait for a slow `/api/me`: the picker is opened over the restored session
     * while the answer is still on its way. The answer, when it comes, is kept in the session the picker is over.
     */
    private suspend fun TestScope.pickerOpenedBeforeMeAnswered(token: String): SessionManager {
        signedInAdmin(token)
        val manager = manager()
        server.enqueue(MockResponse().setResponseCode(200).setBody(user(1, "Admin")).setBodyDelay(600, TimeUnit.MILLISECONDS))
        val restoring = launch { manager.restore() }
        runCurrent()
        awaitRequests(1)
        assertNull("the answer is still on its way", (manager.state.value as AuthState.SignedIn).user)
        manager.switchProfile()
        assertNull((manager.state.value as AuthState.ChooseProfile).switchingFrom?.user)
        repeat(500) {
            if (restoring.isCompleted) return@repeat
            advanceUntilIdle()
            withContext(Dispatchers.IO) { Thread.sleep(10) }
        }
        assertTrue("restore did not finish", restoring.isCompleted)
        return manager
    }

    @Test
    fun aLateMeAnswerIsKeptInTheSessionThePickerIsOpenOver() = runTest {
        val manager = pickerOpenedBeforeMeAnswered("tok")
        val chooser = manager.state.value as AuthState.ChooseProfile
        assertEquals("Admin", chooser.switchingFrom?.user?.name)
        assertEquals(true, chooser.switchingFrom?.user?.hasPassword)
        assertTrue(manager.cancelSwitch())
        val back = manager.state.value as AuthState.SignedIn
        assertEquals("tok", back.session.token)
        assertEquals("Admin", back.user?.name)
    }

    @Test
    fun aLateMeAnswerLetsASwitchRevokeAPasswordProfileToken() = runTest {
        val manager = pickerOpenedBeforeMeAnswered("tok-admin")
        enqueue("""{"token":"tok-kid","user":${user(2, "Kiddo").replace("\"hasPassword\":true", "\"hasPassword\":false")}}""")
        enqueue("", 204)
        assertTrue(manager.resume(kid))
        assertEquals("tok-kid", (manager.state.value as AuthState.SignedIn).session.token)
        // takeRequest with a timeout: a revoke that never comes must fail the test, not hang it
        server.takeRequest(5, TimeUnit.SECONDS) // the delayed /api/me
        assertEquals("/api/auth/token", server.takeRequest(5, TimeUnit.SECONDS)?.path)
        val logout = server.takeRequest(5, TimeUnit.SECONDS)
        assertEquals("the password profile's token was not revoked", "/api/logout", logout?.path)
        assertEquals("Bearer tok-admin", logout?.getHeader("Authorization"))
        assertNull("the password profile's token stays saved", store.load().tokenFor("srv1", 1))
    }

    @Test
    fun aMeAnswerForASessionThePickerIsNoLongerOverIsDropped() = runTest {
        signedInAdmin("tok-admin")
        val manager = manager()
        server.enqueue(MockResponse().setResponseCode(200).setBody(user(1, "Admin")).setBodyDelay(600, TimeUnit.MILLISECONDS))
        server.enqueue(MockResponse().setResponseCode(200).setBody("""{"token":"tok-kid","user":${user(2, "Kiddo")}}"""))
        val restoring = launch { manager.restore() }
        runCurrent()
        awaitRequests(1)
        manager.switchProfile()
        // another profile signs in before the slow answer: the answer is not the new session's
        manager.signIn(Profile(2, "Kiddo", "grad-4"), null)
        repeat(500) {
            if (restoring.isCompleted) return@repeat
            advanceUntilIdle()
            withContext(Dispatchers.IO) { Thread.sleep(10) }
        }
        assertTrue(restoring.isCompleted)
        val now = manager.state.value as AuthState.SignedIn
        assertEquals("tok-kid", now.session.token)
        assertEquals("the slow answer was Admin's, not the new session's", "Kiddo", now.user?.name)
    }

    @Test
    fun wrongPasswordWhileSwitchingKeepsTheSession() = runTest {
        val session = signedInAdmin()
        val manager = manager()
        enqueue(user(1, "Admin"))
        manager.restore()
        manager.switchProfile()
        enqueue("""{"error":"Wrong password"}""", 401)
        try {
            manager.signIn(Profile(3, "Other", "grad-2", hasPassword = true), "nope")
            fail("expected ApiException")
        } catch (e: ApiException) {
            assertTrue(e.isUnauthorized)
        }
        assertEquals(session, store.load().active)
        assertTrue(manager.cancelSwitch())
        assertEquals("tok", (manager.state.value as AuthState.SignedIn).session.token)
    }

    @Test
    fun switchingToAnotherProfileRevokesAPasswordProfileToken() = runTest {
        signedInAdmin("tok-admin")
        val manager = manager()
        enqueue(user(1, "Admin"))
        manager.restore()
        manager.switchProfile()
        enqueue("""{"token":"tok-kid","user":${user(2, "Kiddo")}}""")
        enqueue("", 204)
        assertTrue(manager.resume(kid))
        assertEquals("tok-kid", (manager.state.value as AuthState.SignedIn).session.token)
        server.takeRequest() // restore's /api/me
        assertEquals("/api/auth/token", server.takeRequest().path)
        val logout = server.takeRequest()
        assertEquals("/api/logout", logout.path)
        assertEquals("Bearer tok-admin", logout.getHeader("Authorization"))
        assertNull(store.load().tokenFor("srv1", 1))
        assertEquals("tok-kid", store.load().active?.token)
    }

    @Test
    fun a401ElsewhereSignsOutOnlyWhenMeSays401() = runTest {
        val session = signedInAdmin()
        val manager = manager()
        enqueue(user(1, "Admin"))
        manager.restore()
        enqueue("""{"error":"nope"}""", 401)
        enqueue(user(1, "Admin"))
        try {
            manager.requireClient().devices()
            fail("expected ApiException")
        } catch (e: ApiException) {
            assertTrue(e.isUnauthorized)
        }
        settle(manager, 3)
        assertTrue(manager.state.value is AuthState.SignedIn)
        assertEquals(session, store.load().active)
        // now /api/me answers 401 as well: the session has expired
        enqueue("""{"error":"nope"}""", 401)
        enqueue("""{"error":"Sign in required"}""", 401)
        try {
            manager.requireClient().devices()
        } catch (_: ApiException) {
        }
        settle(manager, 5)
        assertEquals(AuthState.ChooseProfile(baseUrl, "srv1", AuthNotice.SessionExpired), manager.state.value)
        assertNull(store.load().active)
    }

    @Test
    fun wrongPasswordStaysOnProfiles() = runTest {
        val manager = manager()
        store.update { it.connected(baseUrl, "srv1") }
        manager.restore()
        enqueue("""{"error":"Wrong password"}""", 401)
        try {
            manager.signIn(admin, "nope")
            fail("expected ApiException")
        } catch (e: ApiException) {
            assertTrue(e.isUnauthorized)
        }
        assertTrue(manager.state.value is AuthState.ChooseProfile)
    }

    @Test
    fun signOutForgetsTokenEvenOffline() = runTest {
        val session = StoredSession(baseUrl, "srv1", 1, "tok", "Admin", "grad-1")
        store.update { it.connected(baseUrl, "srv1").signedIn(session) }
        val manager = manager()
        enqueue(user(1, "Admin"))
        manager.restore()
        enqueue("", 204)
        manager.signOut()
        assertEquals(AuthState.ChooseProfile(baseUrl, "srv1"), manager.state.value)
        assertNull(store.load().tokenFor("srv1", 1))
        manager.changeServer()
        assertEquals(AuthState.NoServer, manager.state.value)
        assertNull(store.load().serverUrl)
    }

    // region platform: the token tells the server what the app runs on

    /** What `PATCH /api/me/device` answers now; the other paths answer from [serve]. */
    @Volatile
    private var patchStatus = 204
    private val patchRequests = java.util.Collections.synchronizedList(mutableListOf<RecordedRequest>())

    /** `/api/me` and `/api/auth/token` answer whenever asked; the platform call is recorded and answered with [patchStatus]. */
    private fun serve(signedInAs: Long = 1, token: String = "tok-new") {
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse = when {
                request.method == "PATCH" && request.path == "/api/me/device" -> {
                    patchRequests += request
                    MockResponse().setResponseCode(patchStatus).setBody(if (patchStatus == 204) "" else """{"error":"no"}""")
                }
                request.path == "/api/auth/token" -> MockResponse().setBody("""{"token":"$token","user":${user(signedInAs, "Admin")}}""")
                request.path == "/api/me" -> MockResponse().setBody(user(signedInAs, "Admin"))
                else -> MockResponse().setResponseCode(404)
            }
        }
        patchRequests.clear()
    }

    /** Lets the platform call (real network on MockWebServer) that [restore] or a sign-in started finish. */
    private suspend fun TestScope.settlePlatform(manager: SessionManager) {
        repeat(300) {
            advanceUntilIdle()
            if (!manager.reportingPlatform()) return
            withContext(Dispatchers.IO) { Thread.sleep(10) }
        }
        fail("the platform call did not finish")
    }

    @Test
    fun signInBodyCarriesThePlatform() = runTest {
        serve()
        val manager = manager(DeviceInfo.ANDROID_TV)
        store.update { it.connected(baseUrl, "srv1") }
        manager.restore()
        manager.signIn(kid, null)
        val body = server.takeRequest().body.readUtf8()
        assertTrue(body, body.contains("\"platform\":\"androidtv\""))
        settlePlatform(manager)
    }

    @Test
    fun aTokenFromBeforeTheUpdateTellsThePlatformOnce() = runTest {
        serve()
        store.update { it.connected(baseUrl, "srv1").signedIn(StoredSession(baseUrl, "srv1", 1, "old-tok", "Admin", "grad-1")) }
        assertFalse(store.load().isPlatformReported("srv1", 1))
        val manager = manager(DeviceInfo.ANDROID_TV)
        manager.restore()
        settlePlatform(manager)

        assertEquals(1, patchRequests.size)
        val patch = patchRequests.single()
        assertEquals("Bearer old-tok", patch.getHeader("Authorization"))
        assertEquals("""{"platform":"androidtv"}""", patch.body.readUtf8())
        assertTrue(store.load().isPlatformReported("srv1", 1))

        // the next starts: a new manager over the same store, and a sign-in of the same profile; no more calls
        val again = manager(DeviceInfo.ANDROID_TV)
        again.restore()
        settlePlatform(again)
        again.switchProfile()
        again.signIn(admin, "admin123")
        settlePlatform(again)
        assertEquals("sent once, not again after success", 1, patchRequests.size)
        assertTrue(again.state.value is AuthState.SignedIn)
    }

    @Test
    fun anOlderServerIsSilentlyLeftAloneAndAskedAgainAtTheNextStart() = runTest {
        for (status in listOf(404, 405)) {
            store.update { SessionState().connected(baseUrl, "srv1").signedIn(StoredSession(baseUrl, "srv1", 1, "tok", "Admin", "grad-1")) }
            patchStatus = status
            serve()
            val manager = manager(DeviceInfo.ANDROID_TV)
            manager.restore()
            settlePlatform(manager)
            assertTrue("$status: the app goes on", manager.state.value is AuthState.SignedIn)
            assertFalse("$status: no flag", store.load().isPlatformReported("srv1", 1))
            assertEquals(1, patchRequests.size)

            val next = manager(DeviceInfo.ANDROID_TV)
            next.restore()
            settlePlatform(next)
            assertEquals("$status: asked again at the next start", 2, patchRequests.size)

            patchStatus = 204 // the server was updated
            val updated = manager(DeviceInfo.ANDROID_TV)
            updated.restore()
            settlePlatform(updated)
            assertEquals(3, patchRequests.size)
            assertTrue(store.load().isPlatformReported("srv1", 1))
        }
    }

    @Test
    fun aFailedCallLeavesTheFlagUnsetAndTheSessionAlone() = runTest {
        for (status in listOf(401, 500, 503)) {
            store.update { SessionState().connected(baseUrl, "srv1").signedIn(StoredSession(baseUrl, "srv1", 1, "tok", "Admin", "grad-1")) }
            patchStatus = status
            serve()
            val manager = manager(DeviceInfo.ANDROID_TV)
            manager.restore()
            settlePlatform(manager)
            assertFalse("$status", store.load().isPlatformReported("srv1", 1))
            assertTrue("$status: a 401 here must not end the session", manager.state.value is AuthState.SignedIn)
            assertEquals("tok", store.load().active?.token)
        }
    }

    @Test
    fun anAppThatNamesNoPlatformSendsNothing() = runTest {
        serve()
        store.update { it.connected(baseUrl, "srv1").signedIn(StoredSession(baseUrl, "srv1", 1, "tok", "Admin", "grad-1")) }
        val manager = manager(platform = "")
        manager.restore()
        settlePlatform(manager)
        assertEquals(0, patchRequests.size)
        assertFalse(store.load().isPlatformReported("srv1", 1))
    }

    @Test
    fun aSavedTokenOfAnotherProfileTellsItsOwnToken() = runTest {
        // «Switch Profile» into a passwordless profile whose saved token is older than the app's platform field.
        serve(signedInAs = 2)
        val adminSession = StoredSession(baseUrl, "srv1", 1, "tok-admin", "Admin", "grad-1")
        val kidSession = StoredSession(baseUrl, "srv1", 2, "tok-kid", "Kiddo", "grad-4")
        store.update { it.connected(baseUrl, "srv1").signedIn(kidSession).signedIn(adminSession) }
        store.update { it.platformReported("srv1", 1) }
        val manager = manager(DeviceInfo.ANDROID_TV)
        manager.restore()
        settlePlatform(manager)
        assertEquals("the admin's token already said it", 0, patchRequests.size)
        manager.switchProfile()
        assertTrue(manager.resume(kid))
        settlePlatform(manager)
        assertEquals(1, patchRequests.size)
        assertEquals("Bearer tok-kid", patchRequests.single().getHeader("Authorization"))
        assertTrue(store.load().isPlatformReported("srv1", 2))
    }

    @Test
    fun callsAtTheSameTimeSendOneRequest() = runTest {
        serve()
        val session = StoredSession(baseUrl, "srv1", 1, "tok", "Admin", "grad-1")
        store.update { it.connected(baseUrl, "srv1").signedIn(session) }
        val manager = manager(DeviceInfo.ANDROID_TV)
        val first = async { manager.reportPlatformIfNeeded(session) }
        val second = async { manager.reportPlatformIfNeeded(session) }
        assertTrue(first.await() != second.await())
        assertEquals(1, patchRequests.size)
    }

    // endregion
}
