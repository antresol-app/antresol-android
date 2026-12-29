package app.antresol.mobile

import android.os.Looper
import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.AndroidComposeTestRule
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.performSemanticsAction
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.rules.ActivityScenarioRule
import app.antresol.core.model.BookDetail
import app.antresol.core.model.Profile
import app.antresol.core.session.AuthState
import app.antresol.fixtures.FakeServer
import app.antresol.fixtures.apiSample
import app.antresol.mobile.playback.MediaRef
import app.antresol.mobile.playback.NowPlaying
import app.antresol.mobile.ui.components.LocalPosterZoom
import app.antresol.mobile.ui.shell.MainShell
import app.antresol.ui.theme.AntresolTheme
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import org.robolectric.Shadows.shadowOf
import java.time.Duration

/** The signed-in phone app in [compose]'s activity against [fake], with the measures and shots its layout tests need. */
class PhoneShell(private val compose: AndroidComposeTestRule<ActivityScenarioRule<ComponentActivity>, ComponentActivity>, val fake: FakeServer = FakeServer()) {
    val app: AntresolMobileApp get() = ApplicationProvider.getApplicationContext()

    fun open() {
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
        compose.setContent { CompositionLocalProvider(LocalPosterZoom provides false) { AntresolTheme { MainShell(session, state) } } }
        waitFor(hasTestTag("tab-Search"))
        settle()
    }

    /** Lets the network answers and the animations run. */
    fun settle(steps: Int = 20) {
        repeat(steps) {
            Thread.sleep(20)
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(50))
        }
        compose.waitForIdle()
    }

    fun nodes(matcher: SemanticsMatcher): List<SemanticsNode> = compose.onAllNodes(matcher, useUnmergedTree = true).fetchSemanticsNodes()

    fun waitFor(matcher: SemanticsMatcher) = compose.waitUntil(15_000) {
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(50))
        nodes(matcher).isNotEmpty()
    }

    fun click(matcher: SemanticsMatcher) {
        waitFor(matcher)
        compose.onAllNodes(matcher, useUnmergedTree = true).onFirst().performSemanticsAction(SemanticsActions.OnClick)
        settle()
    }

    /** Where the first node of [matcher] is in the window, in dp, whatever of it is cut off. */
    fun box(matcher: SemanticsMatcher): Box {
        waitFor(matcher)
        val node = nodes(matcher).first()
        val density = compose.activity.resources.displayMetrics.density
        val at = node.positionInWindow
        return Box(at.x / density, at.y / density, node.size.width / density, node.size.height / density)
    }

    class Box(val left: Float, val top: Float, val width: Float, val height: Float) {
        val right get() = left + width
        val bottom get() = top + height
        override fun toString() = "x %.1f..%.1f, y %.1f..%.1f".format(left, right, top, bottom)
    }

    /** A song of `music-album` with a long title, two minutes in. */
    fun playSong(title: String = "Track Number One With a Rather Long Title") = compose.runOnUiThread {
        app.playback.showForTest(
            NowPlaying(MediaRef.Track(15), title, "Sample Band", "Sample Record", "${fake.baseUrl}/api/images/local/14/poster", true, 14, true, 0, 0),
            positionMs = 120_000,
            durationMs = 200_000,
        )
    }

    /** The audiobook of `book-audiobook` at [positionMs]. */
    fun playBook(positionMs: Long = 25_000) = compose.runOnUiThread {
        val book = sampleBook()
        app.playback.showForTest(
            NowPlaying(MediaRef.BookPart(book.card.id, 0, 11), book.card.title, "Jane Writer", "", "${fake.baseUrl}/api/images/local/18/poster", false, 0, false, 0, book.durationMs),
            positionMs = positionMs,
            durationMs = book.durationMs,
            book = book,
        )
    }

    fun openNowPlaying() {
        settle(5)
        compose.runOnUiThread { app.playback.nowPlayingRequested = true }
        waitFor(hasTestTag("now-playing-play-pause"))
        settle()
    }

    fun close() {
        compose.runOnUiThread { app.playback.stop() }
        fake.shutdown()
    }

    companion object {
        fun sampleBook(): BookDetail = Json { ignoreUnknownKeys = true }.decodeFromString(BookDetail.serializer(), apiSample("book-audiobook"))
    }
}
