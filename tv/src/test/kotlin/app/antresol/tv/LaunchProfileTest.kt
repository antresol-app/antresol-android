package app.antresol.tv

import app.antresol.core.model.DeviceInfo
import app.antresol.core.session.AuthState
import app.antresol.core.session.InMemorySessionStore
import app.antresol.core.session.SessionManager
import app.antresol.core.session.StoredSession
import app.antresol.tv.settings.LaunchProfilePolicy
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * «Спрашивать профиль при запуске»: the rule (every combination), and the start of the app against a server that
 * answers `/api/me`: the picker opens over the restored profile with its session kept, and Cancel returns to it.
 */
class LaunchProfileTest {
    private lateinit var server: MockWebServer
    private lateinit var baseUrl: String
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val store = InMemorySessionStore(deviceId = "test-tv-device-0001")

    @Before
    fun setUp() {
        server = MockWebServer().apply { start() }
        baseUrl = server.url("/").toString().trimEnd('/')
    }

    @After
    fun tearDown() {
        scope.cancel()
        server.shutdown()
    }

    private fun manager() = SessionManager(
        store = store,
        deviceInfo = { DeviceInfo(it, "Android TV (Test)", "Test", "0.1.0") },
        language = { "en" },
        scope = scope,
    )

    private fun me(id: Int, name: String) = """{"id":$id,"name":"$name","avatar":"grad-1","hasPassword":false}"""

    private fun saved(token: String = "tok") {
        val session = StoredSession(baseUrl, "srv1", 1, token, "Anna", "grad-1")
        runBlocking { store.update { it.connected(baseUrl, "srv1").signedIn(session) } }
    }

    private fun ask(manager: SessionManager, setting: Boolean = true, coldStart: Boolean = true, autostart: Boolean = false, waitMs: Long = 5_000) =
        runBlocking { LaunchProfilePolicy.restoreAndAsk(manager, scope, setting, coldStart, autostart, waitMs) }

    /** All sixteen combinations of (setting, cold start, autostart, a restored profile), written out. */
    @Test
    fun everyCombination() {
        val table = listOf(
            //   setting coldStart autostart hasProfile -> asks
            listOf(false, false, false, false, false),
            listOf(false, false, false, true, false),
            listOf(false, false, true, false, false),
            listOf(false, false, true, true, false),
            listOf(false, true, false, false, false),
            listOf(false, true, false, true, false), // the setting is off (the default)
            listOf(false, true, true, false, false),
            listOf(false, true, true, true, false),
            listOf(true, false, false, false, false),
            listOf(true, false, false, true, false), // back from the background: never
            listOf(true, false, true, false, false),
            listOf(true, false, true, true, true), // the TV came on, the app was brought forward
            listOf(true, true, false, false, false), // no profile: the sign-in screen is shown anyway
            listOf(true, true, false, true, true), // a start of the app
            listOf(true, true, true, false, false),
            listOf(true, true, true, true, true),
        )
        for ((setting, coldStart, autostart, hasProfile, asks) in table) {
            assertEquals(
                "setting=$setting coldStart=$coldStart autostart=$autostart hasProfile=$hasProfile",
                asks,
                LaunchProfilePolicy.asks(setting, coldStart, autostart, hasProfile),
            )
        }
    }

    @Test
    fun aStartWithTheSettingOpensThePickerOverTheRestoredProfile() {
        saved()
        server.enqueue(MockResponse().setBody(me(1, "Anna")))
        val manager = manager()
        assertTrue(ask(manager))
        val chooser = manager.state.value as AuthState.ChooseProfile
        val from = chooser.switchingFrom
        assertEquals(1L, from?.session?.userId)
        // read back before the question: Cancel returns to a profile whose name and kid flag are known
        assertEquals("Anna", from?.user?.name)
        // nothing revoked or forgotten: a restart now is still signed in, and the client keeps its token
        assertEquals("tok", runBlocking { store.load() }.active?.token)
        assertEquals("tok", manager.client?.token)
        assertEquals(1, server.requestCount)

        assertTrue(runBlocking { manager.cancelSwitch() })
        val back = manager.state.value as AuthState.SignedIn
        assertEquals(1L, back.session.userId)
        assertEquals("Anna", back.user?.name)
        assertEquals("no request for the question or for Cancel", 1, server.requestCount)
    }

    @Test
    fun withTheSettingOffTheStartSignsStraightIn() {
        saved()
        server.enqueue(MockResponse().setBody(me(1, "Anna")))
        val manager = manager()
        assertFalse(ask(manager, setting = false))
        assertEquals(1L, (manager.state.value as AuthState.SignedIn).session.userId)
    }

    @Test
    fun withNoSavedProfileThePickerIsTheFirstScreenAnyway() {
        runBlocking { store.update { it.connected(baseUrl, "srv1") } }
        val manager = manager()
        assertFalse(ask(manager))
        val chooser = manager.state.value as AuthState.ChooseProfile
        assertNull("nothing to return to", chooser.switchingFrom)
    }

    @Test
    fun theAutostartAsksOverTheSessionTheProcessAlreadyHolds() {
        saved()
        server.enqueue(MockResponse().setBody(me(1, "Anna")))
        val manager = manager()
        runBlocking { manager.restore() }
        // woken from standby: not a cold start, but the autostart brought the app forward
        assertTrue(ask(manager, coldStart = false, autostart = true))
        assertEquals(1L, (manager.state.value as AuthState.ChooseProfile).switchingFrom?.session?.userId)
        assertTrue(runBlocking { manager.cancelSwitch() })
        // coming back from the background: neither
        assertFalse(ask(manager, coldStart = false, autostart = false))
        assertTrue(manager.state.value is AuthState.SignedIn)
    }

    /**
     * A server that is slow to answer `/api/me` holds the start only for the wait; the question still comes, and the answer
     * that arrives while the picker is open is kept, so Cancel returns to a profile whose user is known.
     */
    @Test
    fun aSlowServerDelaysTheQuestionOnlyForTheWait() {
        saved()
        server.enqueue(MockResponse().setBody(me(1, "Anna")).setBodyDelay(800, java.util.concurrent.TimeUnit.MILLISECONDS))
        val manager = manager()
        val before = System.nanoTime()
        assertTrue(ask(manager, waitMs = 100))
        assertTrue("waited for the server", System.nanoTime() - before < 700_000_000L)
        val chooser = manager.state.value as AuthState.ChooseProfile
        assertEquals(1L, chooser.switchingFrom?.session?.userId)
        assertNull("not read back yet", chooser.switchingFrom?.user)
        // the late answer reaches the session the picker is over
        val known = runBlocking {
            withTimeout(10_000) { manager.state.first { (it as? AuthState.ChooseProfile)?.switchingFrom?.user != null } }
        } as AuthState.ChooseProfile
        assertEquals("Anna", known.switchingFrom?.user?.name)
        assertTrue(runBlocking { manager.cancelSwitch() })
        val back = manager.state.value as AuthState.SignedIn
        assertEquals("Anna", back.user?.name)
        assertEquals(1, server.requestCount)
    }
}
