package app.antresol.mobile.player

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.antresol.core.api.AntresolClient
import app.antresol.core.channels.LiveApi
import app.antresol.core.model.Channel
import app.antresol.core.model.ChannelProgram
import app.antresol.core.model.PlaybackPrefs
import app.antresol.ui.playback.LivePlayerViewModel
import app.antresol.ui.theme.AntresolTheme
import java.time.Instant
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.awaitCancellation
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowLooper

/**
 * The channel page of a phone says «LIVE» and the programme's progress once: on the picture's controls only where the
 * page under the picture does not show them (full screen, or its list scrolled past them). The stream never opens.
 */
@RunWith(AndroidJUnit4::class)
class LivePortraitOnceTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val now = System.currentTimeMillis()
    private fun iso(ms: Long) = Instant.ofEpochMilli(ms).toString()
    private val program = ChannelProgram(id = "p", itemId = 1, kind = "movie", title = "A Film", start = iso(now - 600_000), end = iso(now + 600_000))
    private val channels = (1..12).map { Channel(id = it.toLong(), number = it, name = "Channel $it", now = program) }

    private val api = object : LiveApi {
        override suspend fun channels() = channels
        override suspend fun guide(channelId: Long) = listOf(program)
        override suspend fun open(channelId: Long): String = awaitCancellation()
        override suspend fun setLast(channelId: Long) = Unit
        override suspend fun setFavorite(channelId: Long, favorite: Boolean) = Unit
        override suspend fun prefs() = PlaybackPrefs()
    }

    private fun open(channel: Long, fullscreen: Boolean) {
        val viewModel = LivePlayerViewModel(ApplicationProvider.getApplicationContext(), AntresolClient("http://server.test"), channelId = channel, api = api)
        // The clock is driven by hand: the spinner of a starting channel never idles.
        compose.mainClock.autoAdvance = false
        compose.setContent {
            AntresolTheme {
                LivePlayerScreen(viewModel, inPictureInPicture = false, canPictureInPicture = false, fullscreen = fullscreen, onPictureInPicture = {}, onToggleFullscreen = {}, onExit = {})
            }
        }
        repeat(20) {
            ShadowLooper.idleMainLooper(100, TimeUnit.MILLISECONDS)
            compose.mainClock.advanceTimeBy(100)
        }
    }

    private fun onPicture() = compose.onAllNodesWithTag("live-progress", useUnmergedTree = true).fetchSemanticsNodes().size
    private fun badges() = compose.onAllNodesWithText("LIVE", useUnmergedTree = true).fetchSemanticsNodes().size

    @Test
    @Config(sdk = [35], qualifiers = "en-w411dp-h891dp-port-xhdpi")
    fun thePortraitPageSaysItOnce() {
        open(channel = 1, fullscreen = false)
        assertEquals("the progress is not repeated on the picture", 0, onPicture())
        assertEquals(1, badges())
    }

    /** A channel far down the list: the page opens scrolled to it, past the programme, so the picture says it. */
    @Test
    @Config(sdk = [35], qualifiers = "en-w411dp-h891dp-port-xhdpi")
    fun thePictureSaysItWhenThePageIsScrolledPastIt() {
        open(channel = 9, fullscreen = false)
        assertEquals(1, onPicture())
        assertEquals(1, badges())
    }

    @Test
    @Config(sdk = [35], qualifiers = "en-w891dp-h411dp-land-xhdpi")
    fun theFullScreenPictureSaysIt() {
        open(channel = 1, fullscreen = true)
        assertEquals(1, onPicture())
        assertEquals(1, badges())
    }
}
