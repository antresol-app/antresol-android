package app.antresol.core.ways

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class WayCallTextTest {
    @Test
    fun aRunComesBackWithoutWhereItStarted() {
        val series = WayTarget("series", 86831, inLibrary = false, title = "Anthology", poster = "/p", backdrop = "/b")
        val call = WayCall(way("watch", episodes = true), series, season = 1, episode = 2, startSec = 812.0)
        assertEquals(call.copy(startSec = null), WayCallText.read(WayCallText.write(call)))
    }

    @Test
    fun aFilmHasNoEpisode() {
        val call = WayCall(way("watch"), WayTarget("movie", 603, inLibrary = true, title = "The Matrix"))
        assertEquals(call, WayCallText.read(WayCallText.write(call)))
    }

    @Test
    fun anotherTextIsNoRun() {
        assertNull(WayCallText.read("way-1"))
        assertNull(WayCallText.read("{}"))
    }
}
