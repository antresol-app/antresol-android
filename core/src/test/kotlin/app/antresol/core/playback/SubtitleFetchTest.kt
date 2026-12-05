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
}
