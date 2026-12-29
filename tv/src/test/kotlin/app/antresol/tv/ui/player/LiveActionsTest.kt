package app.antresol.tv.ui.player

import app.antresol.tv.ui.player.LiveAction.Audio
import app.antresol.tv.ui.player.LiveAction.Favorite
import app.antresol.tv.ui.player.LiveAction.GoLive
import app.antresol.tv.ui.player.LiveAction.PlayPause
import org.junit.Assert.assertEquals
import org.junit.Test

/** The buttons of the live banner come and go; OK must run the one the viewer chose. */
class LiveActionsTest {
    private val atTheEdge = listOf(PlayPause, Favorite, Audio)
    private val behind = listOf(PlayPause, GoLive, Favorite, Audio)

    @Test
    fun theChoiceStaysOnItsButtonWhenAnotherOneComesBeforeIt() {
        val chosen = atTheEdge.stepFrom(PlayPause, 1)
        assertEquals(Favorite, chosen)
        assertEquals(Favorite, behind[behind.placeOf(chosen)])
        assertEquals(Favorite, atTheEdge[atTheEdge.placeOf(chosen)])
    }

    @Test
    fun aChosenButtonThatIsGoneLeavesTheOneBeforeIt() {
        assertEquals(PlayPause, atTheEdge[atTheEdge.placeOf(GoLive)])
        assertEquals(Favorite, listOf(PlayPause, Favorite).stepFrom(Audio, 0))
    }

    @Test
    fun leftAndRightStopAtTheEnds() {
        assertEquals(PlayPause, behind.stepFrom(PlayPause, -1))
        assertEquals(GoLive, behind.stepFrom(PlayPause, 1))
        assertEquals(Audio, behind.stepFrom(Audio, 1))
    }
}
