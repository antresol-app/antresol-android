package app.antresol.tv

import android.view.KeyEvent
import androidx.activity.ComponentActivity
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasAnyDescendant
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.antresol.core.model.Profile
import app.antresol.core.session.AuthState
import app.antresol.fixtures.FakeServer
import app.antresol.fixtures.UiDriver
import app.antresol.tv.ui.shell.MainShell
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
 * A comic on the TV, which has no reader: its page opens from a request that was answered and says where the comic is read.
 * The rest of the page works with the remote. Screenshots go to `tv/build/screenshots/comic-*.png`.
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [34], qualifiers = "en-w960dp-h540dp-land-television-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class TvComicPageUiTest {
    /** As on a TV: never in touch mode. Set before the activity. */
    @get:Rule(order = 0)
    val remote = object : org.junit.rules.ExternalResource() {
        override fun before() = androidx.test.platform.app.InstrumentationRegistry.getInstrumentation().setInTouchMode(false)
    }

    @get:Rule(order = 1)
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val fake = FakeServer()
    private val app get() = ApplicationProvider.getApplicationContext<AntresolTvApp>()
    private val ui = UiDriver(compose, fake)

    /** Signed in as a kid, whose request of a comic is in the library now: its page is open. */
    @Before
    fun openTheComic() {
        fake.kid = true
        fake.requestsOpen = true
        fake.mediaLibrary = true
        fake.addRequest("comic", 0, "Hero Tales", status = "in_library", libraryItemId = COMIC_ID)
        fake.start()
        val session = app.session
        runBlocking {
            session.restore()
            if (session.state.value !is AuthState.NoServer) session.changeServer()
            session.connect(fake.baseUrl)
            session.signIn(Profile(1, "Alex", "grad-3"), null)
        }
        coil.Coil.setImageLoader(app.newImageLoader().newBuilder().crossfade(false).build())
        compose.setContent {
            val state by session.state.collectAsState()
            (state as? AuthState.SignedIn)?.let { AntresolTvTheme { MainShell(session, it) } }
        }
        waitFor(hasText("The Test Show") and SemanticsMatcher.keyIsDefined(androidx.compose.ui.semantics.SemanticsProperties.Text))
        waitFor(isFocused())
        ui.key(KeyEvent.KEYCODE_DPAD_UP)
        ui.key(KeyEvent.KEYCODE_DPAD_RIGHT, times = 5) // past Movies, Shows, TV and Music to the gear
        ui.key(KeyEvent.KEYCODE_DPAD_CENTER)
        waitFor(focusedOn("Switch Profile"))
        ui.key(KeyEvent.KEYCODE_DPAD_RIGHT)
        repeat(6) { if (count(focusedOn("My Requests")) == 0) ui.key(KeyEvent.KEYCODE_DPAD_UP) }
        waitFor(focusedOn("My Requests"))
        ui.key(KeyEvent.KEYCODE_DPAD_CENTER)
        waitFor(focusedOn("Hero Tales"))
        ui.key(KeyEvent.KEYCODE_DPAD_CENTER)
        waitFor(hasTestTag("page/detail"))
        waitFor(hasText(MESSAGE))
    }

    @After
    fun tearDown() = fake.shutdown()

    @Test
    fun aComicSaysWhereItIsReadAndTheRestOfItsPageWorks() {
        waitFor(focusedOn("Want to Read"))
        ui.settle()
        ui.shot("comic-page")
        assertNothingReads()
        ui.key(KeyEvent.KEYCODE_DPAD_CENTER)
        waitUntil { fake.requests.contains("POST /api/watchlist/$COMIC_ID") }
        ui.settle()
        waitFor(focusedOn("Read")) // «Want to Read» or «In Want to Read», as the server answered
        ui.key(KeyEvent.KEYCODE_DPAD_DOWN)
        waitFor(focusedOn("Hero Tales"))
    }

    @Test
    fun aVolumeSaysItTooAndLeadsToItsComic() {
        waitFor(focusedOn("Want to Read"))
        ui.settle()
        ui.key(KeyEvent.KEYCODE_DPAD_DOWN)
        waitFor(focusedOn("Hero Tales"))
        ui.key(KeyEvent.KEYCODE_DPAD_CENTER)
        waitUntil { fake.requests.contains("GET /api/books/$VOLUME_ID") }
        waitFor(focusedOn("All Volumes"))
        waitFor(hasText(MESSAGE))
        ui.settle()
        ui.shot("comic-volume")
        assertNothingReads()
        // Back to the comic's page it came from, on the volume that was opened, not to a second copy.
        ui.key(KeyEvent.KEYCODE_DPAD_CENTER)
        waitFor(hasText("Want to Read"))
        ui.settle()
        waitFor(focusedOn("Hero Tales"))
        ui.key(KeyEvent.KEYCODE_BACK)
        waitFor(hasTestTag("page/requests"))
    }

    /** No button to read with, and no page of the comic was asked for. */
    private fun assertNothingReads() {
        assertEquals(0, compose.onAllNodes(hasText("Read") or hasText("Continue", substring = true)).fetchSemanticsNodes().size)
        assertTrue(fake.requests.none { it.contains("/api/comics/") })
    }

    private fun focusedOn(text: String): SemanticsMatcher {
        val named = hasText(text, substring = true) or hasContentDescription(text)
        return isFocused() and (named or hasAnyDescendant(named))
    }

    private fun count(matcher: SemanticsMatcher) = compose.onAllNodes(matcher, useUnmergedTree = true).fetchSemanticsNodes().size

    private fun waitFor(matcher: SemanticsMatcher) = waitUntil { count(matcher) > 0 }

    private fun waitUntil(condition: () -> Boolean) {
        try {
            compose.waitUntil(10_000) {
                Thread.sleep(10)
                ShadowLooper.idleMainLooper(50, TimeUnit.MILLISECONDS)
                condition()
            }
        } catch (e: Throwable) {
            ui.shot("comic-failure")
            throw IllegalStateException("${e.message}; requests ${fake.requests.takeLast(12)}", e)
        }
    }

    private companion object {
        /** The comic and its volume in `core/src/test/resources/api-samples`. */
        const val COMIC_ID = 20L
        const val VOLUME_ID = 21L
        const val MESSAGE = "Comics can’t be read on TV. Open this comic in the Antresol web app or on your phone."
    }
}
