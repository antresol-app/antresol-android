package app.antresol.tv

import android.view.KeyEvent
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasAnyDescendant
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.antresol.core.model.Profile
import app.antresol.core.session.AuthState
import app.antresol.fixtures.FakeServer
import app.antresol.tv.settings.LaunchProfilePolicy
import app.antresol.tv.ui.root.AntresolTvRoot
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowLooper
import java.util.concurrent.TimeUnit

/**
 * «Спрашивать профиль при запуске» on the screen: a start with the setting on shows «Who's watching?» first (the shell
 * never appears under it), on the restored profile's tile, and Back there (Cancel) shows the shell of that profile.
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [34], qualifiers = "en-w960dp-h540dp-land-television-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class LaunchProfileUiTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val fake = FakeServer()
    private val app get() = ApplicationProvider.getApplicationContext<AntresolTvApp>()

    @Before
    fun setUp() {
        fake.start()
        val session = app.session
        runBlocking {
            session.restore()
            if (session.state.value !is AuthState.NoServer) session.changeServer()
            session.connect(fake.baseUrl)
            session.signIn(Profile(1, "Alex", "grad-3"), null)
            // What MainActivity does at a start with the setting on, before it shows the root.
            assertTrue(
                LaunchProfilePolicy.restoreAndAsk(session, app.appScope, setting = true, coldStart = true, autostart = false),
            )
        }
        coil.Coil.setImageLoader(app.newImageLoader().newBuilder().crossfade(false).build())
        compose.setContent { AntresolTvTheme { AntresolTvRoot(session, lanAddress = { null }) } }
    }

    @After
    fun tearDown() {
        fake.shutdown()
    }

    @Test
    fun theStartAsksFirstAndCancelReturnsToTheProfile() {
        waitFor(hasText("Who’s watching?"))
        // over a live session, and the shell was never shown under it
        assertTrue("the picker is not over the restored session", (app.session.state.value as? AuthState.ChooseProfile)?.switchingFrom?.session?.userId == 1L)
        assertTrue("the shell is on screen under the question", compose.onAllNodes(hasText("The Test Show"), useUnmergedTree = true).fetchSemanticsNodes().isEmpty())
        // the picker starts on the restored profile's tile by itself
        waitFor(isFocused() and hasAnyDescendant(hasContentDescription("Alex")))
        val requestsBefore = fake.requests.size
        // Cancel (Back): the profile's shell, signed in as before, nothing sent for it
        press(KeyEvent.KEYCODE_BACK)
        waitFor(hasText("The Test Show"))
        val state = app.session.state.value as AuthState.SignedIn
        assertEquals(1L, state.session.userId)
        assertTrue("the picker is still shown", compose.onAllNodes(hasText("Who’s watching?"), useUnmergedTree = true).fetchSemanticsNodes().isEmpty())
        val sent = fake.requests.drop(requestsBefore)
        assertTrue("a sign-in or sign-out was sent: $sent", sent.none { it.startsWith("POST /api/auth") || it.contains("/api/logout") })
    }

    private fun press(code: Int) {
        compose.runOnUiThread {
            compose.activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, code))
            compose.activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, code))
        }
        compose.waitForIdle()
    }

    private fun waitFor(matcher: SemanticsMatcher, timeoutMs: Long = 30_000) {
        compose.waitUntil(timeoutMs) {
            Thread.sleep(10)
            ShadowLooper.idleMainLooper(50, TimeUnit.MILLISECONDS)
            compose.onAllNodes(matcher, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()
        }
    }
}
