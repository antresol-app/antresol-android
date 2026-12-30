package app.antresol.core.reading

import app.antresol.core.model.Progress
import app.antresol.core.model.ProgressUpdate
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.io.IOException

/** Two devices and one server: this device's place never goes over a newer one of the other. */
class ServerPlaceTest {
    private class Memory : UnsentPlaces() {
        val kept = HashMap<Long, UnsentPlace>()
        override fun load(bookId: Long) = kept[bookId]
        override fun save(bookId: Long, place: UnsentPlace) {
            kept[bookId] = place
        }
        override fun remove(bookId: Long) {
            kept.remove(bookId)
        }
        override fun books() = kept.keys.toList()
    }

    private val store = Memory()
    private var server = Progress(locator = "a", fraction = 0.1, updatedAt = "t1")
    private var clock = 1
    private val written = mutableListOf<String>()
    private val newer = mutableListOf<String>()
    private var marks = 0
    private var reachable = true

    /** The server takes the write and the answer is lost. */
    private var answerLost = false

    /** The server answers a question, and a write does not reach it. */
    private var writesFail = false

    private fun place(places: UnsentPlaces = store) = ServerPlace(
        1,
        places,
        ask = {
            if (!reachable) throw IOException("offline")
            server
        },
        send = { update ->
            if (!reachable || writesFail) throw IOException("offline")
            written += update.locator.orEmpty()
            elsewhere(update.locator.orEmpty())
            if (answerLost) throw IOException("no answer")
        },
    ).also {
        it.onNewer = { progress -> newer += progress.locator }
        it.onMarked = { marks++ }
    }

    /** Another device (or this one's write) saves [locator]. */
    private fun elsewhere(locator: String) {
        server = Progress(locator = locator, updatedAt = "t${++clock}")
    }

    private fun at(locator: String) = ProgressUpdate.reader(locator, 0.5)

    private suspend fun ServerPlace.read(locator: String) {
        keep(at(locator))
        write(at(locator))
    }

    @Test
    fun turnedPagesReachTheServer() = runTest {
        val place = place()
        place.opened(server)
        place.read("b")
        place.read("c")
        assertEquals(listOf("b", "c"), written)
        assertNull(store.load(1))
    }

    @Test
    fun aTurnAfterAnotherDeviceReadOnIsNotWritten() = runTest {
        val place = place()
        place.opened(server)
        place.read("b")
        elsewhere("m")
        place.read("c")
        assertEquals(listOf("b"), written)
        assertEquals(listOf("m"), newer)
        assertNull(store.load(1))
        // From the newer place on, reading is saved again.
        place.read("n")
        assertEquals(listOf("b", "n"), written)
    }

    @Test
    fun anotherDeviceThatWentAwayAndCameBackIsNewerToo() = runTest {
        val place = place()
        place.opened(server)
        elsewhere("m")
        elsewhere("a")
        place.read("b")
        assertEquals(emptyList<String>(), written)
    }

    @Test
    fun aPlaceLeftUnsentGoesLaterWhileTheServerHasNotMoved() = runTest {
        place().apply {
            opened(server)
            reachable = false
            runCatching { read("b") }
        }
        reachable = true
        // The process is another by now.
        val next = place()
        assertEquals("b", next.opened(server).locator)
        next.sendUnsent()
        assertEquals(listOf("b"), written)
        assertNull(store.load(1))
    }

    @Test
    fun aPlaceLeftUnsentGivesWayToANewerOne() = runTest {
        place().apply {
            opened(server)
            reachable = false
            runCatching { read("b") }
        }
        reachable = true
        elsewhere("m")
        val next = place()
        assertEquals("m", next.opened(server).locator)
        next.sendUnsent()
        assertEquals(emptyList<String>(), written)
        assertNull(store.load(1))
    }

    @Test
    fun aWriteThatArrivedWithoutAnAnswerIsThisDevicesOwn() = runTest {
        val place = place()
        place.opened(server)
        answerLost = true
        runCatching { place.read("b") }
        answerLost = false
        place.read("c")
        assertEquals(listOf("b", "c"), written)
        assertEquals(emptyList<String>(), newer)
    }

    @Test
    fun aReaderLeftOpenHearsOfTheNewerPlaceAndOnlyOfThat() = runTest {
        val place = place()
        place.opened(server)
        place.read("b")
        place.check()
        assertEquals(emptyList<String>(), newer)
        elsewhere("m")
        place.check()
        assertEquals(listOf("m"), newer)
    }

    @Test
    fun aServerOutOfReachIsAskedAgainBeforeTheWrite() = runTest {
        val place = place()
        place.opened(server)
        reachable = false
        place.check()
        runCatching { place.read("b") }
        reachable = true
        elsewhere("m")
        place.sendUnsent()
        assertEquals(emptyList<String>(), written)
        assertEquals(listOf("m"), newer)
    }

    /** The mark keeps the locator: the server's place looks like the one this device sent. */
    private fun markedAsReadElsewhere() {
        server = server.copy(finished = true, updatedAt = "t${++clock}")
    }

    @Test
    fun aMarkAsReadMadeElsewhereIsNotUndoneByAPlaceLeftUnsent() = runTest {
        val place = place()
        place.opened(server)
        place.read("b")
        reachable = false
        runCatching { place.read("c") }
        reachable = true
        markedAsReadElsewhere()
        place.sendUnsent()
        assertEquals(listOf("b"), written)
        assertNull(store.load(1))
        // The reader is not taken back to where it was, and hears that what it holds is not to be sent.
        assertEquals(emptyList<String>(), newer)
        assertEquals(1, marks)
    }

    @Test
    fun aMarkAsReadStandsAlsoForTheNextReader() = runTest {
        place().apply {
            opened(server)
            read("b")
            reachable = false
            runCatching { read("c") }
        }
        reachable = true
        markedAsReadElsewhere()
        val next = place()
        assertEquals("b", next.opened(server).locator)
        next.sendUnsent()
        assertEquals(listOf("b"), written)
    }

    @Test
    fun theEndOfTheBookReadHereIsNotAMarkMadeElsewhere() = runTest {
        val place = place()
        place.opened(server)
        place.keep(ProgressUpdate.reader("end", 0.99))
        place.write(ProgressUpdate.reader("end", 0.99))
        server = server.copy(finished = true) // as the server counts it at this fraction
        place.read("b")
        assertEquals(listOf("end", "b"), written)
        assertEquals(emptyList<String>(), newer)
    }

    @Test
    fun aLostAnswerAndThenALostWriteDoNotTakeTheReaderBack() = runTest {
        val place = place()
        place.opened(server)
        answerLost = true
        runCatching { place.read("b") } // arrives, no answer
        answerLost = false
        writesFail = true
        runCatching { place.read("c") } // the server is asked, the write does not arrive
        writesFail = false
        place.read("d")
        assertEquals(listOf("b", "d"), written)
        assertEquals(emptyList<String>(), newer)
    }

    @Test
    fun aBookReadAgainAfterTheMarkIsWritten() = runTest {
        place().apply {
            opened(server)
            read("b")
        }
        markedAsReadElsewhere()
        val again = place()
        again.opened(server) // the mark is known from here on
        again.read("c")
        assertEquals(listOf("b", "c"), written)
        assertEquals(0, marks)
    }

    @Test
    fun aPlaceLeftIsSentWithoutAReader() = runTest {
        place().apply {
            opened(server)
            reachable = false
            runCatching { read("b") }
        }
        reachable = true
        place().sendLeft()
        assertEquals(listOf("b"), written)
        assertNull(store.load(1))
    }

    @Test
    fun aMarkMadeAfterAWriteThatDidNotArriveKeepsTheReaderToo() = runTest {
        val place = place()
        place.opened(server)
        place.read("b")
        writesFail = true
        runCatching { place.read("c") }
        writesFail = false
        markedAsReadElsewhere()
        place.check()
        assertEquals(emptyList<String>(), newer)
        assertEquals(1, marks)
        assertNull(store.load(1))
    }

    @Test
    fun aMarkOnABookNeverOpenedBeforeStandsToo() = runTest {
        server = Progress()
        val place = place()
        place.opened(server)
        writesFail = true
        runCatching { place.read("b") }
        writesFail = false
        markedAsReadElsewhere()
        place.sendUnsent()
        assertEquals(emptyList<String>(), written)
        assertEquals(1, marks)
    }
}
