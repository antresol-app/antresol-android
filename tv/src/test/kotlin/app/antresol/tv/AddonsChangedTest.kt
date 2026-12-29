package app.antresol.tv

import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.antresol.core.model.Profile
import app.antresol.core.session.AuthState
import app.antresol.fixtures.FakeServer
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowLooper
import java.util.concurrent.TimeUnit

/** A TV that starts with the server, before its addons are up, gets what they offer when they are (the server's `addons.changed`). */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [34], qualifiers = "en-w960dp-h540dp-land-television-xhdpi")
class AddonsChangedTest {
    private val fake = FakeServer()
    private val app get() = ApplicationProvider.getApplicationContext<AntresolTvApp>()

    @After
    fun tearDown() = fake.shutdown()

    @Test
    fun anAddonThatStartsLaterIsSeenWithoutARestart() {
        fake.events = "event: addons.changed\ndata: {\"id\":\"alpha\",\"status\":\"running\"}\n\n"
        fake.start()
        runBlocking {
            val session = app.session
            session.restore()
            if (session.state.value !is AuthState.NoServer) session.changeServer()
            session.connect(fake.baseUrl)
            session.signIn(Profile(1, "Alex", "grad-3"), null)
            assertTrue("no addon runs yet", app.ways.get().isEmpty)
        }
        fake.addons = true
        ActivityScenario.launch(MainActivity::class.java).use {
            val until = System.currentTimeMillis() + 15_000
            while (runBlocking { app.ways.get() }.isEmpty) {
                check(System.currentTimeMillis() < until) { "The addon was never seen; requests ${fake.requests.takeLast(20)}" }
                ShadowLooper.idleMainLooper(20, TimeUnit.MILLISECONDS)
                Thread.sleep(20)
            }
        }
    }
}
