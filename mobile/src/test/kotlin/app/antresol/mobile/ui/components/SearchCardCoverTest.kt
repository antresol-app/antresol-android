package app.antresol.mobile.ui.components

import app.antresol.ui.theme.AntresolMotion
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** A search card's cover keeps its own shape: a book's 2:3, an album's 1:1, else the wide picture. */
class SearchCardCoverTest {
    @Test
    fun theCoverFrameFollowsTheArt() {
        assertEquals(AntresolMotion.POSTER_ASPECT, coverAspect("portrait"))
        assertEquals(1f, coverAspect("square"))
        assertNull(coverAspect(null))
        assertNull(coverAspect("panorama"))
    }
}
