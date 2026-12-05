package app.antresol.core.playback

import app.antresol.core.api.ApiException
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.fail
import org.junit.Test

class SubtitleFetchTest {
    private fun part(text: String, partial: Boolean = false, retry: Long? = null) = SubtitlePart(text, partial, retry)
    private fun busy(retry: Long? = 5) = ApiException(status = 503, message = "busy", retryAfterSec = retry)

    private class Script(private val answers: ArrayDeque<Any>) {
        var asked = 0
        val pauses = ArrayList<Long>()
        suspend fun ask(): SubtitlePart {
            asked++
            val next = answers.removeFirst()
            if (next is java.io.IOException) throw next
            return next as SubtitlePart
        }
        suspend fun pause(sec: Long) {
            pauses += sec
        }
    }

    @Test
    fun theFirstAnswerWaitsOutA503() = runTest {
        val s = Script(ArrayDeque(listOf(busy(5), busy(500), part("cues so far", partial = true, retry = 5))))
        val first = SubtitleFetch.first(s::ask, s::pause)
        assertEquals("cues so far", first.text)
        assertEquals(true, first.partial)
        assertEquals(listOf(5L, 30L), s.pauses) // as the server says, at most 30 s
    }

    @Test
    fun a503WithoutRetryAfterIsTheError() = runTest {
        val s = Script(ArrayDeque(listOf<Any>(busy(null))))
        try {
            SubtitleFetch.first(s::ask, s::pause)
            fail("expected the error")
        } catch (e: ApiException) {
            assertEquals(503, e.status)
        }
    }

    @Test
    fun theFirstAnswerGivesUpAfterTheAttempts() = runTest {
        val s = Script(ArrayDeque(List(SubtitleFetch.FIRST_ATTEMPTS) { busy(1) }))
        try {
            SubtitleFetch.first(s::ask, s::pause)
            fail("expected the error")
        } catch (e: ApiException) {
            assertEquals(503, e.status)
        }
        assertEquals(SubtitleFetch.FIRST_ATTEMPTS, s.asked)
    }

    @Test
    fun aPartialTrackIsAskedAgainUntilWhole() = runTest {
        val s = Script(ArrayDeque(listOf(part("two", partial = true, retry = 2), part("three", partial = true), part("whole"))))
        val seen = ArrayList<String>()
        val text = SubtitleFetch.whole(part("one", partial = true, retry = 5), s::ask, { seen += it }, s::pause)
        assertEquals("whole", text)
        assertEquals(listOf("two", "three"), seen)
        assertEquals(3, s.asked)
        assertEquals(listOf(5L, 2L, 5L), s.pauses) // Retry-After of the answer before; 5 s without one
    }

    @Test
    fun aWholeTrackIsNotAskedAgain() = runTest {
        val s = Script(ArrayDeque<Any>())
        assertEquals("whole", SubtitleFetch.whole(part("whole"), s::ask, {}, s::pause))
        assertEquals(0, s.asked)
    }

    @Test
    fun aFailedAskKeepsWhatWasShownAndTriesAgain() = runTest {
        val s = Script(ArrayDeque(listOf(ApiException(status = 500, message = "boom"), java.io.IOException("offline"), part("whole"))))
        val seen = ArrayList<String>()
        assertEquals("whole", SubtitleFetch.whole(part("so far", partial = true, retry = 1), s::ask, { seen += it }, s::pause))
        assertEquals(emptyList<String>(), seen) // nothing new came: nothing to show
        assertEquals(3, s.asked)
    }

    @Test
    fun theFirstAnswerRetriesATimeoutAfterAGrowingPause() = runTest {
        val s = Script(ArrayDeque(listOf(java.net.SocketTimeoutException("timeout"), java.net.SocketTimeoutException("timeout"), part("cues so far", partial = true))))
        assertEquals("cues so far", SubtitleFetch.first(s::ask, s::pause).text)
        assertEquals(listOf(3L, 6L), s.pauses)
    }

    @Test
    fun theFirstAnswerGivesUpOnTimeoutsAfterTheAttempts() = runTest {
        val s = Script(ArrayDeque(List(SubtitleFetch.FIRST_ATTEMPTS) { java.net.SocketTimeoutException("timeout") }))
        try {
            SubtitleFetch.first(s::ask, s::pause)
            fail("expected the error")
        } catch (e: java.net.SocketTimeoutException) {
            assertEquals(SubtitleFetch.FIRST_ATTEMPTS, s.asked)
        }
    }

    @Test
    fun backoffGrowsToThirtySeconds() {
        assertEquals(listOf(3L, 6L, 12L, 24L, 30L, 30L), (1..6).map(SubtitleFetch::backoffSec))
    }

    @Test
    fun aTrackIsLetGoAfterTheFailuresInARow() = runTest {
        val s = Script(ArrayDeque(List(SubtitleFetch.MAX_FAILURES + 3) { java.io.IOException("offline") }))
        val seen = ArrayList<String>()
        try {
            SubtitleFetch.whole(part("so far", partial = true, retry = 5), s::ask, { seen += it }, s::pause)
            fail("expected the error")
        } catch (e: java.io.IOException) {
            assertEquals("offline", e.message)
        }
        assertEquals(SubtitleFetch.MAX_FAILURES, s.asked)
        assertEquals(listOf(5L, 3L, 6L, 12L, 24L, 30L), s.pauses)
        assertEquals(emptyList<String>(), seen)
    }

    @Test
    fun aGoodAnswerStartsTheCountAgain() = runTest {
        val n = SubtitleFetch.MAX_FAILURES - 1
        val answers = ArrayList<Any>()
        repeat(n) { answers += java.io.IOException("offline") }
        answers += part("more", partial = true, retry = 1)
        repeat(n) { answers += ApiException(status = 502, message = "bad gateway") }
        answers += part("whole")
        val s = Script(ArrayDeque(answers))
        assertEquals("whole", SubtitleFetch.whole(part("so far", partial = true, retry = 1), s::ask, {}, s::pause))
    }

    @Test
    fun aMissingOrForbiddenTrackIsNotAskedForAgain() = runTest {
        for (status in listOf(401, 403, 404, 410)) {
            val s = Script(ArrayDeque(listOf<Any>(ApiException(status = status, message = "no"), part("never"))))
            try {
                SubtitleFetch.whole(part("so far", partial = true, retry = 1), s::ask, {}, s::pause)
                fail("expected the error for $status")
            } catch (e: ApiException) {
                assertEquals(status, e.status)
            }
            assertEquals("asks for $status", 1, s.asked)
        }
    }

    @Test
    fun aTimeoutOrARateLimitIsAskedAgain() = runTest {
        val s = Script(ArrayDeque(listOf<Any>(ApiException(status = 408, message = "timeout"), ApiException(status = 429, message = "slow down"), part("whole"))))
        assertEquals("whole", SubtitleFetch.whole(part("so far", partial = true, retry = 1), s::ask, {}, s::pause))
    }

    @Test
    fun aBusyServerIsWaitedOutHoweverLong() = runTest {
        val s = Script(ArrayDeque<Any>(List(SubtitleFetch.MAX_FAILURES * 3) { busy(2) } + part("whole")))
        assertEquals("whole", SubtitleFetch.whole(part("so far", partial = true, retry = 1), s::ask, {}, s::pause))
        assertEquals(true, s.pauses.drop(1).all { it == 2L })
    }
}
