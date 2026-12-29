package app.antresol.tv

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.antresol.core.model.Profile
import app.antresol.core.session.AuthState
import app.antresol.fixtures.FakeServer
import app.antresol.tv.ui.root.AntresolTvRoot
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowLooper

/**
 * A kid's Home with nothing that suits their age: the server sends it empty, and the page does not tell the child the
 * library is empty or to add files, but what will appear here, as the web app does.
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [34], qualifiers = "en-w960dp-h540dp-land-television-xhdpi")
class TvKidHomeTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val fake = FakeServer()
    private val app get() = ApplicationProvider.getApplicationContext<AntresolTvApp>()

    @Before
    fun setUp() = fake.start()

    @After
    fun tearDown() {
        fake.shutdown()
    }

    private fun showEmptyHome(kid: Boolean) {
        fake.kid = kid
        fake.emptyHome = true
        val session = app.session
        runBlocking {
            session.restore()
            if (session.state.value !is AuthState.NoServer) session.changeServer()
            session.connect(fake.baseUrl)
            session.signIn(Profile(1, "Alex", "grad-3"), null)
        }
        compose.setContent { AntresolTvTheme { AntresolTvRoot(session, lanAddress = { null }) } }
    }

    private fun waitFor(text: String) = compose.waitUntil(20_000) {
        ShadowLooper.idleMainLooper(50, TimeUnit.MILLISECONDS)
        compose.onAllNodes(hasText(text, substring = true), useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()
    }

    private fun count(text: String) =
        compose.onAllNodes(hasText(text, substring = true), useUnmergedTree = true).fetchSemanticsNodes().size

    @Test
    fun aKidIsNotToldToAddFiles() {
        showEmptyHome(kid = true)
        waitFor("What suits your age appears here.")
        assertEquals(0, count("Your library is empty"))
    }

    @Test
    fun anyoneElseIsToldTheLibraryIsEmpty() {
        showEmptyHome(kid = false)
        waitFor("Your library is empty")
        assertEquals(0, count("What suits your age"))
    }
}
