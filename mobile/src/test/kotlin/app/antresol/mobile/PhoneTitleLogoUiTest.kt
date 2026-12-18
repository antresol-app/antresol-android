package app.antresol.mobile

import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Looper
import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.antresol.core.model.Profile
import app.antresol.core.session.AuthState
import app.antresol.fixtures.FakeServer
import app.antresol.mobile.ui.components.LocalPosterZoom
import app.antresol.mobile.ui.components.TitleLogoSizes
import app.antresol.mobile.ui.shell.MainShell
import app.antresol.ui.components.TitleArtTags
import app.antresol.ui.theme.AntresolTheme
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.time.Duration
import java.util.concurrent.CountDownLatch

/**
 * A title's logo in place of its words on the phone, against [FakeServer] (`logos`: the series has a wide transparent logo,
 * the movies have none): on the Home hero and the header of a title page, while it loads and when it cannot load the
 * title stays text. Screenshots go to `mobile/build/screenshots/logo-*.png`.
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [34], qualifiers = "en-w360dp-h800dp-port-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class PhoneTitleLogoUiTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val fake = FakeServer()
    private val app get() = ApplicationProvider.getApplicationContext<AntresolMobileApp>()
    private val shots = File("build/screenshots").apply { mkdirs() }
    private val logo = hasTestTag(TitleArtTags.LOGO)

    private fun start() {
        fake.start()
        val session = app.session
        runBlocking {
            session.restore()
            if (session.state.value !is AuthState.NoServer) session.changeServer()
            session.connect(fake.baseUrl)
            session.signIn(Profile(1, "Alex", "grad-3"), null)
        }
        val state = session.state.value as AuthState.SignedIn
        // No crossfade: Robolectric draws no animation frames, a first load would stay an empty frame.
        coil.Coil.setImageLoader(app.newImageLoader().newBuilder().crossfade(false).build())
        compose.setContent { CompositionLocalProvider(LocalPosterZoom provides false) { AntresolTheme { MainShell(session, state) } } }
        waitFor(hasText("Continue Watching"))
    }

    @After
    fun tearDown() = fake.shutdown()

    /** Opens the page of [title] from [shelf]: the card that comes last when the title is on other shelves above it too. */
    private fun openFromShelf(shelf: String, title: String) {
        compose.onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsProperties.VerticalScrollAxisRange)).onFirst().performScrollToNode(hasText(shelf))
        compose.onAllNodes(hasText(title), useUnmergedTree = true).onLast().performClick()
        waitFor(hasTestTag("detail-play"))
    }

    @Test
    fun theHeroAndTheTitlePageDrawTheLogoInsteadOfTheTitle() {
        fake.logos = true
        start()
        waitFor(logo)
        settle()
        // The hero's words are gone; the logo is the title for a screen reader.
        assertTrue(compose.onAllNodes(hasTestTag("hero-title"), useUnmergedTree = true).fetchSemanticsNodes().isEmpty())
        assertEquals("The Test Show", compose.onAllNodes(logo, useUnmergedTree = true).onFirst().description())
        assertFits(TitleLogoSizes.hero.maxWidth.value, TitleLogoSizes.hero.maxHeight.value)
        shot("logo-phone-home-hero")

        openFromShelf("New Series", "The Test Show")
        waitFor(logo)
        settle()
        assertTrue(compose.onAllNodes(hasTestTag("detail-title"), useUnmergedTree = true).fetchSemanticsNodes().isEmpty())
        assertFits(TitleLogoSizes.page.maxWidth.value, TitleLogoSizes.page.maxHeight.value)
        shot("logo-phone-title-page")
        // The logo is asked for as the original (a smaller copy of the server is a JPEG: a black box behind the letters).
        val asked = fake.requests.filter { it.contains("/logo") }
        assertTrue(asked.toString(), asked.isNotEmpty() && asked.none { it.contains('?') })
    }

    @Test
    fun aTitleWithoutALogoStaysText() {
        fake.logos = true
        start()
        // The Movies grid: the first card is a movie that has no logo.
        compose.onNode(hasTestTag("tab-Movies")).performClick()
        waitFor(hasText("Movie 1"))
        compose.onAllNodes(hasText("Movie 1"), useUnmergedTree = true).onFirst().performClick()
        waitFor(hasTestTag("detail-play"))
        settle()
        assertEquals("Movie 1", compose.onNode(hasTestTag("detail-title"), useUnmergedTree = true).text())
        assertTrue(compose.onAllNodes(logo, useUnmergedTree = true).fetchSemanticsNodes().isEmpty())
        shot("logo-phone-title-page-text")
    }

    @Test
    fun withoutLogosEveryTitleIsText() {
        start()
        waitFor(hasTestTag("hero-title"))
        settle()
        assertEquals("The Test Show", compose.onNode(hasTestTag("hero-title"), useUnmergedTree = true).text())
        assertTrue(compose.onAllNodes(logo, useUnmergedTree = true).fetchSemanticsNodes().isEmpty())
        openFromShelf("New Series", "The Test Show")
        assertEquals("The Test Show", compose.onNode(hasTestTag("detail-title"), useUnmergedTree = true).text())
        assertTrue(fake.requests.none { it.contains("/logo") })
    }

    @Test
    fun theTitleIsTextWhileTheLogoLoadsThenTheLogo() {
        fake.logos = true
        fake.logoHold = CountDownLatch(1)
        start()
        waitFor(hasTestTag("hero-title"))
        settle()
        assertTrue("the logo has not come", compose.onAllNodes(logo, useUnmergedTree = true).fetchSemanticsNodes().isEmpty())
        shot("logo-phone-home-loading")
        fake.logoHold!!.countDown()
        waitFor(logo)
        settle()
        assertTrue("the words give way to the logo", compose.onAllNodes(hasTestTag("hero-title"), useUnmergedTree = true).fetchSemanticsNodes().isEmpty())
    }

    @Test
    fun aLogoThatCannotLoadLeavesTheTitleAsText() {
        fake.logos = true
        fake.logosBroken = true
        start()
        waitFor(hasTestTag("hero-title"))
        // Time enough for the failed request to have come back.
        waitFor(SemanticsMatcher("the logo was asked for") { fake.requests.any { it.contains("/logo") } })
        settle()
        assertEquals("The Test Show", compose.onNode(hasTestTag("hero-title"), useUnmergedTree = true).text())
        assertTrue(compose.onAllNodes(logo, useUnmergedTree = true).fetchSemanticsNodes().isEmpty())
        openFromShelf("New Series", "The Test Show")
        settle()
        assertEquals("The Test Show", compose.onNode(hasTestTag("detail-title"), useUnmergedTree = true).text())
        assertFalse(compose.onAllNodes(logo, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty())
        shot("logo-phone-title-page-failed")
    }

    /** The first logo on screen fills its box as far as the 4 : 1 shape allows: as wide as the page lets it, never past the box. */
    private fun assertFits(maxWidthDp: Float, maxHeightDp: Float) {
        val bounds = compose.onAllNodes(logo, useUnmergedTree = true).onFirst().fetchSemanticsNode().boundsInRoot
        val density = compose.density.density
        val width = bounds.width / density
        val height = bounds.height / density
        assertTrue("$width x $height dp is past the box $maxWidthDp x $maxHeightDp", width <= maxWidthDp + 0.5f && height <= maxHeightDp + 0.5f)
        assertEquals("the logo keeps its 4 : 1 shape ($width x $height dp)", 4f, width / height, 0.1f)
        // The phone is 360 dp wide with 16 dp gutters: the logo is as wide as that lets it be.
        assertTrue("$width dp is not as wide as the page allows", width >= 320f)
    }

    private fun androidx.compose.ui.test.SemanticsNodeInteraction.description(): String =
        fetchSemanticsNode().config.getOrNull(SemanticsProperties.ContentDescription)?.joinToString(" ").orEmpty()

    private fun androidx.compose.ui.test.SemanticsNodeInteraction.text(): String =
        fetchSemanticsNode().config.getOrNull(SemanticsProperties.Text)?.joinToString(" ") { it.text }.orEmpty()

    private fun settle() {
        repeat(25) {
            Thread.sleep(40)
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(50))
        }
        compose.waitForIdle()
    }

    private fun waitFor(matcher: SemanticsMatcher, timeoutMs: Long = 15_000) {
        try {
            compose.waitUntil(timeoutMs) {
                shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(50))
                compose.onAllNodes(matcher, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()
            }
        } catch (e: Throwable) {
            shot("logo-failure")
            throw e
        }
    }

    private fun shot(name: String) {
        compose.waitForIdle()
        val view = compose.activity.window.decorView
        val bitmap = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
        compose.runOnUiThread { view.draw(Canvas(bitmap)) }
        File(shots, "$name.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }
}
