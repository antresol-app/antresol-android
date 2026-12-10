package app.antresol.tv.ui.onboarding

import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Looper
import android.os.SystemClock
import android.view.KeyEvent
import androidx.activity.ComponentActivity
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasAnyDescendant
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextReplacement
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.antresol.core.api.ApiException
import app.antresol.core.model.DeviceInfo
import app.antresol.core.model.Me
import app.antresol.core.model.PairPoll
import app.antresol.core.model.PairStart
import app.antresol.core.pairing.PairingApi
import app.antresol.core.session.AuthState
import app.antresol.core.session.InMemorySessionStore
import app.antresol.core.session.SessionManager
import app.antresol.core.session.SessionState
import app.antresol.core.session.StoredSession
import app.antresol.tv.AntresolTvTheme
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.time.Duration
import java.util.Collections
import java.util.concurrent.ConcurrentHashMap

/**
 * A TV profile switch that needs a confirmation: the QR bound to the profile, «Enter Password», a «Семья» member's
 * password, and «Помнить всех» (the TV keeps its profiles' tokens), against a MockWebServer playing the server and a
 * fake pairing API. Screenshots go to `tv/build/screenshots/confirm-*.png`.
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [34], qualifiers = "en-w960dp-h540dp-land-television-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ProfileConfirmUiTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val shots = File("build/screenshots").apply { mkdirs() }
    private lateinit var server: MockWebServer
    private lateinit var api: FakeServer
    private val serverId = "0123456789abcdef0123456789abcdef"
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private class P(val id: Long, val name: String, val hasPassword: Boolean = false, val isKid: Boolean = false, val isFamily: Boolean = false)

    private class M(val id: Long, val name: String, val hasPassword: Boolean)

    /** The server: «Вход на ТВ» [mode] (null: an older server, 404), profiles, tokens it takes, a «Семья»'s members. */
    private class FakeServer(@Volatile var mode: String?) : Dispatcher() {
        @Volatile var profiles = listOf(
            P(1, "Pavel", hasPassword = true),
            P(2, "Daria", hasPassword = true),
            P(3, "Guest"),
            P(4, "Tima", isKid = true),
            P(5, "Family", hasPassword = true, isFamily = true),
            P(6, "Home", isFamily = true),
        )
        @Volatile var members = listOf(M(2, "Daria", true), M(1, "Pavel", true), M(3, "Guest", false))
        @Volatile var remote = false
        val valid = ConcurrentHashMap<String, Long>()
        val calls: MutableList<String> = Collections.synchronizedList(mutableListOf())
        val logouts: MutableList<String> = Collections.synchronizedList(mutableListOf())
        val tokenBodies: MutableList<String> = Collections.synchronizedList(mutableListOf())
        private var issued = 0

        fun me(id: Long): String {
            val p = profiles.first { it.id == id }
            return """{"id":$id,"name":"${p.name}","hasPassword":${p.hasPassword},"isKid":${p.isKid}}"""
        }

        fun count(call: String) = calls.count { it == call }

        override fun dispatch(request: RecordedRequest): MockResponse {
            val call = "${request.method} ${request.path}"
            calls += call
            val bearer = request.getHeader("Authorization")?.removePrefix("Bearer ")
            return when {
                call == "GET /api/auth/tv-signin" -> when (mode) {
                    null -> MockResponse().setResponseCode(404).setBody("""{"error":"not found"}""")
                    else -> json("""{"tvRememberProfiles":${mode == "remember"}}""")
                }
                call == "GET /api/setup" -> json("""{"needsSetup":false,"remote":$remote}""")
                call == "GET /api/me" -> valid[bearer]?.let { json(me(it)) }
                    ?: MockResponse().setResponseCode(401).setBody("""{"error":"Sign in required"}""")
                call == "POST /api/logout" -> {
                    logouts += bearer.orEmpty()
                    valid.remove(bearer)
                    MockResponse().setResponseCode(204)
                }
                call == "POST /api/auth/token" -> {
                    val body = request.body.readUtf8()
                    tokenBodies += body
                    val id = Regex("\"userId\":(\\d+)").find(body)!!.groupValues[1].toLong()
                    val token = "tok-${profiles.first { it.id == id }.name.lowercase()}-${++issued}"
                    valid[token] = id
                    json("""{"token":"$token","user":${me(id)}}""")
                }
                call == "GET /api/profiles" -> json(
                    profiles.joinToString(",", "[", "]") {
                        """{"id":${it.id},"name":"${it.name}","hasPassword":${it.hasPassword},"isKid":${it.isKid},"isFamily":${it.isFamily}}"""
                    },
                )
                call.matches(Regex("GET /api/profiles/\\d+/members")) -> json(
                    members.joinToString(",", "[", "]") { """{"id":${it.id},"name":"${it.name}","hasPassword":${it.hasPassword}}""" },
                )
                call.startsWith("PATCH /api/me/device") -> MockResponse().setResponseCode(204)
                else -> MockResponse().setResponseCode(404).setBody("""{"error":"not found"}""")
            }
        }

        private fun json(body: String) = MockResponse().setHeader("Content-Type", "application/json").setBody(body)
    }

    /** Pairing: every `start` is recorded with the profile it is bound to; [gone] answers the next ones 400. */
    private class FakePairing : PairingApi {
        val userIds: MutableList<Long?> = Collections.synchronizedList(mutableListOf())
        @Volatile var gone = false
        @Volatile var nextPoll: () -> PairPoll = { PairPoll.Pending(2) }

        override suspend fun start(device: DeviceInfo, userId: Long?): PairStart {
            if (gone && userId != null) throw ApiException(400, "Unknown profile")
            userIds += userId
            return PairStart(
                code = if (userIds.size == 1) "ABC234" else "XYZ789",
                secret = "s-${userIds.size}",
                interval = 2,
                url = "http://tv.test:8420/pair?code=ABC234&sid=0123456789abcdef0123456789abcdef",
                serverId = "0123456789abcdef0123456789abcdef",
            )
        }

        override suspend fun poll(secret: String): PairPoll = nextPoll()
    }

    private val pairing = FakePairing()

    @Before
    fun setUp() {
        server = MockWebServer()
        api = FakeServer("ask")
        server.dispatcher = api
        server.start()
    }

    @After
    fun tearDown() = server.shutdown()

    private val baseUrl get() = server.url("/").toString().trimEnd('/')

    private fun kept(id: Long, token: String): StoredSession {
        api.valid[token] = id
        return StoredSession(baseUrl, serverId, id, token, api.profiles.first { it.id == id }.name)
    }

    /**
     * A TV session on the fake server: [active] signed in (restored, then «Switch Profile»: the picker over it), the
     * other [saved] tokens kept from earlier sign-ins.
     */
    private fun start(
        active: StoredSession?,
        vararg saved: StoredSession,
        lastKid: Boolean? = null,
        restoration: StateRestorationTester? = null,
    ): Pair<SessionManager, InMemorySessionStore> {
        var state = SessionState(serverUrl = baseUrl, serverId = serverId)
        for (s in saved) state = state.signedIn(s)
        state = if (active != null) state.signedIn(active) else state.connected(baseUrl, serverId)
        if (lastKid != null) state = state.withLastKid(serverId, lastKid)
        val store = InMemorySessionStore(state, deviceId = "tv-signin-01")
        val session = SessionManager(
            store = store,
            deviceInfo = { DeviceInfo(it, "Living Room", "Android TV", "1.0") },
            language = { "en" },
            scope = scope,
            tv = true,
        )
        runBlocking {
            session.restore()
            if (active != null) session.switchProfile()
        }
        val content: @Composable () -> Unit = {
            AntresolTvTheme {
                val current by session.state.collectAsState()
                (current as? AuthState.ChooseProfile)?.let { ProfilesScreen(session, it, pairing = { pairing }, now = SystemClock::uptimeMillis) }
            }
        }
        if (restoration != null) restoration.setContent(content) else compose.setContent(content)
        return session to store
    }

    // region the nine scenarios

    @Test
    fun passwordProfileOpensQrFirst() {
        val (session, _) = start(kept(3, "tok-guest"))
        pick("profile-1")
        waitFor(hasText("Confirm on Pavel's phone"))
        waitFor(hasText("or code ABC 234 in the app"))
        assertEquals(listOf<Long?>(1), pairing.userIds)
        compose.onNodeWithText("Enter Password").assertExists()
        compose.onNodeWithText("Back").assertExists()
        // «Enter Password» is the fallback: the password step, then the profile.
        key(KeyEvent.KEYCODE_DPAD_CENTER)
        waitFor(hasText("Enter the password for Pavel"))
        typePassword("pw")
        waitForState(session) { it is AuthState.SignedIn }
        assertEquals(1L, (session.state.value as AuthState.SignedIn).session.userId)
    }

    @Test
    fun aPhoneApprovalOfTheBoundCodeSignsIn() {
        val (session, _) = start(kept(3, "tok-guest"))
        pick("profile-1")
        waitFor(hasText("or code ABC 234 in the app"))
        api.valid["tok-pavel-qr"] = 1
        pairing.nextPoll = { PairPoll.Approved("tok-pavel-qr", Me(id = 1, name = "Pavel", hasPassword = true)) }
        idle(2_100)
        waitForState(session) { it is AuthState.SignedIn }
        assertEquals("tok-pavel-qr", (session.state.value as AuthState.SignedIn).session.token)
    }

    @Test
    fun backOnTheConfirmationReturnsToThePicker() {
        start(kept(3, "tok-guest"))
        pick("profile-1")
        waitFor(hasText("Confirm on Pavel's phone"))
        key(KeyEvent.KEYCODE_BACK)
        waitFor(hasText("Who’s watching?"))
    }

    @Test
    fun familyMemberPassword() {
        val (session, _) = start(kept(3, "tok-guest"))
        pick("profile-5")
        waitFor(hasText("Confirm on any member's phone"))
        assertEquals(listOf<Long?>(5), pairing.userIds)
        key(KeyEvent.KEYCODE_DPAD_CENTER) // «Enter Password»
        waitFor(hasText("Who is entering the password?"))
        compose.onNodeWithText("Guest has no password — confirm on the phone").assertExists()
        compose.onNodeWithTag("member-3").assertIsNotEnabled()
        compose.onNodeWithText("Family's password").assertExists()
        pick("member-2")
        waitFor(hasText("Daria's password"))
        typePassword("pw")
        waitForState(session) { it is AuthState.SignedIn }
        assertEquals(5L, (session.state.value as AuthState.SignedIn).session.userId)
        val body = api.tokenBodies.single()
        assertTrue(body, body.contains("\"userId\":5") && body.contains("\"memberId\":2"))
    }

    @Test
    fun aPasswordlessFamilyOutsideHomeOffersOnlyThePhone() {
        api.mode = "remember"
        api.remote = true
        start(kept(4, "tok-tima"), kept(6, "tok-home"))
        pick("profile-6")
        waitFor(hasText("Confirm on any member's phone"))
        assertFalse(exists(hasText("Enter Password")))
        // At home the same switch offers a member's password.
        key(KeyEvent.KEYCODE_BACK)
        waitFor(hasText("Who’s watching?"))
        api.remote = false
        pick("profile-6")
        waitFor(hasText("Enter Password"))
    }

    @Test
    fun rememberKidToAdultAsksEvenWithToken() {
        api.mode = "remember"
        start(kept(4, "tok-tima"), kept(1, "tok-pavel"), kept(3, "tok-guest"))
        pick("profile-1")
        waitFor(hasText("Confirm on Pavel's phone"))
        compose.onNodeWithText("Enter Password").assertExists()
        key(KeyEvent.KEYCODE_BACK)
        waitFor(hasText("Who’s watching?"))
        // A passwordless grown-up: the phone only.
        pick("profile-3")
        waitFor(hasText("Confirm on Guest's phone"))
        assertFalse(exists(hasText("Enter Password")))
        // No kept token was tried, nothing was signed in.
        assertEquals(0, api.count("POST /api/auth/token"))
        assertEquals(listOf<Long?>(1, 3), pairing.userIds)
    }

    @Test
    fun rememberAdultSwitchNoConfirm() {
        api.mode = "remember"
        val (session, store) = start(kept(2, "tok-daria"), kept(1, "tok-pavel"), lastKid = false)
        pick("profile-1")
        waitForState(session) { it is AuthState.SignedIn }
        val signedIn = session.state.value as AuthState.SignedIn
        assertEquals("tok-pavel", signedIn.session.token)
        assertTrue(pairing.userIds.isEmpty())
        assertTrue(api.logouts.isEmpty())
        // Daria's token stays for a switch back.
        assertEquals("tok-daria", runBlocking { store.load().tokenFor(serverId, 2)?.token })
    }

    @Test
    fun askSweepsRememberedTokens() {
        api.mode = "ask"
        val (session, store) = start(kept(6, "tok-home"), kept(1, "tok-pavel"), kept(2, "tok-daria"), kept(3, "tok-guest"))
        pick("profile-2")
        waitFor(hasText("Confirm on Daria's phone"))
        key(KeyEvent.KEYCODE_DPAD_CENTER)
        waitFor(hasText("Enter the password for Daria"))
        typePassword("pw")
        waitForState(session) { it is AuthState.SignedIn }
        waitUntilIdling { api.logouts.isNotEmpty() }
        assertEquals(listOf("tok-pavel"), api.logouts.toList())
        val saved = runBlocking { store.load() }
        assertNull(saved.tokenFor(serverId, 1))
        assertEquals("tok-guest", saved.tokenFor(serverId, 3)?.token)
        assertEquals("tok-home", saved.tokenFor(serverId, 6)?.token)
    }

    @Test
    fun revokedRememberedTokenShowsConfirm() {
        api.mode = "remember"
        val (session, store) = start(kept(2, "tok-daria"), kept(1, "tok-pavel"), lastKid = false)
        api.valid.remove("tok-pavel") // revoked on the server
        pick("profile-1")
        waitFor(hasText("Confirm on Pavel's phone"))
        compose.onNodeWithText("Enter Password").assertExists()
        assertNull(runBlocking { store.load().tokenFor(serverId, 1) })
        assertTrue(session.state.value is AuthState.ChooseProfile)
    }

    @Test
    fun aDeclinedCodeOffersANewOneFirst() {
        start(kept(3, "tok-guest"))
        pick("profile-1")
        waitFor(hasText("or code ABC 234 in the app"))
        // The phone declines: «New Code» comes first in the row of pills and has focus, «Enter Password» and «Back» stay.
        pairing.nextPoll = { PairPoll.Denied("Declined") }
        waitFor(hasText("New Code"))
        waitFor(isFocused() and hasAnyDescendant(hasText("New Code")))
        compose.onNodeWithText("Enter Password").assertExists()
        compose.onNodeWithText("Back").assertExists()
        shot("confirm-en-declined")
        // OK asks for another code for the same profile.
        pairing.nextPoll = { PairPoll.Pending(2) }
        key(KeyEvent.KEYCODE_DPAD_CENTER)
        waitFor(hasText("or code XYZ 789 in the app"))
        assertEquals(listOf<Long?>(1, 1), pairing.userIds)
        assertFalse(exists(hasText("New Code")))
    }

    @Test
    fun codeRenewKeepsTarget() {
        start(kept(3, "tok-guest"))
        pick("profile-1")
        waitFor(hasText("or code ABC 234 in the app"))
        idle(301_000)
        waitFor(hasText("or code XYZ 789 in the app"))
        assertEquals(listOf<Long?>(1, 1), pairing.userIds)
        // Pavel is deleted meanwhile: the next bound code is refused, back to the picker, which loads again.
        val loads = api.count("GET /api/profiles")
        api.profiles = api.profiles.filterNot { it.id == 1L }
        pairing.gone = true
        idle(301_000)
        waitFor(hasText("Who’s watching?"))
        waitUntilIdling { api.count("GET /api/profiles") > loads }
        assertFalse(exists(hasText("Pavel")))
        assertEquals(listOf<Long?>(1, 1), pairing.userIds)
    }

    @Test
    fun restoredKidSessionGuards() {
        api.mode = "remember"
        // Tima signed in before the TV kept the kid flag; the launch restores the session and learns it.
        val (session, store) = start(null, kept(1, "tok-pavel"))
        runBlocking {
            store.update { it.signedIn(kept(4, "tok-tima")) }
            session.restore()
        }
        assertEquals(true, runBlocking { store.load().lastKid[serverId] })
        runBlocking { session.signOut() }
        assertEquals(listOf("tok-tima"), api.logouts.toList())
        waitFor(hasText("Sign In with the Remote"))
        key(KeyEvent.KEYCODE_DPAD_CENTER)
        waitFor(hasText("Who’s watching?"))
        pick("profile-1")
        waitFor(hasText("Confirm on Pavel's phone"))
        assertEquals(1L, pairing.userIds.last())
        assertEquals(0, api.count("POST /api/auth/token"))
    }

    @Test
    fun legacyServerAsksPasswordAtOnce() {
        api.mode = null
        val (session, _) = start(kept(3, "tok-guest"))
        // Nor a member's path on a «Семья» with its own password: its own password at once.
        pick("profile-5")
        waitFor(hasText("Enter the password for Family"))
        key(KeyEvent.KEYCODE_BACK)
        waitFor(hasText("Who’s watching?"))
        pick("profile-1")
        waitFor(hasText("Enter the password for Pavel"))
        typePassword("pw")
        waitForState(session) { it is AuthState.SignedIn }
        assertEquals(1L, (session.state.value as AuthState.SignedIn).session.userId)
        assertTrue(pairing.userIds.isEmpty())
        assertFalse(api.calls.any { it.contains("/members") })
    }

    /** A process restore on a member's password step: back to the confirmation, the member's password never goes to the «Семья». */
    @Test
    fun aRestoreOnAMemberPasswordStepReturnsToTheConfirmation() {
        val restoration = StateRestorationTester(compose)
        val (session, _) = start(kept(3, "tok-guest"), restoration = restoration)
        pick("profile-5")
        waitFor(hasText("Confirm on any member's phone"))
        key(KeyEvent.KEYCODE_DPAD_CENTER)
        waitFor(hasText("Who is entering the password?"))
        pick("member-2")
        waitFor(hasText("Daria's password"))
        val asked = api.count("GET /api/profiles/5/members")
        restoration.emulateSavedInstanceStateRestore()
        waitFor(hasText("Confirm on any member's phone"))
        assertFalse(exists(hasText("Family's password")))
        assertFalse(exists(hasSetTextAction()))
        // The members are asked again: the picker lists them, and a member's password goes as a member's.
        waitUntilIdling { api.count("GET /api/profiles/5/members") > asked }
        key(KeyEvent.KEYCODE_DPAD_CENTER)
        waitFor(hasText("Who is entering the password?"))
        pick("member-2")
        waitFor(hasText("Daria's password"))
        typePassword("pw")
        waitForState(session) { it is AuthState.SignedIn }
        val body = api.tokenBodies.single()
        assertTrue(body, body.contains("\"memberId\":2"))
    }

    /** A passwordless «Семья» restored on its member picker: the members come back, there is no own password to offer. */
    @Test
    fun aRestoreOnAPasswordlessFamilyKeepsTheMemberPath() {
        api.mode = "remember"
        val restoration = StateRestorationTester(compose)
        start(kept(4, "tok-tima"), kept(6, "tok-home"), restoration = restoration)
        pick("profile-6")
        waitFor(hasText("Enter Password"))
        key(KeyEvent.KEYCODE_DPAD_CENTER)
        waitFor(hasText("Who is entering the password?"))
        restoration.emulateSavedInstanceStateRestore()
        waitFor(hasText("Who is entering the password?"))
        waitFor(hasTestTag("member-2"))
        assertFalse(exists(hasText("Home's password")))
        pick("member-2")
        waitFor(hasText("Daria's password"))
        assertEquals(0, api.count("POST /api/auth/token"))
    }

    // endregion

    // region screenshots (longest names)

    @Test
    fun screenshotsEn() = screenshots(
        "en",
        P(1, "Maximilian-Alexander", hasPassword = true),
        P(5, "The Montgomery Family", hasPassword = true, isFamily = true),
        listOf(M(1, "Maximilian-Alexander", true), M(2, "Daria", true), M(3, "Konstantin-Valentin", false)),
        P(7, "Bartholomew-Christopher"),
    )

    @Test
    @Config(qualifiers = "ru-w960dp-h540dp-land-television-xhdpi")
    fun screenshotsRu() = screenshots(
        "ru",
        P(1, "Александра-Виктория", hasPassword = true),
        P(5, "Семья Константиновых", hasPassword = true, isFamily = true),
        listOf(M(1, "Александра-Виктория", true), M(2, "Daria", true), M(3, "Константин-Валентин", false)),
        P(7, "Владислав-Станислав"),
    )

    private fun screenshots(lang: String, adult: P, family: P, members: List<M>, passwordless: P) {
        val kid = P(4, if (lang == "ru") "Тима" else "Tima", isKid = true)
        api.profiles = listOf(adult, family, passwordless, kid)
        api.members = members
        api.mode = "remember"
        start(kept(4, "tok-tima"), kept(7, "tok-guest"))
        pick("profile-1")
        waitFor(hasText(if (lang == "ru") "или код ABC 234 в приложении" else "or code ABC 234 in the app"))
        shot("confirm-$lang-password-profile")
        key(KeyEvent.KEYCODE_BACK)
        pick("profile-5")
        waitFor(hasText(if (lang == "ru") "Подтвердите на телефоне любого участника" else "Confirm on any member's phone"))
        waitFor(hasText(if (lang == "ru") "или код XYZ 789 в приложении" else "or code XYZ 789 in the app"))
        shot("confirm-$lang-family")
        key(KeyEvent.KEYCODE_DPAD_CENTER)
        waitFor(hasText(if (lang == "ru") "Кто вводит пароль?" else "Who is entering the password?"))
        shot("confirm-$lang-member-picker")
        key(KeyEvent.KEYCODE_BACK)
        key(KeyEvent.KEYCODE_BACK)
        pick("profile-7")
        waitFor(hasText(if (lang == "ru") "Подтвердите на телефоне ${passwordless.name}" else "Confirm on ${passwordless.name}'s phone"))
        waitFor(hasText(if (lang == "ru") "или код XYZ 789 в приложении" else "or code XYZ 789 in the app"))
        shot("confirm-$lang-kid-to-adult-qr-only")
    }

    // endregion

    private fun pick(tag: String) {
        settle()
        waitFor(hasTestTag(tag))
        compose.onNodeWithTag(tag).performSemanticsAction(SemanticsActions.RequestFocus)
        compose.waitForIdle()
        key(KeyEvent.KEYCODE_DPAD_CENTER)
        settle()
    }

    private fun typePassword(password: String) {
        val field = compose.onNode(hasSetTextAction())
        field.performTextReplacement(password)
        field.performImeAction()
        settle()
    }

    private fun exists(matcher: SemanticsMatcher) =
        compose.onAllNodes(matcher, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()

    private fun idle(ms: Long) {
        var left = ms
        while (left > 0) {
            val step = minOf(left, 500)
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(step))
            compose.mainClock.advanceTimeBy(step)
            left -= step
        }
        compose.waitForIdle()
    }

    private fun settle() {
        compose.mainClock.advanceTimeBy(1_000)
        compose.waitForIdle()
    }

    private fun waitFor(matcher: SemanticsMatcher, timeoutMs: Long = 10_000) {
        compose.waitUntil(timeoutMs) {
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(50))
            exists(matcher)
        }
        compose.mainClock.advanceTimeBy(500)
        compose.waitForIdle()
    }

    private fun waitForState(session: SessionManager, predicate: (AuthState) -> Boolean) {
        waitUntilIdling { predicate(session.state.value) }
    }

    /**
     * Waits for [condition] with the main looper running: the app's coroutines (a sweep of tokens after a sign-in, a reload)
     * resume on it, and a plain `compose.waitUntil` leaves it paused, so what they do never happens.
     */
    private fun waitUntilIdling(timeoutMs: Long = 10_000, condition: () -> Boolean) {
        compose.waitUntil(timeoutMs) {
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(50))
            condition()
        }
    }

    private fun key(code: Int) {
        compose.runOnUiThread {
            compose.activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, code))
            compose.activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, code))
        }
        compose.waitForIdle()
    }

    private fun shot(name: String) {
        compose.waitForIdle()
        val view = compose.activity.window.decorView
        val bitmap = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
        compose.runOnUiThread { view.draw(Canvas(bitmap)) }
        File(shots, "$name.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }
}
