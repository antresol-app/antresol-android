package app.antresol.mobile.playback

import android.content.ComponentName
import android.content.Intent
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.MediaSessionService
import androidx.test.core.app.ApplicationProvider
import app.antresol.core.model.Profile
import app.antresol.core.model.Track
import app.antresol.core.session.AuthState
import app.antresol.fixtures.FakeServer
import app.antresol.mobile.AntresolMobileApp
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.android.controller.ServiceController
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowLooper
import java.util.concurrent.TimeUnit

/** The phone's music queue through the real [PlaybackService] and its session: tracks that do not play, the Play button, the sleep timer. */
@androidx.annotation.OptIn(UnstableApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class PlaybackConnectionTest {
    private val fake = FakeServer()
    private val app get() = ApplicationProvider.getApplicationContext<AntresolMobileApp>()
    private val playback get() = app.playback
    private lateinit var service: ServiceController<PlaybackService>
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
        service = Robolectric.buildService(PlaybackService::class.java).create()
        val binder = service.get().onBind(Intent(MediaSessionService.SERVICE_INTERFACE))
        shadowOf(app).setComponentNameAndServiceForBindService(ComponentName(app, PlaybackService::class.java), binder)
    }

    @After
    fun tearDown() {
        playback.stop()
        ShadowLooper.idleMainLooper()
        service.destroy()
        fake.shutdown()
    }

    private fun tracks(count: Int) = (1L..count).map { Track(id = it, title = "Track $it", durationMs = fake.trackSec * 1_000L) }

    private fun idle(ms: Long) = repeat((ms / STEP_MS).toInt()) {
        ShadowLooper.idleMainLooper(STEP_MS, TimeUnit.MILLISECONDS)
        Thread.sleep(5)
    }

    private fun waitUntil(what: String, condition: () -> Boolean) {
        val until = System.currentTimeMillis() + 15_000
        while (!condition()) {
            check(System.currentTimeMillis() < until) {
                "Timed out waiting: $what; index ${playback.currentIndex}, playing ${playback.isPlaying}, error ${playback.error}, ${fake.requests.takeLast(8)}"
            }
            idle(STEP_MS)
        }
    }

    @Test
    fun aMissingTrackIsPassedOver() {
        fake.refusedTracks[2] = missing
        playback.playTracks(tracks(3), startIndex = 1)
        waitUntil("the third track plays") { playback.currentIndex == 2 && playback.isPlaying }
        assertNull(playback.error)
    }

    /** The notice of a passed over track lives in the app, the player that clears it does not. */
    @Test
    fun theNoticeOfAPassedOverTrackEndsWithThePlayer() {
        fake.refusedTracks[1] = missing
        playback.playTracks(tracks(2))
        waitUntil("the notice") { playback.notices.skipped }
        playback.stop()
        idle(500)
        assertFalse("the queue is gone", playback.notices.skipped)
        playback.playTracks(tracks(2))
        waitUntil("the notice again") { playback.notices.skipped }
        service.destroy()
        idle(500)
        assertFalse("the service is gone", playback.notices.skipped)
    }

    @Test
    fun threeMissingTracksInARowStopTheQueue() {
        (1L..3L).forEach { fake.refusedTracks[it] = missing }
        playback.playTracks(tracks(5))
        waitUntil("the stop") { playback.currentIndex == 2 && playback.error != null }
        assertFalse("the button offers to play", playback.playWhenReady)
        playback.next()
        waitUntil("Next starts the queue again") { playback.currentIndex == 3 && playback.isPlaying }
    }

    @Test
    fun aKidsTimeStopsTheQueueWithTheServersWords() {
        fake.refusedTracks[1] = 403 to """{"error":"That is all for today","code":"screen_time","reason":"limit"}"""
        playback.playTracks(tracks(3))
        waitUntil("the error") { playback.error != null }
        assertEquals("That is all for today", playback.notices.refusal)
        assertEquals("no other track is tried", 0, playback.currentIndex)
    }

    @Test
    fun onePressOfPlayStartsAFailedTrackAgain() {
        fake.refusedTracks[1] = missing
        playback.playTracks(tracks(1))
        waitUntil("the error") { playback.error != null }
        assertFalse(playback.playWhenReady)
        fake.refusedTracks.clear()
        playback.togglePlayPause()
        waitUntil("it plays") { playback.isPlaying }
    }

    @Test
    fun theQueueThatEndedShowsPlayAndStartsOver() {
        fake.trackSec = 2
        playback.playTracks(tracks(1))
        waitUntil("it plays") { playback.isPlaying }
        waitUntil("the end") { !playback.isPlaying }
        assertFalse(playback.playWhenReady)
        playback.togglePlayPause()
        waitUntil("it plays again") { playback.isPlaying }
    }

    @Test
    fun theTimerOfTheLastTrackDoesNotPauseTheNextQueue() {
        fake.trackSec = 2
        playback.playTracks(tracks(1))
        waitUntil("it plays") { playback.isPlaying }
        playback.setSleepTimer(null)
        waitUntil("the end") { !playback.isPlaying }
        idle(1_000)
        assertNull("the timer is over with the queue", playback.sleepTimer)
        fake.trackSec = 30
        playback.playTracks(tracks(2))
        waitUntil("the new queue plays") { playback.isPlaying }
        idle(1_000)
        assertTrue(playback.isPlaying)
    }

    @Test
    fun anotherQueueAndAnotherTrackAreNotPausedByTheTimer() {
        playback.playTracks(tracks(3))
        waitUntil("it plays") { playback.isPlaying }
        playback.setSleepTimer(null)
        playback.next()
        waitUntil("the second track plays") { playback.currentIndex == 1 && playback.isPlaying }
        idle(1_000)
        assertTrue("the track moved to plays on", playback.isPlaying)
        assertEquals("and the timer waits for its end", SleepTimer.EndOfItem, playback.sleepTimer)
        playback.playTracks(tracks(2))
        idle(1_000)
        assertNull(playback.sleepTimer)
        assertTrue("the new queue plays", playback.isPlaying)
    }

    @Test
    fun theTimerPausesAtTheEndOfTheTrack() {
        fake.trackSec = 3
        playback.playTracks(tracks(2))
        waitUntil("it plays") { playback.isPlaying }
        playback.setSleepTimer(null)
        waitUntil("the pause") { playback.currentIndex == 1 && !playback.playWhenReady }
        assertNull(playback.sleepTimer)
    }

    @Test
    fun theTimerPausesAtTheRepeatOfOneTrack() {
        fake.trackSec = 3
        playback.playTracks(tracks(1))
        waitUntil("it plays") { playback.isPlaying }
        playback.cycleRepeat()
        playback.cycleRepeat()
        waitUntil("repeat one") { playback.repeatMode == Player.REPEAT_MODE_ONE }
        playback.setSleepTimer(null)
        waitUntil("the pause") { !playback.playWhenReady }
        assertNull(playback.sleepTimer)
    }

    private companion object {
        const val STEP_MS = 100L
    }
}
