package app.antresol.tv.ui.browse

import android.os.SystemClock
import android.view.KeyEvent
import androidx.activity.ComponentActivity
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.antresol.core.api.AntresolClient
import app.antresol.tv.AntresolTvTheme
import java.util.concurrent.TimeUnit
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowLooper

/** Up and Down in a grid of six columns, pressed and held: the column stays, no press is lost, a held Up stops at the first row. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [34], qualifiers = "en-w960dp-h540dp-land-television-xhdpi")
class CardGridKeysTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val server = MockWebServer()

    @After
    fun tearDown() = server.shutdown()

    private val cards get() = hasClickAction() and hasContentDescription("Film ", substring = true)

    /** The grid of [count] films, with focus on film 3 (the third column). */
    private fun show(count: Int = 60, kind: GridKind = GridKind.Movies) {
        val films = (1..count).joinToString(",") { """{"id":$it,"kind":"movie","title":"Film $it","year":2000}""" }
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse =
                if (request.path.orEmpty().let { it.startsWith("/api/items") || it.startsWith("/api/music/albums") }) {
                    MockResponse().setHeader("Content-Type", "application/json").setBody("""{"items":[$films],"total":$count}""")
                } else {
                    MockResponse().setResponseCode(404)
                }
        }
        server.start()
        val viewModel = CardGridViewModel(AntresolClient(server.url("/").toString()), GridSource(kind)) { "$it" }
        compose.setContent {
            AntresolTvTheme { CardGridScreen("Movies", viewModel, onOpen = {}, onScrolledToTop = {}, canTakeFocus = { true }) }
        }
        compose.waitUntil(15_000) {
            ShadowLooper.idleMainLooper(50, TimeUnit.MILLISECONDS)
            focused() == 1
        }
        repeat(2) { step(KeyEvent.KEYCODE_DPAD_RIGHT) }
        assertEquals(3, focused())
    }

    private fun send(action: Int, code: Int, repeat: Int) {
        val now = SystemClock.uptimeMillis()
        compose.activity.dispatchKeyEvent(KeyEvent(now, now, action, code, repeat))
    }

    private fun press(code: Int) = compose.runOnUiThread {
        send(KeyEvent.ACTION_DOWN, code, 0)
        send(KeyEvent.ACTION_UP, code, 0)
    }

    private fun step(code: Int) {
        press(code)
        compose.waitForIdle()
    }

    private fun hold(code: Int, repeats: Int, apartMs: Long) {
        compose.mainClock.autoAdvance = false
        for (i in 0..repeats) {
            compose.runOnUiThread { send(KeyEvent.ACTION_DOWN, code, i) }
            if (apartMs > 0) compose.mainClock.advanceTimeBy(apartMs)
        }
        compose.runOnUiThread { send(KeyEvent.ACTION_UP, code, 0) }
        compose.mainClock.autoAdvance = true
        compose.waitForIdle()
    }

    private fun focusedNode() = compose.onAllNodes(isFocused() and cards).fetchSemanticsNodes().singleOrNull()

    private fun focused(): Int? = focusedNode()?.config?.getOrNull(SemanticsProperties.ContentDescription)?.first()?.substringAfter("Film ")?.toInt()

    private fun assertWhole(step: String) {
        val bounds = focusedNode()!!.boundsInRoot
        val height = compose.activity.window.decorView.height
        assertTrue("$step: $bounds is cut", bounds.height > 360f && bounds.bottom <= height && bounds.top >= 0f)
    }

    @Test
    fun aPressKeepsTheColumn() {
        show()
        for (n in 9..57 step 6) {
            step(KeyEvent.KEYCODE_DPAD_DOWN)
            assertEquals(n, focused())
            assertWhole("down to $n")
        }
        step(KeyEvent.KEYCODE_DPAD_DOWN) // The last row: nowhere to go.
        assertEquals(57, focused())
        for (n in 51 downTo 3 step 6) {
            step(KeyEvent.KEYCODE_DPAD_UP)
            assertEquals(n, focused())
            assertWhole("up to $n")
        }
    }

    @Test
    fun fastPressesAllCountInTheirColumn() {
        show()
        // Presses of their own, with no frame between them: none is lost.
        for ((code, end) in listOf(KeyEvent.KEYCODE_DPAD_DOWN to 45, KeyEvent.KEYCODE_DPAD_UP to 3)) {
            compose.runOnUiThread {
                repeat(7) {
                    send(KeyEvent.ACTION_DOWN, code, 0)
                    send(KeyEvent.ACTION_UP, code, 0)
                }
            }
            compose.waitForIdle()
            assertEquals(end, focused())
            assertWhole("pressed fast to $end")
        }
        for (apart in listOf(16L, 100L)) {
            hold(KeyEvent.KEYCODE_DPAD_DOWN, repeats = 6, apartMs = apart)
            assertEquals("$apart ms apart", 45, focused())
            assertWhole("held down, $apart ms apart")
            hold(KeyEvent.KEYCODE_DPAD_UP, repeats = 6, apartMs = apart)
            assertEquals("$apart ms apart", 3, focused())
            assertWhole("held up, $apart ms apart")
        }
    }

    /** Square covers are shorter than posters: a held key leaves a row where presses do, not half a card higher. */
    @Test
    fun aHeldKeyLeavesAnAlbumWhereAPressDoes() {
        show(kind = GridKind.Albums)
        val rows = 5
        repeat(rows) { step(KeyEvent.KEYCODE_DPAD_DOWN) }
        val pressed = focusedNode()!!.boundsInRoot
        val album = focused()
        repeat(rows) { step(KeyEvent.KEYCODE_DPAD_UP) }
        compose.mainClock.autoAdvance = false
        for (i in 0 until rows) {
            compose.runOnUiThread { send(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_DOWN, i) }
            compose.mainClock.advanceTimeBy(50)
        }
        // Still held: the place the row was put at by the last repeat, before the release looks at it again.
        val held = focusedNode()!!.boundsInRoot
        compose.runOnUiThread { send(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_DPAD_DOWN, 0) }
        compose.mainClock.autoAdvance = true
        compose.waitForIdle()
        assertEquals(album, focused())
        assertEquals("held", pressed.top, held.top, 4f)
        assertEquals("released", pressed.top, focusedNode()!!.boundsInRoot.top, 4f)
    }

    @Test
    fun aShortLastRowTakesItsLastCard() {
        show(count = 20)
        step(KeyEvent.KEYCODE_DPAD_RIGHT)
        repeat(3) { step(KeyEvent.KEYCODE_DPAD_DOWN) }
        assertEquals(20, focused())
    }

    @Test
    fun aHeldUpStopsAtTheFirstRowAndAPressLeavesIt() {
        show()
        repeat(2) { step(KeyEvent.KEYCODE_DPAD_DOWN) }
        hold(KeyEvent.KEYCODE_DPAD_UP, repeats = 12, apartMs = 50)
        assertEquals(3, focused())
        step(KeyEvent.KEYCODE_DPAD_UP)
        assertNull(focused())
        step(KeyEvent.KEYCODE_DPAD_DOWN)
        assertTrue(focused() in 1..6)
    }

    /** A key held for real: a pause after the press, then repeats, several of them in a frame when the TV falls behind. */
    @Test
    fun aHeldKeyEndsOnAWholeCardOfItsColumn() {
        show(count = 400)
        for (pause in listOf(50L, 200L, 500L)) for (apart in listOf(16L, 33L, 50L)) for (perFrame in listOf(1, 3)) {
            for (code in listOf(KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.KEYCODE_DPAD_UP)) {
                val case = "$pause/$apart/$perFrame/$code"
                val from = focused()!!
                compose.mainClock.autoAdvance = false
                compose.runOnUiThread { send(KeyEvent.ACTION_DOWN, code, 0) }
                compose.mainClock.advanceTimeBy(pause)
                var sent = 0
                while (sent < 30) {
                    compose.runOnUiThread { repeat(perFrame) { send(KeyEvent.ACTION_DOWN, code, ++sent) } }
                    compose.mainClock.advanceTimeBy(apart)
                    assertEquals("$case, repeat $sent: the column", 2, ((focused() ?: 0) - 1) % 6)
                }
                compose.runOnUiThread { send(KeyEvent.ACTION_UP, code, 0) }
                compose.mainClock.autoAdvance = true
                compose.waitForIdle()
                assertWhole(case)
                // A row a frame at most, and never fewer than one for every frame with a repeat.
                val rows = Math.abs(focused()!! - from) / 6
                if (code == KeyEvent.KEYCODE_DPAD_DOWN) assertTrue("$case: $rows rows", rows in 30 / perFrame..31)
            }
        }
    }
}
