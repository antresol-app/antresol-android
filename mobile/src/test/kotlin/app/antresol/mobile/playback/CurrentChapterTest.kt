package app.antresol.mobile.playback

import androidx.activity.ComponentActivity
import androidx.compose.material3.Text
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.antresol.mobile.AntresolMobileApp
import app.antresol.mobile.PhoneShell
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** The position of an audiobook moves four times a second; what shows its chapter is drawn again only when that changes. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [34])
class CurrentChapterTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val playback get() = ApplicationProvider.getApplicationContext<AntresolMobileApp>().playback

    @After
    fun tearDown() = compose.runOnUiThread { playback.stop() }

    private fun at(positionMs: Long) {
        val book = PhoneShell.sampleBook()
        compose.runOnUiThread {
            playback.showForTest(NowPlaying(MediaRef.BookPart(book.card.id, 0, 11), book.card.title, "", "", "", false, 0, false, 0, book.durationMs), positionMs, book.durationMs, book)
        }
    }

    @Test
    fun aMoveOfThePositionIsNotAChapter() {
        var drawn = 0
        at(21_000)
        compose.setContent {
            Text(playback.currentChapter?.title.orEmpty())
            SideEffect { drawn++ }
        }
        compose.onNodeWithText("Middle").assertExists()
        assertEquals(1, drawn)
        for (second in 22L..35) {
            at(second * 1_000)
            compose.waitForIdle()
        }
        assertEquals(1, drawn)
        at(41_000)
        compose.onNodeWithText("Ending").assertExists()
        assertEquals(2, drawn)
    }
}
