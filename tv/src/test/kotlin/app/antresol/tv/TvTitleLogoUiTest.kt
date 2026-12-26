package app.antresol.tv

import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.KeyEvent
import androidx.activity.ComponentActivity
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onFirst
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.antresol.core.model.Profile
import app.antresol.core.session.AuthState
import app.antresol.fixtures.FakeServer
import app.antresol.tv.ui.components.TopNavHeight
import app.antresol.tv.ui.components.TitleLogoSizes
import app.antresol.tv.ui.shell.MainShell
import app.antresol.ui.components.TitleArtTags
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowLooper
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * A title's logo in place of its words on the TV, against [FakeServer] (`logos`: the series has a wide transparent logo):
 * on the Home hero and the header of a title page; while it loads and when it cannot load the title stays text.
 * Screenshots go to `tv/build/screenshots/logo-*.png`.
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [34], qualifiers = "en-w960dp-h540dp-land-television-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class TvTitleLogoUiTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val fake = FakeServer()
    private val app get() = ApplicationProvider.getApplicationContext<AntresolTvApp>()
    private val shots = File("build/screenshots").apply { mkdirs() }
    private val logo = hasTestTag(TitleArtTags.LOGO)

    private fun start(waitForTitle: SemanticsMatcher) {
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
        waitFor(waitForTitle)
        waitFor(isFocused())
    }

    @After
    fun tearDown() = fake.shutdown()

    private fun openDetails() {
        key(KeyEvent.KEYCODE_DPAD_RIGHT) // hero Play → Details
        key(KeyEvent.KEYCODE_DPAD_CENTER)
        waitFor(hasTestTag("page/detail"))
        settle()
    }

    @Test
    fun theHeroAndTheTitlePageDrawTheLogoInsteadOfTheTitle() {
        fake.logos = true
        start(logo)
        settle()
        assertTrue(compose.onAllNodes(hasTestTag("hero-title"), useUnmergedTree = true).fetchSemanticsNodes().isEmpty())
        assertEquals("The Test Show", compose.onAllNodes(logo, useUnmergedTree = true).onFirst().description())
        assertFits(TitleLogoSizes.hero.maxWidth.value, TitleLogoSizes.hero.maxHeight.value)
        shot("logo-tv-home-hero")

        openDetails()
        waitFor(logo)
        assertTrue(compose.onAllNodes(hasTestTag("detail-title"), useUnmergedTree = true).fetchSemanticsNodes().isEmpty())
        assertFits(TitleLogoSizes.page.maxWidth.value, TitleLogoSizes.page.maxHeight.value)
        shot("logo-tv-title-page")
        // The original of the logo, never the server's smaller JPEG copy.
        val asked = fake.requests.filter { it.contains("/logo") }
        assertTrue(asked.toString(), asked.isNotEmpty() && asked.none { it.contains('?') })
    }

    /** A tester's photo: a logo, a long overview and two lines of buttons pushed the top of the header behind the nav. */
    @Test
    fun aLongHeaderStartsUnderTheNav() {
        fake.logos = true
        fake.longHeader = true
        start(logo)
        openDetails()
        waitFor(logo)
        settle()
        shot("logo-tv-title-page-long")
        val top = compose.onAllNodes(androidx.compose.ui.test.hasText("SHOW"), useUnmergedTree = true).onFirst().fetchSemanticsNode().boundsInRoot.top / compose.density.density
        assertTrue("the header starts at $top dp, behind the nav", top >= TopNavHeight.value)
    }

    @Test
    fun withoutLogosEveryTitleIsText() {
        start(hasTestTag("hero-title"))
        settle()
        assertEquals("The Test Show", compose.onNode(hasTestTag("hero-title"), useUnmergedTree = true).text())
        assertTrue(compose.onAllNodes(logo, useUnmergedTree = true).fetchSemanticsNodes().isEmpty())
        shot("logo-tv-home-hero-text")
        openDetails()
        assertEquals("The Test Show", compose.onNode(hasTestTag("detail-title"), useUnmergedTree = true).text())
        assertTrue(fake.requests.none { it.contains("/logo") })
        shot("logo-tv-title-page-text")
    }

    @Test
    fun theTitleIsTextWhileTheLogoLoadsThenTheLogo() {
        fake.logos = true
        fake.logoHold = CountDownLatch(1)
        start(hasTestTag("hero-title"))
        settle()
        assertTrue("the logo has not come", compose.onAllNodes(logo, useUnmergedTree = true).fetchSemanticsNodes().isEmpty())
        fake.logoHold!!.countDown()
        waitFor(logo)
        settle()
        assertTrue("the words give way to the logo", compose.onAllNodes(hasTestTag("hero-title"), useUnmergedTree = true).fetchSemanticsNodes().isEmpty())
    }

    @Test
    fun aLogoThatCannotLoadLeavesTheTitleAsText() {
        fake.logos = true
        fake.logosBroken = true
        start(hasTestTag("hero-title"))
        waitFor(SemanticsMatcher("the logo was asked for") { fake.requests.any { it.contains("/logo") } })
        settle()
        assertEquals("The Test Show", compose.onNode(hasTestTag("hero-title"), useUnmergedTree = true).text())
        assertTrue(compose.onAllNodes(logo, useUnmergedTree = true).fetchSemanticsNodes().isEmpty())
        openDetails()
        assertEquals("The Test Show", compose.onNode(hasTestTag("detail-title"), useUnmergedTree = true).text())
        assertTrue(compose.onAllNodes(logo, useUnmergedTree = true).fetchSemanticsNodes().isEmpty())
    }

    /** The first logo on screen fills its box as far as the 4 : 1 shape allows, never past it. */
    private fun assertFits(maxWidthDp: Float, maxHeightDp: Float) {
        val bounds = compose.onAllNodes(logo, useUnmergedTree = true).onFirst().fetchSemanticsNode().boundsInRoot
        val density = compose.density.density
        val width = bounds.width / density
        val height = bounds.height / density
        assertTrue("$width x $height dp is past the box $maxWidthDp x $maxHeightDp", width <= maxWidthDp + 0.5f && height <= maxHeightDp + 0.5f)
        assertEquals("the logo keeps its 4 : 1 shape ($width x $height dp)", 4f, width / height, 0.1f)
        // 4 : 1 in a 420 x 110 box is 420 x 105: the width is the limit.
        assertEquals("the logo is as wide as its box", maxWidthDp, width, 1f)
    }

    private fun SemanticsNodeInteraction.description(): String =
        fetchSemanticsNode().config.getOrNull(SemanticsProperties.ContentDescription)?.joinToString(" ").orEmpty()

    private fun SemanticsNodeInteraction.text(): String =
        fetchSemanticsNode().config.getOrNull(SemanticsProperties.Text)?.joinToString(" ") { it.text }.orEmpty()

    private fun press(code: Int) {
        compose.runOnUiThread {
            compose.activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, code))
            compose.activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, code))
        }
    }

    private fun key(code: Int) {
        press(code)
        compose.waitForIdle()
        Thread.sleep(150)
        ShadowLooper.idleMainLooper(50, TimeUnit.MILLISECONDS)
        compose.waitForIdle()
    }

    private fun settle() {
        repeat(20) {
            Thread.sleep(50)
            ShadowLooper.idleMainLooper(50, TimeUnit.MILLISECONDS)
            compose.mainClock.advanceTimeBy(50)
        }
        compose.waitForIdle()
    }

    private fun waitFor(matcher: SemanticsMatcher, timeoutMs: Long = 10_000) {
        try {
            compose.waitUntil(timeoutMs) {
                Thread.sleep(10)
                ShadowLooper.idleMainLooper(50, TimeUnit.MILLISECONDS)
                if (!compose.mainClock.autoAdvance) compose.mainClock.advanceTimeBy(16)
                compose.onAllNodes(matcher, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()
            }
        } catch (e: Throwable) {
            shot("logo-tv-failure")
            throw e
        }
    }

    private fun shot(name: String) {
        if (compose.mainClock.autoAdvance) compose.waitForIdle()
        val view = compose.activity.window.decorView
        val bitmap = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
        compose.runOnUiThread { view.draw(Canvas(bitmap)) }
        File(shots, "$name.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }
}
