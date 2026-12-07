package app.antresol.tv.ui.shell

import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.KeyEvent
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.type
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.antresol.core.model.Offer
import app.antresol.core.model.OfferItem
import app.antresol.core.model.OfferSender
import app.antresol.tv.AntresolTvTheme
import app.antresol.tv.autostart.AutostartLauncher
import app.antresol.tv.autostart.AutostartTarget
import app.antresol.tv.ui.components.OfferTags
import app.antresol.tv.ui.components.PillButton
import app.antresol.tv.ui.player.PlayerTags
import app.antresol.tv.ui.player.PlayingOverlayContent
import app.antresol.tv.ui.player.TransportActions
import app.antresol.tv.ui.player.TransportState
import app.antresol.ui.sendto.OfferCheckReason
import kotlinx.coroutines.delay
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/**
 * «Продолжить на TV»'s banner ([OfferOverlay]) over the playing overlay of the video player (its clock ticks as a playing
 * film's would) and over a page, with D-pad key events: it never takes the focus by itself, Up reaches it, Back declines. Screenshots go to `tv/build/screenshots/offer-*.png`.
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [34], qualifiers = "en-w960dp-h540dp-land-television-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class OfferBannerUiTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val shots = File("build/screenshots").apply { mkdirs() }

    private val sent = Offer(
        id = 5,
        from = OfferSender(2, "Anna", "grad-2"),
        title = "Arrival",
        item = OfferItem(19),
        positionMs = 43_000,
        expiresAt = "2099-01-01T00:00:00Z",
    )

    private var offer by mutableStateOf<Offer?>(sent)
    private var positionMs by mutableLongStateOf(31_000)
    private var playing = true
    private var toggles = 0
    private var watched = 0
    private var declined = 0
    private var abandoned = 0
    private var busy by mutableStateOf(false)
    private var exits = 0
    private var pageClicks = 0

    private fun overPlayer() {
        // The film's clock ticks forever: time moves only when the test says.
        compose.mainClock.autoAdvance = false
        compose.setContent {
            AntresolTvTheme {
                OfferOverlay(
                    offer = offer,
                    overPlayer = true,
                    waits = false,
                    photoUrl = null,
                    onWatch = { watched++ },
                    onNotNow = {
                        declined++
                        offer = null
                    },
                    busy = busy,
                    onAbandon = {
                        abandoned++
                        busy = false
                        offer = null
                    },
                    modifier = Modifier.fillMaxSize(),
                ) {
                    // The film plays: its clock moves on by itself, as long as nothing pauses it.
                    LaunchedEffect(Unit) {
                        while (true) {
                            delay(1_000)
                            if (playing) positionMs += 1_000
                        }
                    }
                    androidx.activity.compose.BackHandler { exits++ }
                    PlayingOverlayContent(
                        transport = TransportState(
                            positionMs = { positionMs }, bufferedMs = { positionMs + 60_000 }, durationMs = 600_000, playing = true,
                            audioChoice = true, subtitleChoice = true, nextEpisode = false,
                        ),
                        isPlaying = true,
                        busy = false,
                        title = {},
                        actions = TransportActions(
                            onSeek = {},
                            onToggle = {
                                toggles++
                                playing = !playing
                            },
                            onNext = {},
                            onScrubKey = { false },
                            onMediaKey = { false },
                            // As the player's: every press shows the controls.
                            onHiddenKey = { event, show ->
                                if (event.type == KeyEventType.KeyDown) show()
                                true
                            },
                        ),
                        menuContent = { _, _ -> },
                    )
                }
            }
        }
        compose.waitForIdle()
        // The controls fade after 5 s of playing: the overlay itself holds the focus then, as during a film.
        repeat(16) { advance(500) }
    }

    /** Review Focus 1: the film plays on under the banner, which takes no focus until Up; OK then is «Смотреть». */
    @Test
    fun bannerDuringPlaybackKeepsPlaying() {
        overPlayer()
        compose.onNodeWithTag(OfferTags.HINT).assertExists()
        compose.onNodeWithText("▲ Watch").assertExists()
        compose.onNodeWithText("Continue Arrival from 0:43?").assertExists()
        compose.onNodeWithText("from Anna").assertExists()
        compose.onNodeWithTag(OfferTags.WATCH).assertDoesNotExist()
        assertBannerUnfocused()
        compose.onNodeWithTag(PlayerTags.SEEK_BAR).assertDoesNotExist() // the controls faded, as during a film
        val before = positionMs
        advance(4_000)
        assertTrue("the film stopped under the banner: $before → $positionMs", positionMs - before >= 3_000)
        shot("offer-tv-over-film")

        key(KeyEvent.KEYCODE_DPAD_UP)
        compose.onNodeWithTag(OfferTags.WATCH).assertIsFocused()
        compose.onNodeWithTag(PlayerTags.SEEK_BAR).assertDoesNotExist() // Up did not bring the player's controls
        val armed = positionMs
        advance(7_000) // past the controls' own fade: the player must not take the focus back meanwhile
        compose.onNodeWithTag(OfferTags.WATCH).assertIsFocused()
        assertTrue("the film stopped when the buttons came", positionMs > armed)
        shot("offer-tv-watch-focused")

        key(KeyEvent.KEYCODE_DPAD_CENTER)
        assertEquals(1, watched)
        assertEquals("OK on «Смотреть» paused the film", 0, toggles)
    }

    @Test
    fun notNowReturnsFocus() {
        overPlayer()
        key(KeyEvent.KEYCODE_DPAD_UP)
        compose.onNodeWithTag(OfferTags.WATCH).assertIsFocused()
        key(KeyEvent.KEYCODE_DPAD_RIGHT)
        compose.onNodeWithTag(OfferTags.NOT_NOW).assertIsFocused()
        key(KeyEvent.KEYCODE_DPAD_CENTER)
        assertEquals(1, declined)
        advance(500)
        compose.onNodeWithTag(OfferTags.BANNER).assertDoesNotExist()
        // The player has the remote again: OK pauses, Up shows its controls.
        assertTrue("nothing has the focus", compose.onAllNodes(isFocused()).fetchSemanticsNodes().isNotEmpty())
        assertBannerUnfocused()
        key(KeyEvent.KEYCODE_DPAD_UP)
        compose.onNodeWithTag(PlayerTags.SEEK_BAR).assertExists()
        assertEquals(0, watched)
        shot("offer-tv-after-not-now")
    }

    @Test
    fun backOnTheButtonsDeclines() {
        overPlayer()
        key(KeyEvent.KEYCODE_DPAD_UP)
        compose.onNodeWithTag(OfferTags.WATCH).assertIsFocused()
        key(KeyEvent.KEYCODE_BACK)
        advance(500)
        assertEquals("Back on the banner is «Не сейчас»", 1, declined)
        assertEquals("Back on the banner left the player", 0, exits)
        compose.onNodeWithTag(OfferTags.BANNER).assertDoesNotExist()
        assertTrue("nothing has the focus", compose.onAllNodes(isFocused()).fetchSemanticsNodes().isNotEmpty())
        assertEquals(0, watched)
    }

    /** Off the player the banner comes while the viewer is on the page: the focus stays there, and an OK is the page's. */
    @Test
    fun shellBannerNeverTakesTheFocus() {
        offer = null
        shell()
        compose.onNodeWithTag("page-top").assertIsFocused()
        offer = sent
        androidx.compose.runtime.snapshots.Snapshot.sendApplyNotifications() // see [key]
        compose.waitForIdle()
        key(KeyEvent.KEYCODE_DPAD_CENTER) // pressed as the banner arrives
        advance(1_000)
        compose.onNodeWithTag(OfferTags.HINT).assertExists()
        compose.onNodeWithTag(OfferTags.WATCH).assertDoesNotExist()
        compose.onNodeWithTag("page-top").assertIsFocused()
        assertEquals(1, pageClicks)
        assertEquals("the banner started playback by itself", 0, watched)
        assertBannerUnfocused()
        shot("offer-tv-shell-hint")
    }

    /** Up moves through the page as usual; from its top (nowhere else to go) it reaches the banner; Back declines it. */
    @Test
    fun upFromTheTopReachesTheBannerAndBackDeclines() {
        shell()
        compose.onNodeWithTag("page-top").assertIsFocused()
        key(KeyEvent.KEYCODE_DPAD_DOWN)
        compose.onNodeWithTag("page-below").assertIsFocused()
        key(KeyEvent.KEYCODE_DPAD_UP)
        compose.onNodeWithTag("page-top").assertIsFocused()
        assertBannerUnfocused()
        key(KeyEvent.KEYCODE_DPAD_UP)
        compose.onNodeWithTag(OfferTags.WATCH).assertIsFocused()
        assertTrue(bannerFocused)
        shot("offer-tv-shell-en")
        // Down leaves it for the page: the banner is a hint again.
        key(KeyEvent.KEYCODE_DPAD_DOWN)
        advance(300)
        compose.onNodeWithTag(OfferTags.WATCH).assertDoesNotExist()
        compose.onNodeWithTag(OfferTags.HINT).assertExists()
        assertBannerUnfocused()
        key(KeyEvent.KEYCODE_DPAD_UP)
        key(KeyEvent.KEYCODE_DPAD_UP)
        compose.onNodeWithTag(OfferTags.WATCH).assertIsFocused()
        key(KeyEvent.KEYCODE_BACK)
        advance(500)
        assertEquals(1, declined)
        compose.onNodeWithTag(OfferTags.BANNER).assertDoesNotExist()
        compose.onNodeWithTag("page-top").assertIsFocused()
        assertEquals(0, watched)
        assertEquals(0, pageClicks)
    }

    /** «Смотреть» waits for the server: a spinner in place of the play icon, and the buttons stay. */
    @Test
    fun watchWaitingShowsASpinner() {
        shell()
        key(KeyEvent.KEYCODE_DPAD_UP)
        compose.onNodeWithTag(OfferTags.WATCH).assertIsFocused()
        compose.onNodeWithTag(OfferTags.BUSY, useUnmergedTree = true).assertDoesNotExist()
        key(KeyEvent.KEYCODE_DPAD_CENTER)
        assertEquals(1, watched)
        serverWaits(true)
        compose.onNodeWithTag(OfferTags.BUSY, useUnmergedTree = true).assertExists()
        compose.onNodeWithTag(OfferTags.WATCH).assertIsFocused()
        shot("offer-tv-shell-busy")
        // The answer came and the offer stayed (a server fault): the play icon is back.
        serverWaits(false)
        compose.onNodeWithTag(OfferTags.BUSY, useUnmergedTree = true).assertDoesNotExist()
        compose.onNodeWithTag(OfferTags.WATCH).assertExists()
    }

    /** Back while «Смотреть» waits gives the wait up, wherever the focus is; it never reaches the page. */
    @Test
    fun backWhileWatchingAbandonsTheWait() {
        shell()
        key(KeyEvent.KEYCODE_DPAD_UP)
        key(KeyEvent.KEYCODE_DPAD_CENTER)
        serverWaits(true)
        key(KeyEvent.KEYCODE_BACK)
        advance(500)
        assertEquals(1, abandoned)
        assertEquals("Back declined as a plain «Не сейчас»", 0, declined)
        compose.onNodeWithTag(OfferTags.BANNER).assertDoesNotExist()
        compose.onNodeWithTag("page-top").assertIsFocused()
        assertEquals(1, watched)
    }

    @Test
    fun backWhileWatchingWithTheFocusOnThePage() {
        shell()
        key(KeyEvent.KEYCODE_DPAD_UP)
        key(KeyEvent.KEYCODE_DPAD_CENTER)
        serverWaits(true)
        key(KeyEvent.KEYCODE_DPAD_DOWN) // off the banner: the buttons stay while it waits
        compose.onNodeWithTag("page-top").assertIsFocused()
        compose.onNodeWithTag(OfferTags.BUSY, useUnmergedTree = true).assertExists()
        key(KeyEvent.KEYCODE_BACK)
        advance(500)
        assertEquals(1, abandoned)
        assertEquals(0, declined)
        compose.onNodeWithTag(OfferTags.BANNER).assertDoesNotExist()
    }

    @Test
    fun backWhileWatchingOverThePlayerStaysInThePlayer() {
        overPlayer()
        key(KeyEvent.KEYCODE_DPAD_UP)
        key(KeyEvent.KEYCODE_DPAD_CENTER)
        serverWaits(true)
        key(KeyEvent.KEYCODE_BACK)
        advance(500)
        assertEquals(1, abandoned)
        assertEquals("Back left the player while «Смотреть» waited", 0, exits)
        assertEquals(0, declined)
    }

    @Test
    @Config(qualifiers = "ru-w960dp-h540dp-land-television-xhdpi")
    fun shellBannerInRussian() {
        shell()
        compose.onNodeWithText("▲ Смотреть").assertExists()
        key(KeyEvent.KEYCODE_DPAD_UP)
        compose.onNodeWithTag(OfferTags.WATCH).assertIsFocused()
        compose.onNodeWithText("Продолжить просмотр Arrival с 0:43?").assertExists()
        compose.onNodeWithText("от Anna").assertExists()
        compose.onNodeWithText("Смотреть").assertExists()
        compose.onNodeWithText("Не сейчас").assertExists()
        shot("offer-tv-shell-ru")
    }

    @Test
    @Config(qualifiers = "ru-w960dp-h540dp-land-television-xhdpi")
    fun hintInRussian() {
        overPlayer()
        compose.onNodeWithText("▲ Смотреть").assertExists()
        shot("offer-tv-over-film-ru")
    }

    @Test
    fun autostartAsksAsAutostart() {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        assertEquals(OfferCheckReason.AUTOSTART, AutostartLauncher.offerCheckReason(AutostartLauncher.intent(context, AutostartTarget.Last)))
        assertEquals(OfferCheckReason.LAUNCH, AutostartLauncher.offerCheckReason(Intent(Intent.ACTION_MAIN)))
        assertEquals(OfferCheckReason.LAUNCH, AutostartLauncher.offerCheckReason(null))
    }

    private var bannerFocused = false

    private fun serverWaits(value: Boolean) {
        busy = value
        androidx.compose.runtime.snapshots.Snapshot.sendApplyNotifications() // see [key]
        compose.waitForIdle()
        advance(100)
    }

    /**
     * A page of two buttons, one under the other, with the focus on the top one (as the shell's page has it); when the
     * banner's buttons go, the page takes the focus back (as the shell does).
     */
    private fun shell() {
        val top = androidx.compose.ui.focus.FocusRequester()
        compose.setContent {
            AntresolTvTheme {
                OfferOverlay(
                    offer = offer,
                    overPlayer = false,
                    waits = false,
                    photoUrl = null,
                    onWatch = { watched++ },
                    onNotNow = {
                        declined++
                        offer = null
                    },
                    busy = busy,
                    onAbandon = {
                        abandoned++
                        busy = false
                        offer = null
                    },
                    onFocusedChange = { focused ->
                        bannerFocused = focused
                        if (!focused) runCatching { top.requestFocus() }
                    },
                    modifier = Modifier.fillMaxSize(),
                ) {
                    androidx.compose.foundation.layout.Column(
                        Modifier.fillMaxSize(),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(24.dp, Alignment.CenterVertically),
                    ) {
                        PillButton("Page", onClick = { pageClicks++ }, modifier = Modifier.focusRequester(top).testTag("page-top"))
                        PillButton("Below", onClick = {}, modifier = Modifier.testTag("page-below"))
                    }
                    LaunchedEffect(Unit) { top.requestFocus() }
                }
            }
        }
        compose.waitForIdle()
        advance(500)
    }

    private fun assertBannerUnfocused() {
        val inBanner = hasTestTag(OfferTags.BANNER) or hasAnyAncestor(hasTestTag(OfferTags.BANNER))
        assertTrue(
            "the banner has the focus",
            compose.onAllNodes(isFocused() and inBanner, useUnmergedTree = true).fetchSemanticsNodes().isEmpty(),
        )
    }

    private fun advance(ms: Long) {
        compose.mainClock.advanceTimeBy(ms)
        compose.waitForIdle()
    }

    /**
     * A D-pad press into Compose's focus system, as the remote sends it: straight to the root, not through the activity
     * (the view system would take a first key to leave a touch mode an earlier test of the run left the window in), and
     * its state changes applied at once (the global snapshot's notifier may belong to an earlier test's looper).
     */
    @OptIn(androidx.compose.ui.test.ExperimentalTestApi::class)
    private fun key(code: Int) {
        compose.onRoot().performKeyInput { pressKey(androidx.compose.ui.input.key.Key(code)) }
        androidx.compose.runtime.snapshots.Snapshot.sendApplyNotifications()
        compose.waitForIdle()
        advance(100)
    }

    private fun shot(name: String) {
        advance(500)
        val view = compose.activity.window.decorView
        val bitmap = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
        compose.runOnUiThread { view.draw(Canvas(bitmap)) }
        File(shots, "$name.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }
}
