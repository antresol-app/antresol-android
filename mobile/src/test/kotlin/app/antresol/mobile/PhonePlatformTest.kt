package app.antresol.mobile

import android.os.Looper
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.antresol.core.model.Profile
import app.antresol.core.session.AuthState
import app.antresol.core.session.SessionState
import app.antresol.fixtures.FakeServer
import app.antresol.ui.data.DataStoreSessionStore
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.time.Duration

/**
 * What the phone tells the server about itself, through the real [AntresolMobileApp] session: «android» in the
 * sign-in's device block, and (for a token that has not said it) once in `PATCH /api/me/device`. The server never offers
 * such a device as a TV, so «Continue on TV» is the TV's alone to receive.
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35])
class PhonePlatformTest {
    private val fake = FakeServer()
    private val app get() = ApplicationProvider.getApplicationContext<AntresolMobileApp>()

    // The session's DataStore outlives the application between the tests of one JVM (and with it the «server took it»
    // flag of the same server and profile): each test starts from a signed-out store.
    @Before
    fun cleanStore() = runBlocking { DataStoreSessionStore(app).update { SessionState() }; Unit }

    @After
    fun tearDown() = fake.shutdown()

    private fun patches() = fake.deviceBodies.filter { it.startsWith("PATCH /api/me/device ") }

    /** Lets the coroutines of the session run until [count] reports have reached the server (or the time is up). */
    private fun awaitPatches(count: Int, timeoutMs: Long = 10_000) {
        val end = System.currentTimeMillis() + timeoutMs
        while (patches().size < count && System.currentTimeMillis() < end) {
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(50))
            Thread.sleep(25)
        }
        assertEquals(count, patches().size)
    }

    /** Lets a report that must NOT happen have its chance. */
    private fun settle() = repeat(20) {
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(50))
        Thread.sleep(25)
    }

    private fun signIn() {
        fake.start()
        val session = app.session
        runBlocking {
            session.restore()
            if (session.state.value !is AuthState.NoServer) session.changeServer()
            session.connect(fake.baseUrl)
            session.signIn(Profile(1, "Alex", "grad-3"), null)
        }
    }

    private fun restart() = runBlocking { app.session.restore() }

    @Test
    fun theSignInSaysAndroidAndTheServerIsToldOnce() {
        fake.platformStatus = 204
        signIn()

        val body = fake.deviceBodies.first { it.startsWith("POST /api/auth/token ") }.substringAfter("/api/auth/token ")
        assertEquals("android", Json.parseToJsonElement(body).jsonObject["device"]!!.jsonObject["platform"]!!.jsonPrimitive.content)

        awaitPatches(1)
        assertEquals("""{"platform":"android"}""", patches().single().substringAfter("/api/me/device "))

        // the server took it: the next starts ask nothing more
        repeat(2) {
            restart()
            settle()
        }
        assertEquals(1, patches().size)
    }

    @Test
    fun anOlderServerIsAskedAgainAtTheNextStartUntilItTakesIt() {
        signIn()
        awaitPatches(1) // 404: silent, signed in all the same
        assertEquals(true, app.session.state.value is AuthState.SignedIn)
        settle() // the answer is read, so this call no longer counts as running

        restart()
        awaitPatches(2)
        settle()

        fake.platformStatus = 204
        restart()
        awaitPatches(3)
        settle()

        restart()
        settle()
        assertEquals(3, patches().size)
    }
}
