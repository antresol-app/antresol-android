package app.antresol.mobile

import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Looper
import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.antresol.core.model.Profile
import app.antresol.core.session.AuthState
import app.antresol.fixtures.FakeServer
import app.antresol.mobile.ui.components.LocalPosterZoom
import app.antresol.mobile.ui.components.PageGutter
import app.antresol.mobile.ui.home.UpdateBannerTags
import app.antresol.ui.update.UpdateBanner
import app.antresol.mobile.ui.shell.MainShell
import app.antresol.ui.theme.AntresolTheme
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.time.Duration

/**
 * «Доступно обновление» on the real phone Home against [FakeServer] (its `/api/about` names a newer release; Play says
 * nothing in a test): the banner under the header, on the page's gutters. Screenshot: `mobile/build/screenshots/update-banner-phone-home.png`.
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [34], qualifiers = "ru-w360dp-h800dp-port-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class PhoneUpdateHomeUiTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val fake = FakeServer()
    private val app get() = ApplicationProvider.getApplicationContext<AntresolMobileApp>()

    @After
    fun tearDown() = fake.shutdown()

    @Test
    fun theBannerSitsUnderTheHeaderOnThePageGutters() {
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
        val state = session.state.value as AuthState.SignedIn
        coil.Coil.setImageLoader(app.newImageLoader().newBuilder().crossfade(false).build())
        app.updates.server.onForeground()
        // The server's answer first (the model's state), then the screen: a miss says which side it was.
        compose.waitUntil(10_000) {
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(50))
            app.updates.server.state.value is UpdateBanner.Available
        }
        compose.setContent { CompositionLocalProvider(LocalPosterZoom provides false) { AntresolTheme { MainShell(session, state) } } }
        waitFor(hasTestTag(UpdateBannerTags.BANNER))
        repeat(3) { settle() } // the posters
        val banner = compose.onNodeWithTag(UpdateBannerTags.BANNER).getBoundsInRoot()
        val root = compose.onRoot().getBoundsInRoot()
        File("build/screenshots").apply { mkdirs() }.resolve("update-banner-phone-home.txt").writeText("banner=$banner\nroot=$root\n")
        assertEquals(PageGutter.value, banner.left.value, 0.5f)
        assertEquals(PageGutter.value, (root.right - banner.right).value, 0.5f)
        shot("update-banner-phone-home")
    }

    private fun settle() {
        repeat(25) {
            Thread.sleep(40)
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(50))
        }
        compose.waitForIdle()
    }

    private fun waitFor(matcher: SemanticsMatcher, timeoutMs: Long = 15_000, optional: Boolean = false) {
        try {
            compose.waitUntil(timeoutMs) {
                shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(50))
                compose.onAllNodes(matcher, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()
            }
        } catch (e: Throwable) {
            if (optional) return
            shot("update-banner-phone-home-failure")
            throw e
        }
    }

    private fun shot(name: String) {
        compose.waitForIdle()
        val view = compose.activity.window.decorView
        val bitmap = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
        compose.runOnUiThread { view.draw(Canvas(bitmap)) }
        File("build/screenshots").apply { mkdirs() }.resolve("$name.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }
}
