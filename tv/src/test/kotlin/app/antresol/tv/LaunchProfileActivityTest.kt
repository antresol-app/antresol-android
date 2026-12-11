package app.antresol.tv

import android.content.Intent
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.antresol.core.model.Profile
import app.antresol.core.session.AuthState
import app.antresol.fixtures.FakeServer
import app.antresol.fixtures.runOnMainLooper
import app.antresol.tv.autostart.AutostartLauncher
import app.antresol.tv.autostart.AutostartTarget
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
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
 * `MainActivity`'s side of «Спрашивать профиль при запуске», against [FakeServer] with a profile signed in: a start with
 * the setting on opens the picker, a re-creation of the activity (a new language, the system) does not, and the autostart
 * of an app that is already running opens it and drops its target (its shell would take it under the question), while a
 * cold autostart keeps its target for the profile that is picked.
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [34], qualifiers = "en-w960dp-h540dp-land-television-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class LaunchProfileActivityTest {
    @get:Rule
    val compose = createEmptyComposeRule()

    private val fake = FakeServer()
    private val app get() = ApplicationProvider.getApplicationContext<AntresolTvApp>()
    private var scenario: ActivityScenario<MainActivity>? = null

    @Before
    fun setUp() {
        fake.start()
        runBlocking {
            val session = app.session
            session.restore()
            if (session.state.value !is AuthState.NoServer) session.changeServer()
            session.connect(fake.baseUrl)
            session.signIn(Profile(1, "Alex", "grad-3"), null)
        }
        coil.Coil.setImageLoader(app.newImageLoader().newBuilder().crossfade(false).build())
    }

    @After
    fun tearDown() {
        scenario?.close()
        fake.shutdown()
    }

    private fun launch(intent: Intent = Intent(app, MainActivity::class.java)) {
        scenario = ActivityScenario.launch(intent)
    }

    /** The system hands the running activity the autostart's intent (`singleTask`: the task was brought forward). */
    private fun autostart(target: AutostartTarget) {
        scenario!!.onActivity {
            InstrumentationRegistry.getInstrumentation().callActivityOnNewIntent(it, AutostartLauncher.intent(app, target))
        }
    }

    private fun waitFor(text: String) = compose.waitUntil(30_000) {
        Thread.sleep(10)
        ShadowLooper.idleMainLooper(50, TimeUnit.MILLISECONDS)
        compose.onAllNodes(hasText(text), useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()
    }

    private fun shown(text: String) = compose.onAllNodes(hasText(text), useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()

    @Test
    fun aStartWithTheSettingOnAsksFirst() {
        app.settings.update { it.copy(askProfileAtLaunch = true) }
        launch()
        waitFor("Who’s watching?")
        val chooser = app.session.state.value as AuthState.ChooseProfile
        assertEquals(1L, chooser.switchingFrom?.session?.userId)
        assertTrue("the shell showed under the question", !shown("The Test Show"))
    }

    @Test
    fun aStartWithTheSettingOffSignsStraightIn() {
        launch()
        waitFor("The Test Show")
        assertTrue(app.session.state.value is AuthState.SignedIn)
        assertTrue("it asked with the setting off", !shown("Who’s watching?"))
    }

    @Test
    fun aRecreatedActivityDoesNotAskAgain() {
        app.settings.update { it.copy(askProfileAtLaunch = true) }
        launch()
        waitFor("Who’s watching?")
        runOnMainLooper { app.session.cancelSwitch() }
        waitFor("The Test Show")
        scenario!!.recreate()
        waitFor("The Test Show")
        assertTrue("a re-creation asked", app.session.state.value is AuthState.SignedIn)
    }

    @Test
    fun theAutostartOfARunningAppAsksAndDropsItsTarget() {
        app.settings.update { it.copy(askProfileAtLaunch = true) }
        launch()
        waitFor("Who’s watching?")
        runOnMainLooper { app.session.cancelSwitch() }
        waitFor("The Test Show")
        // the TV woke from standby: the same activity gets the autostart's intent
        autostart(AutostartTarget.Channel)
        waitFor("Who’s watching?")
        assertNull("the autostart's target was kept", app.autostartRequested.value)
        assertTrue(app.session.state.value is AuthState.ChooseProfile)
        // Back to the shell as it was: the target was not applied
        runOnMainLooper { app.session.cancelSwitch() }
        waitFor("The Test Show")
        assertTrue("the target was applied", !shown("No channels yet"))
    }

    /**
     * The TV came on and started the app (a cold start) with the setting on: the question comes first, the target is kept
     * until a profile is signed in, and then applies (here the TV tab, which says there are no channels).
     */
    @Test
    fun aColdAutostartKeepsItsTargetUntilAProfileIsPicked() {
        app.settings.update { it.copy(askProfileAtLaunch = true) }
        launch(AutostartLauncher.intent(app, AutostartTarget.Tv))
        waitFor("Who’s watching?")
        assertEquals("the target was dropped", AutostartTarget.Tv, app.autostartRequested.value?.target)
        assertTrue("the TV tab showed under the question", !shown("No channels yet"))
        runOnMainLooper { app.session.cancelSwitch() }
        waitFor("No channels yet")
        assertNull("the target was not used", app.autostartRequested.value)
    }

    /** The target applies to the profile that was picked, with that profile's own data (here a kid's `/api/me` and lists). */
    @Test
    fun aColdAutostartTargetAppliesToTheProfilePicked() {
        app.settings.update { it.copy(askProfileAtLaunch = true) }
        launch(AutostartLauncher.intent(app, AutostartTarget.Tv))
        waitFor("Who’s watching?")
        assertEquals(AutostartTarget.Tv, app.autostartRequested.value?.target)
        fake.kid = true
        // Its own token, as on a real server: the launch's `/api/me` of the first profile may still be on its way, and when it
        // arrives it is not the picked profile's answer.
        fake.token = "kid-device-token"
        runOnMainLooper { app.session.signIn(Profile(2, "Kiddo", "grad-4"), null) }
        waitFor("No channels yet")
        assertEquals("the picked profile is a kid", true, (app.session.state.value as AuthState.SignedIn).user?.isKid)
        assertNull("the target was not used", app.autostartRequested.value)
    }

    /** With the setting off the autostart's target is used at once, as before. */
    @Test
    fun theAutostartWithTheSettingOffOpensItsTarget() {
        launch()
        waitFor("The Test Show")
        autostart(AutostartTarget.Tv)
        waitFor("No channels yet")
        assertTrue(app.session.state.value is AuthState.SignedIn)
        assertTrue("it asked with the setting off", !shown("Who’s watching?"))
    }
}
