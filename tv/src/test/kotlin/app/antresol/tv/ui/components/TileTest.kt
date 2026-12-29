package app.antresol.tv.ui.components

import android.graphics.Bitmap
import android.graphics.Color as AndroidColor
import android.graphics.drawable.BitmapDrawable
import android.os.SystemClock
import android.view.KeyEvent
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.antresol.ui.components.tileImage
import coil.Coil
import coil.ImageLoader
import coil.decode.DataSource
import coil.intercept.Interceptor
import coil.request.ErrorResult
import coil.request.SuccessResult
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowLooper
import java.util.Collections
import java.util.concurrent.TimeUnit

/** The light parts of a tile: [TileSurface] takes the keys as tv-material's surface does, [tileImage] shows and changes its picture. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [34], qualifiers = "en-w960dp-h540dp-land-television-xhdpi")
class TileTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    @After
    fun tearDown() = Coil.reset()

    private val look = TileLook(RectangleShape, Color.Black, focusedScale = 1.04f)

    private fun key(action: Int, code: Int, repeat: Int = 0) = compose.runOnUiThread {
        val now = SystemClock.uptimeMillis()
        compose.activity.dispatchKeyEvent(KeyEvent(now, now, action, code, repeat))
    }

    private fun waitFor(condition: () -> Boolean) = compose.waitUntil(10_000) {
        Thread.sleep(5)
        ShadowLooper.idleMainLooper(50, TimeUnit.MILLISECONDS)
        condition()
    }

    @Test
    fun okClicksWhenLetGoAndAHeldOneIsALongClickAlone() {
        val events = mutableListOf<String>()
        val first = FocusRequester()
        val focus = TileFocus()
        compose.setContent {
            Column {
                TileSurface(onClick = { events += "click" }, onLongClick = { events += "long" }, look = look, focus = focus, modifier = Modifier.focusRequester(first).size(100.dp)) {}
                TileSurface(onClick = { events += "second" }, look = look, modifier = Modifier.size(100.dp)) {}
            }
        }
        compose.runOnIdle { first.requestFocus() }
        compose.runOnIdle { assertTrue(focus.focused) }
        for (code in listOf(KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER)) {
            events.clear()
            key(KeyEvent.ACTION_DOWN, code)
            compose.runOnIdle { assertTrue(focus.pressed) }
            assertEquals(emptyList<String>(), events)
            key(KeyEvent.ACTION_UP, code)
            assertEquals(listOf("click"), events)
            compose.runOnIdle { assertFalse(focus.pressed) }
            for (i in 0..3) key(KeyEvent.ACTION_DOWN, code, i)
            key(KeyEvent.ACTION_UP, code)
            assertEquals(listOf("click", "long"), events)
        }
        // Without a long click a held OK is a click.
        events.clear()
        key(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_DOWN)
        compose.waitForIdle()
        compose.runOnIdle { assertFalse(focus.focused) }
        for (i in 0..3) key(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_CENTER, i)
        key(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_DPAD_CENTER)
        assertEquals(listOf("second"), events)
    }

    @Test
    fun aTilesPictureFollowsItsAddressAndAFailureIsSaid() {
        val asked = Collections.synchronizedList(mutableListOf<String>())
        val main = Collections.synchronizedList(mutableListOf<Boolean>())
        val activity = compose.activity // asked for on the main thread only
        Coil.setImageLoader(
            ImageLoader.Builder(activity).crossfade(true).components {
                add(Interceptor { chain ->
                    asked += chain.request.data as String
                    main += Thread.currentThread() === android.os.Looper.getMainLooper().thread
                    if ("bad" in asked.last()) return@Interceptor ErrorResult(null, chain.request, IllegalStateException())
                    val bitmap = Bitmap.createBitmap(4, 6, Bitmap.Config.ARGB_8888).apply { eraseColor(AndroidColor.RED) }
                    SuccessResult(BitmapDrawable(activity.resources, bitmap), chain.request, DataSource.NETWORK)
                })
            }.build(),
        )
        var url by mutableStateOf("http://a.test/1")
        val events = Collections.synchronizedList(mutableListOf<String>())
        compose.setContent {
            Spacer(Modifier.size(100.dp, 150.dp).tileImage(url, RectangleShape, onShown = { events += "shown" }, onFailed = { events += "failed" }))
        }
        waitFor { events.toList() == listOf("shown") }
        compose.runOnIdle { url = "http://a.test/bad" }
        waitFor { events.toList() == listOf("shown", "failed") }
        compose.runOnIdle { url = "http://a.test/2" }
        waitFor { events.toList() == listOf("shown", "failed", "shown") }
        assertEquals(listOf("http://a.test/1", "http://a.test/bad", "http://a.test/2"), asked.toList())
        assertFalse("a picture is looked up on the main thread", main.any { it })
    }
}
