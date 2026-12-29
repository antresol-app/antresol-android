package app.antresol.tv.ui.shell

import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.antresol.tv.AntresolTvTheme
import app.antresol.tv.ui.components.ScreenPaddingH
import app.antresol.ui.theme.AntresolColors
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
import app.antresol.tv.R as TvR
import app.antresol.ui.R as UiR

/**
 * The top bar's right end with a long now-playing title: the chip, the gear and the avatar must stay to the right of the
 * centred pill of tabs (its last tab) and inside the page margin, and not overlap each other, in both languages (Russian
 * has the longer tab names). Sizes are in canvas dp (px × 960 / window width). Screenshots go to
 * `tv/build/screenshots/topnav-*.png`.
 */
abstract class TvTopNavLayoutBase {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val shots = File("build/screenshots").apply { mkdirs() }

    private fun string(id: Int) = compose.activity.getString(id)

    @Test
    fun aLongNowPlayingTitleStaysClearOfTheTabsAndTheOtherButtons() {
        compose.setContent {
            AntresolTvTheme {
                Box(Modifier.fillMaxSize().background(AntresolColors.Background)) {
                    TopNav(
                        selected = NavTab.Music,
                        contextTab = null,
                        userName = "Alex",
                        avatar = "grad-3",
                        photoUrl = null,
                        nowPlaying = LONG_TITLE,
                        nowPlayingActive = false,
                        onSelect = {},
                        onNowPlaying = {},
                        onSwitchProfile = {},
                        onSettings = {},
                        onFocusChanged = {},
                        onEnterContent = { false },
                    )
                }
            }
        }
        settle()
        shot("topnav-${string(UiR.string.nav_music)}")

        val lastTab = compose.onNode(hasClickAction() and hasText(string(UiR.string.nav_music))).canvas()
        val chip = compose.onNode(hasClickAction() and hasContentDescription(string(TvR.string.now_playing), substring = true)).canvas()
        val gear = compose.onNode(hasClickAction() and hasContentDescription(string(UiR.string.nav_settings))).canvas()
        val avatar = compose.onNode(hasClickAction() and hasContentDescription(string(UiR.string.nav_switch_profile))).canvas()

        // A screen reader says what plays, which the chip may cut.
        compose.onNode(hasClickAction() and hasContentDescription(LONG_TITLE, substring = true)).assertExists()

        val report = "last tab $lastTab, chip $chip, gear $gear, avatar $avatar"
        assertEquals("the chip is as tall as the gear: $report", gear.height, chip.height, 0.6f)
        assertTrue("the chip runs into the tabs: $report", chip.left >= lastTab.right + MIN_GAP)
        assertTrue("the chip and the gear touch: $report", gear.left >= chip.right + MIN_GAP)
        assertTrue("the gear and the avatar touch: $report", avatar.left >= gear.right + MIN_GAP)
        assertTrue("the avatar leaves the page margin: $report", avatar.right <= 960f - ScreenPaddingH.value + 0.5f)
    }

    private fun settle() {
        repeat(10) {
            Thread.sleep(25)
            ShadowLooper.idleMainLooper(50, TimeUnit.MILLISECONDS)
            compose.waitForIdle()
        }
    }

    private fun shot(name: String) {
        val view = compose.activity.window.decorView
        val bitmap = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
        compose.runOnUiThread { view.draw(Canvas(bitmap)) }
        File(shots, "$name.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    /** The node's bounds in canvas dp. */
    private fun SemanticsNodeInteraction.canvas(): Rect {
        val r = fetchSemanticsNode().boundsInRoot
        val scale = compose.activity.window.decorView.width / 960f
        return Rect(r.left / scale, r.top / scale, r.right / scale, r.bottom / scale)
    }

    private companion object {
        /** The least air between neighbours, canvas dp. */
        const val MIN_GAP = 8f

        const val LONG_TITLE = "Symphony No. 9 in D minor, Op. 125 «Choral»: IV. Presto – Allegro assai (Live at the Concert Hall)"
    }
}

@RunWith(AndroidJUnit4::class)
@Config(sdk = [34], qualifiers = "en-w960dp-h540dp-land-television-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class TvTopNavLayoutEnTest : TvTopNavLayoutBase()

@RunWith(AndroidJUnit4::class)
@Config(sdk = [34], qualifiers = "ru-w960dp-h540dp-land-television-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class TvTopNavLayoutRuTest : TvTopNavLayoutBase()
