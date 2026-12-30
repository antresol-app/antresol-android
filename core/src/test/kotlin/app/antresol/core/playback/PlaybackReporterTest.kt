package app.antresol.core.playback

import app.antresol.core.api.ApiException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import java.time.Instant

@OptIn(ExperimentalCoroutinesApi::class)
class PlaybackReporterTest {
    private class FakeApi : PlaybackApi {
        val events = mutableListOf<String>()
        var keepaliveError: Exception? = null
        var progressError: Exception? = null
        var onProgress: () -> Unit = {}

        override suspend fun saveProgress(itemId: Long, positionMs: Long, durationMs: Long) {
            onProgress()
            progressError?.let { throw it }
            events += "progress $itemId $positionMs/$durationMs"
        }

        override suspend fun saveLeftProgress(itemId: Long, positionMs: Long, durationMs: Long, leftAt: Instant) {
            progressError?.let { throw it }
            events += "left $itemId $positionMs/$durationMs at $leftAt"
        }

        override suspend fun keepalive(session: String) {
            keepaliveError?.let { throw it }
            events += "keepalive $session"
        }

        override suspend fun stopSession(session: String) {
            events += "stop $session"
        }
    }

    private var position = 0L
    private var playing = true
    private val api = FakeApi()
    private var clock = Instant.parse("2026-12-30T10:00:00Z")

    private fun TestScope.reporter(durationMs: Long = 60_000, onLost: (String) -> Unit = {}) = PlaybackReporter(
        api = api,
        scope = backgroundScope,
        itemId = 19,
        durationMs = durationMs,
        positionMs = { position },
        isPlaying = { playing },
        onSessionLost = onLost,
        now = { clock },
    )

    @Test
    fun writesProgressEveryTenSecondsWhenMoved() = runTest {
        val reporter = reporter()
        reporter.start()
        position = 5_000
        advanceTimeBy(10_001)
        assertEquals(listOf("progress 19 5000/60000"), api.events)

        position = 5_300 // moved less than 0.5 s: skipped
        advanceTimeBy(10_000)
        assertEquals(1, api.events.size)

        playing = false
        position = 9_000 // paused: no periodic write
        advanceTimeBy(10_000)
        assertEquals(1, api.events.size)

        reporter.flush() // pause write
        assertEquals("progress 19 9000/60000", api.events.last())
        reporter.flush() // unchanged: no duplicate
        assertEquals(2, api.events.size)
    }

    @Test
    fun keepsHlsSessionAliveAndStopsItOnExit() = runTest {
        val reporter = reporter()
        reporter.start(session = "abc")
        position = 20_000
        advanceTimeBy(20_001)
        assertEquals(listOf("keepalive abc"), api.events.filter { it.startsWith("keepalive") })
        position = 21_000
        reporter.stop()
        assertEquals("progress 19 21000/60000", api.events[api.events.size - 2])
        assertEquals("stop abc", api.events.last())
        assertNull(reporter.hlsSession)

        val before = api.events.size
        advanceTimeBy(60_000)
        reporter.stop()
        assertEquals(before, api.events.size)
    }

    @Test
    fun replacedSessionMovesKeepalive() = runTest {
        val reporter = reporter()
        reporter.start(session = "old")
        reporter.attachSession("new")
        advanceTimeBy(20_001)
        assertTrue(api.events.contains("keepalive new"))
        assertTrue(api.events.none { it == "keepalive old" })
    }

    @Test
    fun lostSessionIsReported() = runTest {
        var lost: String? = null
        val reporter = reporter { lost = it }
        api.keepaliveError = ApiException(404, "Session not found")
        reporter.start(session = "gone")
        advanceTimeBy(20_001)
        runCurrent()
        assertEquals("gone", lost)
        assertNull(reporter.hlsSession)
        reporter.stop()
        assertTrue(api.events.none { it.startsWith("stop") })
    }

    @Test
    fun positionIsClampedToDuration() = runTest {
        val reporter = reporter()
        position = 75_000
        reporter.stop()
        assertEquals(listOf("progress 19 60000/60000"), api.events)
    }

    @Test
    fun aLengthLearnedFromTheStreamGoesIntoTheNextWrites() = runTest {
        // an addon's stream says no length: the writes carry 0 until the player has read it
        val reporter = reporter(durationMs = 0)
        reporter.start()
        position = 5_000
        advanceTimeBy(10_001)
        assertEquals("progress 19 5000/0", api.events.last())

        reporter.durationMs = 90_000
        position = 20_000
        advanceTimeBy(10_000)
        assertEquals("progress 19 20000/90000", api.events.last())

        position = 120_000 // past the end: held to the length now known
        reporter.stop()
        assertEquals("progress 19 90000/90000", api.events.last())
    }

    @Test
    fun aPlaceThePlayerOnlyReturnedToIsNotWrittenAgain() = runTest {
        val reporter = reporter()
        playing = false
        position = 20_000
        reporter.flush() // the app goes to the background
        reporter.standing(20_000)
        position = 19_999 // the picture is read again a millisecond back
        reporter.flush()
        reporter.stop()
        assertEquals(listOf("progress 19 20000/60000"), api.events)
    }

    @Test
    fun aPlayerThatLeftThePlaceIsWrittenAsBefore() = runTest {
        val reporter = reporter()
        reporter.standing(20_000)
        position = 45_000
        reporter.flush()
        position = 20_000 // back again, by the viewer's own seek
        reporter.stop()
        assertEquals(listOf("progress 19 45000/60000", "progress 19 20000/60000"), api.events)
    }

    @Test
    fun aPlaceTheServerDidNotGetIsWrittenAfterTheReturnToo() = runTest {
        val reporter = reporter()
        playing = false
        position = 20_000
        api.progressError = IOException("no network")
        reporter.flush() // the app goes to the background
        clock = clock.plusSeconds(600)
        reporter.standing(20_000)
        reporter.flush() // still no network
        api.progressError = null
        reporter.stop()
        // As of the time it was left: a place watched to meanwhile elsewhere is newer, and the server keeps it.
        assertEquals(listOf("left 19 20000/60000 at 2026-12-30T10:00:00Z"), api.events)
    }

    @Test
    fun aStreamOpenedAgainWritesWhatTheOneBeforeCouldNot() = runTest {
        val reporter = reporter()
        playing = false
        position = 20_000
        reporter.standing(20_000, unsavedSince = clock)
        reporter.flush()
        reporter.stop()
        assertEquals(listOf("left 19 20000/60000 at 2026-12-30T10:00:00Z"), api.events)
    }

    @Test
    fun aWriteFrozenWithTheAppCountsFromWhenItWasMade() = runTest {
        val reporter = reporter()
        playing = false
        position = 20_000
        api.progressError = IOException("the connection is gone")
        api.onProgress = { clock = clock.plusSeconds(3_600) } // it fails only when the app is back
        reporter.flush()
        assertEquals(Instant.parse("2026-12-30T10:00:00Z"), reporter.unsavedSince)
    }
}
