package app.antresol.mobile.ui.components

import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.antresol.core.model.Card
import app.antresol.core.model.Kind
import app.antresol.ui.components.ArtworkImage
import app.antresol.ui.theme.AntresolColors
import app.antresol.ui.theme.AntresolTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/**
 * The cover drawn for a book or an album without a picture: the longest real titles stand on it whole, in at most four
 * lines and with no word cut in two, in every frame the apps draw a cover in. Screenshot:
 * `mobile/build/screenshots/covers.png`.
 */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "ru-w600dp-h800dp-port-xhdpi")
class CoverTitleTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val titles = listOf(
        "Ведьмак . Комплект из 4 книг . The Witcher",
        "Что-то кончается, что-то начинается",
        "Кровь эльфов",
    )
    private val author = "Алексей Примерный"

    /** The search card's book and album covers, the TV's poster and square tiles. */
    private val frames = listOf(DpSize(96.dp, 144.dp), DpSize(96.dp, 96.dp), DpSize(124.dp, 186.dp), DpSize(148.dp, 148.dp))

    private fun draw() {
        compose.setContent {
            AntresolTheme {
                Column(Modifier.fillMaxSize().background(AntresolColors.Background).padding(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    frames.forEachIndexed { f, frame ->
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            titles.forEachIndexed { t, title ->
                                ArtworkImage(url = null, title = title, author = author, modifier = Modifier.size(frame).testTag("cover-$f-$t"))
                            }
                        }
                    }
                }
            }
        }
        compose.waitForIdle()
    }

    private fun layout(text: String, cover: String): TextLayoutResult {
        val results = mutableListOf<TextLayoutResult>()
        val node = compose.onNode(hasText(text) and hasAnyAncestor(hasTestTag(cover)) or (hasText(text) and hasTestTag(cover)), useUnmergedTree = true)
        node.fetchSemanticsNode().config[SemanticsActions.GetTextLayoutResult].action!!.invoke(results)
        return results.single()
    }

    /**
     * Every character of [text] is drawn: no ellipsis, no line or height cut off. (Not `hasVisualOverflow`: the layout a
     * plain text reports is as wide as the box it was offered, so a short one counts as overflowing.)
     */
    private fun TextLayoutResult.isWhole(text: String): Boolean =
        !didOverflowHeight && (0 until lineCount).none(::isLineEllipsized) && getLineEnd(lineCount - 1) == text.length

    private fun assertStandsWhole(title: String, cover: String) {
        val shown = layout(title, cover)
        assertTrue("$title is cut on $cover", shown.isWhole(title))
        assertTrue("$title takes ${shown.lineCount} lines on $cover", shown.lineCount <= 4)
        for (line in 0 until shown.lineCount - 1) {
            val end = shown.getLineEnd(line)
            val broken = !title[end - 1].isWhitespace() && title[end - 1] != '-' && title.getOrNull(end)?.isWhitespace() == false
            assertFalse("a word of $title is cut in two on $cover", broken)
        }
        assertTrue("the author is cut on $cover", layout(author, cover).isWhole(author))
        val box = compose.onNode(hasTestTag(cover), useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
        val words = listOf(title, author).map { compose.onNode(hasText(it) and hasAnyAncestor(hasTestTag(cover)), useUnmergedTree = true).fetchSemanticsNode().boundsInRoot }
        assertTrue("the words run out of $cover", words.all { it.top >= box.top && it.bottom <= box.bottom })
        assertTrue("the author stands under the title on $cover", words[1].top >= words[0].bottom)
    }

    private fun shot(name: String) {
        val view = compose.activity.window.decorView
        val bitmap = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
        compose.runOnUiThread { view.draw(Canvas(bitmap)) }
        File("build/screenshots").apply { mkdirs() }.resolve("$name.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    @Test
    fun theLongestRealTitlesStandWhole() {
        draw()
        shot("covers")
        for (f in frames.indices) titles.forEachIndexed { t, title -> assertStandsWhole(title, "cover-$f-$t") }
    }

    /** With large type a short box cannot take it all: the words still stay inside it, the author with them. */
    @Test
    fun largeTypeStaysInsideTheCover() {
        RuntimeEnvironment.setFontScale(1.5f)
        draw()
        shot("covers-large-type")
        for (f in frames.indices) {
            titles.forEachIndexed { t, title ->
                val box = compose.onNode(hasTestTag("cover-$f-$t"), useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
                for (text in listOf(title, author)) {
                    val words = compose.onNode(hasText(text) and hasAnyAncestor(hasTestTag("cover-$f-$t")), useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
                    assertTrue("$text runs out of cover-$f-$t", words.height > 0 && words.top >= box.top && words.bottom <= box.bottom)
                }
            }
        }
    }

    /**
     * 96 dp is not a whole number of pixels at every density (235.2 px at 392 dpi), and the search card's cover of that
     * width still carries its words, not the initial of a smaller box.
     */
    @Test
    @Config(qualifiers = "ru-w600dp-h800dp-port-392dpi")
    fun theSearchCardsCoverKeepsItsWordsWhateverThePixelsRoundTo() {
        draw()
        for (f in 0..1) titles.indices.forEach { t -> assertStandsWhole(titles[t], "cover-$f-$t") }
    }

    /** The tiles of a search's sections and of «Find and Ask»: a book or an album without a picture names its author. */
    @Test
    fun aBookOrAlbumTileWithoutAPictureNamesItsAuthor() {
        compose.setContent {
            AntresolTheme {
                Row {
                    listOf(Kind.BOOK, Kind.AUDIOBOOK, Kind.ALBUM, Kind.MOVIE).forEachIndexed { i, kind ->
                        MediaCard(Card(id = i + 1L, kind = kind, title = "Title $i", subtitle = "Writer $i"), onClick = {}, width = 140.dp)
                    }
                }
            }
        }
        compose.waitForIdle()
        // Under the tile, and on the drawn cover of all but the film.
        val named = (0..3).map { compose.onAllNodes(hasText("Writer $it"), useUnmergedTree = true).fetchSemanticsNodes().size }
        assertEquals(listOf(2, 2, 2, 1), named)
    }
}
