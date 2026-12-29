package app.antresol.tv.playback

import androidx.media3.common.Player
import androidx.test.core.app.ApplicationProvider
import app.antresol.core.model.Profile
import app.antresol.core.model.Track
import app.antresol.core.session.AuthState
import app.antresol.fixtures.FakeServer
import app.antresol.tv.AntresolTvApp
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowLooper
import java.util.concurrent.TimeUnit

/** The music queue of the TV when a track does not play, and its Play button after the end and after an error. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class AudioEngineFailuresTest {
    private val fake = FakeServer()
    private val app get() = ApplicationProvider.getApplicationContext<AntresolTvApp>()
    private val engine get() = app.audio
    private val missing = 404 to """{"error":"not found"}"""

    @Before
    fun setUp() {
        fake.start()
        runBlocking {
            app.session.restore()
            if (app.session.state.value !is AuthState.NoServer) app.session.changeServer()
            app.session.connect(fake.baseUrl)
            app.session.signIn(Profile(1, "Alex", "grad-3"), null)
        }
    }

    @After
    fun tearDown() {
        engine.stop()
        fake.shutdown()
    }

    private fun tracks(count: Int) = (1L..count).map { Track(id = it, title = "Track $it", durationMs = 30_000) }

    private fun waitUntil(what: String, condition: () -> Boolean) {
        val until = System.currentTimeMillis() + 15_000
        while (!condition()) {
            check(System.currentTimeMillis() < until) {
                "Timed out waiting: $what; index ${engine.index}, state ${engine.player.playbackState}, error ${engine.error}, ${fake.requests.takeLast(8)}"
            }
            // The player's own waits between its attempts pass in fake time.
            ShadowLooper.idleMainLooper(100, TimeUnit.MILLISECONDS)
            Thread.sleep(5)
        }
    }

    @Test
    fun aMissingTrackIsPassedOver() {
        fake.refusedTracks[2] = missing
        engine.playTracks(tracks(3), startIndex = 1)
        waitUntil("the third track plays") { engine.index == 2 && engine.isPlaying }
        assertNull(engine.error)
    }

    /** A server that restarts: the track goes on instead of giving way to the next, however long the player's own attempts were in vain. */
    @Test
    fun aTrackWaitsOutAPassingFailure() {
        fake.refusedTracks[1] = 503 to ""
        engine.playTracks(tracks(3))
        waitUntil("more attempts than the player makes by itself") { fake.requests.count { it.startsWith("GET /api/tracks/1/stream") } > 5 }
        fake.refusedTracks.clear()
        waitUntil("it plays") { engine.isPlaying }
        assertEquals(0, engine.index)
    }

    @Test
    fun threeMissingTracksInARowStopTheQueue() {
        (1L..3L).forEach { fake.refusedTracks[it] = missing }
        engine.playTracks(tracks(5))
        waitUntil("the stop") { engine.index == 2 && engine.error != null }
        assertFalse("the button offers to play", engine.playWhenReady)
        engine.next()
        waitUntil("Next starts the queue again") { engine.index == 3 && engine.isPlaying }
    }

    @Test
    fun aKidsTimeStopsTheQueueWithTheServersWords() {
        fake.refusedTracks[1] = 403 to """{"error":"That is all for today","code":"screen_time","reason":"limit"}"""
        engine.playTracks(tracks(3))
        waitUntil("the refusal") { engine.notices.refusal != null }
        assertEquals("That is all for today", engine.notices.refusal)
        assertEquals("no other track is tried", 0, engine.index)
        assertFalse(engine.playWhenReady)
    }

    @Test
    fun onePressOfPlayStartsAFailedTrackAgain() {
        fake.refusedTracks[1] = missing
        engine.playTracks(tracks(1))
        waitUntil("the error") { engine.error != null }
        assertFalse(engine.playWhenReady)
        fake.refusedTracks.clear()
        engine.togglePlayPause()
        waitUntil("it plays") { engine.isPlaying }
    }

    @Test
    fun theQueueThatEndedShowsPlayAndStartsOver() {
        fake.trackSec = 2
        engine.playTracks(tracks(1))
        waitUntil("the end") { engine.player.playbackState == Player.STATE_ENDED }
        assertFalse(engine.playWhenReady)
        engine.togglePlayPause()
        waitUntil("it plays") { engine.isPlaying }
        assertTrue(engine.positionMs < 1_500)
    }
}
