package app.antresol.core.reading

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ReadingPlaceTest {
    private val saved = ReadingPosition("epubcfi(/6/8!/4/10)", 0.5)
    private val settled = ReadingPosition("epubcfi(/6/8!/4/6)", 0.48)
    private val next = ReadingPosition("epubcfi(/6/8!/4/20)", 0.52)

    @Test
    fun openingTheBookSavesNothingAndKeepsTheSavedPlace() {
        val place = ReadingPlace(saved)
        // The page settles on its own page start, which is not the stored position.
        assertNull(place.shown(settled))
        assertEquals(saved, place.anchor)
    }

    @Test
    fun aMoveIsSavedAndBecomesThePlace() {
        val place = ReadingPlace(saved)
        place.userMoved()
        assertEquals(next, place.shown(next))
        assertEquals(next, place.anchor)
    }

    @Test
    fun aRelayoutAfterAMoveDoesNotMoveThePlaceAgain() {
        val place = ReadingPlace(saved)
        place.userMoved()
        place.shown(next)
        place.settling() // rotated, or the type size changed
        assertNull(place.shown(settled))
        assertEquals(next, place.anchor)
    }
}
