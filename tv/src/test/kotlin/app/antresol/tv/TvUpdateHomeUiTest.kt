package app.antresol.tv

import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.KeyEvent
import androidx.activity.ComponentActivity
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.DpRect
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.antresol.core.model.Profile
import app.antresol.core.session.AuthState
import app.antresol.fixtures.FakeServer
import app.antresol.tv.ui.components.ScreenPaddingH
import app.antresol.tv.ui.home.UpdateCardTags
import app.antresol.ui.update.UpdateBanner
import app.antresol.tv.ui.shell.MainShell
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
import java.util.concurrent.TimeUnit
import kotlin.math.abs

/**
 * «Доступно обновление» on the real TV Home against [FakeServer] (its `/api/about` names a newer release): the card sits
 * under the hero on the screen's edge, Down from the hero reaches «Обновить». Screenshot: `tv/build/screenshots/update-card-tv-home.png`.
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [34], qualifiers = "ru-w960dp-h540dp-land-television-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class TvUpdateHomeUiTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val fake = FakeServer()
    private val app get() = ApplicationProvider.getApplicationContext<AntresolTvApp>()

    @After
    fun tearDown() = fake.shutdown()

    @Test
    fun theCardSitsUnderTheHeroAndDownReachesUpdate() {
        // One build newer than this one, whatever its version code (CI builds it from the run number: a fixed 93 was older there).
        val build = BuildConfig.VERSION_CODE % 1_000_000 + 1
        fake.appRelease = """{"version":"1.1.0","versionCode":$build,"tvVersionCode":${1_000_000 + build},"page":"https://github.com/o/r/releases/tag/v1.1.0"}"""
        fake.start()
        val session = app.session
        runBlocking {
            session.restore()
            if (session.state.value !is AuthState.NoServer) session.changeServer()
            session.connect(fake.baseUrl)
            session.signIn(Profile(1, "Alex", "grad-3"), null)
        }
        coil.Coil.setImageLoader(app.newImageLoader().newBuilder().crossfade(false).build())
        app.updates.onForeground()
        // The server's answer first (the model's state), then the screen: a miss says which side it was.
        compose.waitUntil(10_000) {
            ShadowLooper.idleMainLooper(50, TimeUnit.MILLISECONDS)
            app.updates.state.value is UpdateBanner.Available
        }
        compose.setContent {
            val state by session.state.collectAsState()
            (state as? AuthState.SignedIn)?.let { AntresolTvTheme { MainShell(session, it) } }
        }
        waitFor(hasTestTag("hero-title"))
        waitFor(isFocused())
        waitFor(hasTestTag(UpdateCardTags.CARD))
        settle()
        key(KeyEvent.KEYCODE_DPAD_DOWN)
        settle()
        compose.onNodeWithTag(UpdateCardTags.UPDATE).assertIsFocused()

        // On the screen's edge like the hero's words and the rows: 48 dp from the left.
        val card = compose.onNodeWithTag(UpdateCardTags.CARD).getBoundsInRoot()
        val hero = compose.onNodeWithTag("hero-title", useUnmergedTree = true).getBoundsInRoot()
        val update = compose.onNodeWithTag(UpdateCardTags.UPDATE).getBoundsInRoot()
        val title = compose.onNodeWithTag(UpdateCardTags.TEXTS, useUnmergedTree = true).getBoundsInRoot()
        File("build/screenshots").apply { mkdirs() }.resolve("update-card-tv-home.txt").writeText(
            "card=$card\nhero=$hero\nupdate=$update\ntexts=$title\n",
        )
        assertEquals(ScreenPaddingH.value, card.left.value, 0.5f)
        assertEquals(hero.left.value, card.left.value, 0.5f)
        // The words and the pills share a centre line.
        assertTrue("$title vs $update", abs(centre(title) - centre(update)) <= 1f)
        shot("update-card-tv-home")
    }

    private fun centre(r: DpRect) = (r.top.value + r.bottom.value) / 2

    private fun key(code: Int) {
        compose.runOnUiThread {
            compose.activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, code))
            compose.activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, code))
        }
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
            shot("update-card-tv-home-failure")
            throw e
        }
    }

    private fun shot(name: String) {
        if (compose.mainClock.autoAdvance) compose.waitForIdle()
        val view = compose.activity.window.decorView
        val bitmap = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
        compose.runOnUiThread { view.draw(Canvas(bitmap)) }
        File("build/screenshots").apply { mkdirs() }.resolve("$name.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }
}
