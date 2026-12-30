package app.antresol.ui.theme

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Search's section tiles carry a white bold title: every colour of every tile holds 3:1 against white. The same six
 * as the web app's (`--tile-*`) and the iPhone's.
 */
class SearchTilesTest {
    private val tiles = mapOf(
        "movies" to AntresolGradients.tileMovies,
        "series" to AntresolGradients.tileSeries,
        "music" to AntresolGradients.tileMusic,
        "books" to AntresolGradients.tileBooks,
        "audiobooks" to AntresolGradients.tileAudiobooks,
        "comics" to AntresolGradients.tileComics,
    )

    private fun contrastWithWhite(colour: Color) = (AntresolColors.OnMedia.luminance() + 0.05f) / (colour.luminance() + 0.05f)

    @Test
    fun theWhiteTitleIsReadableOnEveryTile() {
        val low = tiles.flatMap { (name, colours) ->
            listOf(colours.first, colours.second).map { name to contrastWithWhite(it) }.filter { it.second < 3f }
        }
        assertEquals(emptyList<Pair<String, Float>>(), low)
    }

    @Test
    fun theTilesDiffer() {
        assertTrue(tiles.values.toSet().size == tiles.size)
    }
}
