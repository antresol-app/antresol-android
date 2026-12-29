package app.antresol.tv.ui.home

import android.view.KeyEvent
import androidx.activity.ComponentActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.antresol.core.model.Card
import app.antresol.core.model.Kind
import app.antresol.tv.AntresolTvTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** Home's hero: the remote steps through its items, and an answer that changes nothing to see draws nothing anew. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [34], qualifiers = "en-w960dp-h540dp-land-television-xhdpi")
class HeroInfoTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private var index by mutableIntStateOf(0)
    private var cards by mutableStateOf((1..5L).map { Card(id = it, kind = Kind.MOVIE, title = "Movie $it", year = 2000) })

    private fun show() {
        compose.setContent {
            AntresolTvTheme {
                val details = remember { FocusRequester() }
                LaunchedEffect(Unit) { details.requestFocus() }
                val card = cards[index]
                HeroInfo(
                    card = card,
                    heroSource = null,
                    count = cards.size,
                    index = index,
                    playButton = { HeroPlayButton(card, onClick = {}) },
                    detailsButton = { HeroDetailsButton(onClick = {}, modifier = Modifier.focusRequester(details)) },
                    onStep = { index = Math.floorMod(index + it, cards.size) },
                )
            }
        }
        compose.waitForIdle()
    }

    @Test
    fun aHeldKeyMovesByOneItem() {
        show()
        compose.runOnUiThread {
            for (repeat in 0..22) compose.activity.dispatchKeyEvent(KeyEvent(0, repeat * 50L, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_RIGHT, repeat))
            compose.activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_DPAD_RIGHT))
        }
        compose.waitForIdle()
        assertEquals(1, index)
        compose.runOnUiThread { compose.activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_RIGHT)) }
        compose.waitForIdle()
        assertEquals("a press of its own goes on", 2, index)
    }

    /** With the clock stopped nobody else tells the composition that a value changed. */
    private fun change(block: () -> Unit) = compose.runOnUiThread {
        block()
        Snapshot.sendApplyNotifications()
    }

    @Test
    fun newProgressAloneDoesNotFadeTheTitleIntoItself() {
        show()
        compose.mainClock.autoAdvance = false
        change { cards = cards.map { it.copy(progress = 0.4) } }
        compose.mainClock.advanceTimeBy(100)
        compose.onAllNodesWithTag("hero-title").assertCountEquals(1)
        // Another title does fade: the old one is still there for a moment.
        change { index = 1 }
        compose.mainClock.advanceTimeBy(100)
        compose.onAllNodesWithTag("hero-title").assertCountEquals(2)
        compose.mainClock.autoAdvance = true
    }
}
