package app.antresol.fixtures

import android.app.Activity
import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.KeyEvent
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.junit4.AndroidComposeTestRule
import org.robolectric.shadows.ShadowLooper
import java.io.File
import java.util.concurrent.TimeUnit

/**
 * What the UI tests of both apps do to a screen between their checks: press keys, let it settle, take a picture.
 *
 * Answers of the [fake] server come on other threads, in real time, while the main looper and the frame clock move only
 * when told to. So each step first waits for the work behind the screen ([awaitQuiet]) and then moves the clocks.
 */
class UiDriver(
    private val compose: AndroidComposeTestRule<*, out ComponentActivity>,
    private val fake: FakeServer,
    private val shots: File = File("build/screenshots").apply { mkdirs() },
) {
    /** One second for the screen: [steps] steps of the looper and, with [frames], of the frame clock too. */
    fun settle(steps: Int = 20, frames: Boolean = true) {
        repeat(steps) {
            awaitQuiet(atLeastMs = 4, atMostMs = 50)
            ShadowLooper.idleMainLooper(50, TimeUnit.MILLISECONDS)
            if (frames) compose.mainClock.advanceTimeBy(50)
        }
        compose.waitForIdle()
    }

    /** A key goes down and up; nothing is waited for. */
    fun press(code: Int) = compose.runOnUiThread {
        val activity: Activity = compose.activity
        activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, code))
        activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, code))
    }

    /** Presses a key and lets the screen answer it, [times] times. */
    fun key(code: Int, times: Int = 1) = repeat(times) {
        press(code)
        compose.waitForIdle()
        awaitQuiet(atLeastMs = 20, atMostMs = 150)
        ShadowLooper.idleMainLooper(50, TimeUnit.MILLISECONDS)
        compose.waitForIdle()
    }

    /** [ms] of an animation, frame by frame. */
    fun runFor(ms: Long) {
        var left = ms
        while (left > 0) {
            Thread.sleep(8)
            ShadowLooper.idleMainLooper()
            compose.mainClock.advanceTimeBy(16)
            left -= 16
        }
        ShadowLooper.idleMainLooper()
    }

    /** The activity's window as `<name>.png`; with the clock held by the test, just as it is. */
    fun shot(name: String) {
        if (compose.mainClock.autoAdvance) compose.waitForIdle()
        val view = compose.activity.window.decorView
        val bitmap = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
        compose.runOnUiThread { view.draw(Canvas(bitmap)) }
        File(shots, "$name.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    /**
     * Returns once the server has had no request for a moment and no coroutine works in the background: not before
     * [atLeastMs] (what a key press starts needs a moment to begin), and after [atMostMs] in any case (a test may hold an
     * answer back on purpose).
     */
    private fun awaitQuiet(atLeastMs: Long, atMostMs: Long) {
        val start = System.nanoTime()
        do {
            Thread.sleep(atLeastMs)
            if (fake.quietForMs() >= QUIET_MS && !workersBusy()) return
        } while (System.nanoTime() - start < atMostMs * 1_000_000)
    }

    private fun workersBusy(): Boolean {
        val threads = arrayOfNulls<Thread>(Thread.activeCount() * 2 + 16)
        val count = Thread.enumerate(threads)
        return (0 until count).any { i ->
            val thread = threads[i] ?: return@any false
            thread.name.startsWith("DefaultDispatcher-worker") && (thread.state == Thread.State.RUNNABLE || thread.state == Thread.State.BLOCKED)
        }
    }

    private companion object {
        /** An answer is read, decoded and handed to the main looper in this time. */
        const val QUIET_MS = 20L
    }
}
