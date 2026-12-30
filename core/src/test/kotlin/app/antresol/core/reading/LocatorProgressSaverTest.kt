package app.antresol.core.reading

import app.antresol.core.model.ProgressUpdate
import app.antresol.core.playback.PendingWrites
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

@OptIn(ExperimentalCoroutinesApi::class)
class LocatorProgressSaverTest {
    private val written = mutableListOf<ProgressUpdate>()
    private var failing = false
    private var held: CompletableDeferred<Unit>? = null
    private val pendingWrites = PendingWrites()

    private fun TestScope.saver() = LocatorProgressSaver(backgroundScope, backgroundScope, pendingWrites, delayMs = 2_000) { update ->
        held?.await()
        if (failing) throw IOException("offline")
        written += update
    }

    private fun at(n: Int) = ReadingPosition("epubcfi(/6/$n)", n / 100.0)

    @Test
    fun thePlaceIsSavedAMomentAfterTheReaderStops() = runTest {
        val saver = saver()
        saver.moved(at(2))
        advanceTimeBy(1_500)
        saver.moved(at(4))
        advanceTimeBy(1_999)
        runCurrent()
        assertEquals(emptyList<ProgressUpdate>(), written)
        advanceTimeBy(1)
        runCurrent()
        assertEquals(listOf(ProgressUpdate(locator = "epubcfi(/6/4)", fraction = 0.04)), written)
        assertFalse(saver.unsent)
    }

    @Test
    fun goingToTheBackgroundSavesAtOnceAndOnlyOnce() = runTest {
        val saver = saver()
        saver.moved(at(2))
        val before = pendingWrites.completions.value
        saver.flush()
        runCurrent()
        assertEquals(1, written.size)
        assertEquals(before + 1, pendingWrites.completions.value)
        saver.flush()
        advanceTimeBy(5_000)
        runCurrent()
        assertEquals(1, written.size)
    }

    @Test
    fun aPlaceThatDidNotArriveIsSentAgainAndSaidSoAfterTwice() = runTest {
        val saver = saver()
        failing = true
        saver.moved(at(2))
        saver.flush()
        runCurrent()
        assertFalse(saver.failing.value)
        saver.flush()
        runCurrent()
        assertTrue(saver.failing.value)
        assertTrue(saver.unsent)
        failing = false
        saver.flush()
        runCurrent()
        assertEquals(listOf("epubcfi(/6/2)"), written.map { it.locator })
        assertFalse(saver.failing.value)
    }

    @Test
    fun aSlowWriteNeverOvertakesANewerPlace() = runTest {
        val saver = saver()
        held = CompletableDeferred()
        saver.moved(at(2))
        saver.flush()
        runCurrent()
        saver.moved(at(4))
        saver.flush()
        saver.moved(at(6))
        saver.flush()
        runCurrent()
        held!!.complete(Unit)
        runCurrent()
        assertEquals(listOf("epubcfi(/6/2)", "epubcfi(/6/6)"), written.map { it.locator })
    }

    @Test
    fun aForgottenPlaceIsNeverSentAndTheNextOneIs() = runTest {
        val saver = saver()
        failing = true
        saver.moved(at(2))
        saver.flush()
        runCurrent()
        failing = false
        saver.forget()
        saver.flush()
        runCurrent()
        assertEquals(emptyList<ProgressUpdate>(), written)
        saver.moved(at(2))
        saver.flush()
        runCurrent()
        assertEquals(listOf("epubcfi(/6/2)"), written.map { it.locator })
    }
}
