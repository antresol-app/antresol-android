package app.antresol.mobile

import android.graphics.Bitmap
import androidx.activity.ComponentActivity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasAnyDescendant
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isHeading
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.text.TextLayoutResult
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.antresol.fixtures.FakeServer
import app.antresol.fixtures.shotOfAllWindows
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Where things are on the phone's and the tablet's screens, upright and on the side, at larger fonts: nothing is
 * squeezed, cut or drawn over something else, and what belongs on one line is on it.
 */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34])
class PhoneLayoutUiTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val fake = FakeServer().apply {
        mediaLibrary = true
        channelCount = 12
        requestsOpen = true
    }
    private val shell = PhoneShell(compose, fake)

    @After
    fun tearDown() = shell.close()

    private fun open(fontScale: Float = 1f) {
        RuntimeEnvironment.setFontScale(fontScale)
        shell.open()
    }

    private val density get() = compose.activity.resources.displayMetrics.density
    private val windowHeight get() = compose.activity.window.decorView.height / density
    private val windowWidth get() = compose.activity.window.decorView.width / density

    private fun assertNear(what: String, expected: Float, actual: Float) =
        assertTrue("$what: expected $expected dp, is $actual dp", kotlin.math.abs(expected - actual) <= 0.6f)

    /** No line of these texts ends in «…» and no word is broken in two. */
    private fun assertWhole(matcher: SemanticsMatcher) {
        val nodes = shell.nodes(matcher)
        assertTrue("no text found", nodes.isNotEmpty())
        for (node in nodes) {
            val results = mutableListOf<TextLayoutResult>()
            node.config.getOrNull(SemanticsActions.GetTextLayoutResult)?.action?.invoke(results)
            val layout = results.singleOrNull() ?: continue
            val text = layout.layoutInput.text.text
            for (line in 0 until layout.lineCount) {
                val inside = layout.getLineRight(line) <= layout.size.width + 1 && layout.getLineBottom(line) <= layout.size.height + 1
                assertTrue("«$text» is cut", inside && !layout.isLineEllipsized(line))
            }
            for (line in 0 until layout.lineCount - 1) {
                val end = layout.getLineEnd(line)
                assertTrue("a word of «$text» is broken", text[end - 1].isWhitespace() || text[end - 1] == '-')
            }
        }
    }

    private fun nowPlayingControlsAreWhole() {
        val play = shell.box(hasTestTag("now-playing-play-pause"))
        assertTrue("play/pause is squeezed: $play", play.height >= 64f && play.width >= 64f)
        for (tag in listOf("panel-lyrics", "panel-queue", "panel-chapters", "now-playing-sleep")) {
            if (shell.nodes(hasTestTag(tag)).isEmpty()) continue
            val box = shell.box(hasTestTag(tag))
            assertTrue("$tag is squeezed: $box", box.height >= 36f)
        }
        for (tag in listOf("now-playing-play-pause", "panel-lyrics", "panel-queue", "panel-chapters", "now-playing-sleep")) {
            if (shell.nodes(hasTestTag(tag)).isEmpty()) continue
            compose.onNode(hasTestTag(tag)).performScrollTo().assertIsDisplayed()
        }
    }

    @Test
    @Config(qualifiers = "ru-w800dp-h312dp-land-xhdpi")
    fun nowPlayingOfASongFitsASmallPhoneOnItsSide() {
        open()
        shell.playSong()
        shell.openNowPlaying()
        nowPlayingControlsAreWhole()
        val last = shell.box(hasTestTag("panel-queue"))
        assertTrue("the last row is off the screen: $last of $windowHeight", last.bottom <= windowHeight)
    }

    @Test
    @Config(qualifiers = "ru-w800dp-h312dp-land-xhdpi")
    fun nowPlayingOfABookKeepsItsControlsWhole() {
        open(1.3f)
        shell.playBook()
        shell.openNowPlaying()
        nowPlayingControlsAreWhole()
    }

    @Test
    @Config(qualifiers = "ru-w360dp-h640dp-port-xhdpi")
    fun nowPlayingUprightKeepsItsControlsWhole() {
        open()
        shell.playSong()
        shell.openNowPlaying()
        val play = shell.box(hasTestTag("now-playing-play-pause"))
        assertTrue("play/pause is squeezed: $play", play.height >= 64f && play.width >= 64f)
    }

    @Test
    @Config(qualifiers = "ru-w800dp-h312dp-land-xhdpi")
    fun theAccountSheetScrollsOnAPhoneOnItsSide() {
        open()
        shell.click(hasContentDescription("Alex", substring = true))
        shell.settle(30)
        compose.onNode(hasScrollAction() and hasAnyDescendant(hasTestTag("account-settings"))).assertExists()
        val rows = compose.onAllNodes(hasTestTag("account-sign-out"))
        rows.onLast().performScrollTo()
        shell.settle()
        val row = shell.box(hasTestTag("account-sign-out"))
        assertTrue("the last row is off the screen: $row of $windowHeight", row.bottom <= windowHeight && row.height >= 44f)
    }

    private fun browseTilesAreWhole(fontScale: Float) {
        open(fontScale)
        shell.click(hasTestTag("tab-Search"))
        shell.waitFor(hasTestTag("browse-icon"))
        val icons = shell.nodes(hasTestTag("browse-icon"))
        assertEquals(6, icons.size)
        val tiles = SemanticsMatcher("a browse tile") { node -> node.children.any { it.config.getOrNull(SemanticsProperties.TestTag) == "browse-icon" } }
        for (tile in shell.nodes(tiles)) {
            val (label, icon) = tile.children
            val gap = (icon.boundsInRoot.top - label.boundsInRoot.bottom) / density
            assertTrue("${label.config[SemanticsProperties.Text]}: $gap dp between the label and the icon", gap >= 7.5f)
        }
        assertWhole(hasAnyAncestor(tiles) and SemanticsMatcher.keyIsDefined(SemanticsProperties.Text))
    }

    @Test
    @Config(qualifiers = "ru-w360dp-h800dp-port-xhdpi")
    fun theRussianBrowseTilesAreWhole() = browseTilesAreWhole(1f)

    @Test
    @Config(qualifiers = "ru-w360dp-h800dp-port-xhdpi")
    fun theRussianBrowseTilesAreWholeAtALargeFont() = browseTilesAreWhole(1.3f)

    @Test
    @Config(qualifiers = "en-w360dp-h800dp-port-xhdpi")
    fun theBrowseTilesAreWholeAtTheLargestFont() = browseTilesAreWhole(2f)

    /** A tab's title does not jump when another tab is picked. */
    @Test
    @Config(qualifiers = "en-w360dp-h800dp-port-xhdpi")
    fun theTitlesOfAllTabsAreOnOneLine() {
        open()
        val tops = listOf("Movies", "Shows", "Music", "Books", "Search").associateWith { name ->
            shell.click(hasTestTag("tab-$name"))
            shell.box(isHeading() and hasText(name)).top
        }
        for ((name, top) in tops) assertNear("the title of $name", tops.getValue("Search"), top)
    }

    @Test
    @Config(qualifiers = "ru-w800dp-h360dp-land-xhdpi")
    fun channelsLeaveRoomForThemselvesOnAPhoneOnItsSide() {
        open()
        shell.click(hasTestTag("tab-Tv"))
        shell.box(hasContentDescription("Alex", substring = true))
        val first = shell.box(hasText("Channel 1"))
        val bar = shell.box(hasTestTag("tab-Tv"))
        assertTrue("the first channel is at $first", first.top < 100f)
        compose.onAllNodes(hasAnyAncestor(hasTestTag("tv-view")) and hasClickAction(), useUnmergedTree = true)
            .onLast().performSemanticsAction(SemanticsActions.OnClick)
        shell.settle()
        val second = shell.box(hasText("Channel 2"))
        assertTrue("two channels of the guide above the bar: the second is at $second, the bar at $bar", second.bottom < bar.top)
        shell.box(hasTestTag("tv-filters"))
    }

    /** Half of an upright phone's screen is low, but too narrow for the title, the switch and the filters side by side. */
    @Test
    @Config(qualifiers = "ru-w360dp-h380dp-port-xhdpi")
    fun theChannelFiltersKeepTheirRowInASplitScreen() {
        fun assertOwnRow(view: String) {
            val filters = shell.box(hasTestTag("tv-filters"))
            assertTrue("$view: the filters are at $filters", filters.top >= shell.box(hasTestTag("tv-view")).bottom && filters.width > windowWidth * 2 / 3)
        }
        open(1.3f)
        shell.click(hasTestTag("tab-Tv"))
        assertOwnRow("channels")
        compose.onAllNodes(hasAnyAncestor(hasTestTag("tv-view")) and hasClickAction(), useUnmergedTree = true)
            .onLast().performSemanticsAction(SemanticsActions.OnClick)
        shell.settle()
        assertOwnRow("guide")
    }

    @Test
    @Config(qualifiers = "en-w1024dp-h768dp-land-xhdpi")
    fun onATabletThingsKeepTheirLinesAndTheirSizes() {
        open()
        // The hero starts where the header and the shelves do.
        assertNear("the hero's button", 16f, shell.box(hasTestTag("hero-play")).left)
        shell.click(hasTestTag("tab-Music"))
        shell.playSong()
        shell.settle()
        val mini = shell.box(hasTestTag("mini-player"))
        val first = shell.box(hasTestTag("tab-Home"))
        val search = shell.box(hasTestTag("tab-Search"))
        assertTrue("the mini player $mini is as wide as the bar ${first.left}..${search.right}", mini.left <= first.left && first.left - mini.left < 6f)
        assertNear("the right edge of the mini player", search.right, mini.right)
        shell.click(hasAnyDescendant(hasText("Sample Record")) and hasClickAction() and !hasTestTag("mini-player"))
        val play = shell.box(hasTestTag("play-all"))
        val shuffle = shell.box(hasTestTag("shuffle-all"))
        assertTrue("Play is $play wide", play.width in 120f..200f)
        assertNear("the middle of Play and Shuffle", windowWidth / 2, (play.left + shuffle.right) / 2)
    }

    @Test
    @Config(qualifiers = "ru-w360dp-h800dp-port-xhdpi")
    fun theHeroButtonsAreWholeAtALargeFont() {
        open(1.3f)
        for (tag in listOf("hero-play", "hero-details")) assertWhole(hasAnyAncestor(hasTestTag(tag)) and SemanticsMatcher.keyIsDefined(SemanticsProperties.Text))
    }

    /** What is on, chosen or favourite is told, not only coloured; music is listened to, not watched. */
    @Test
    @Config(qualifiers = "ru-w360dp-h800dp-port-xhdpi")
    fun aScreenReaderIsToldWhatIsOn() {
        fun <T> value(tag: String, key: androidx.compose.ui.semantics.SemanticsPropertyKey<T>): T? = shell.nodes(hasTestTag(tag)).first().config.getOrNull(key)
        open()
        shell.click(hasTestTag("tab-Music"))
        shell.click(hasAnyDescendant(hasText("Sample Record")) and hasClickAction())
        shell.box(hasText("Слушать") and hasAnyAncestor(hasTestTag("play-all")))
        shell.playSong()
        shell.settle()
        assertEquals(true, value("track-15", SemanticsProperties.Selected))
        assertEquals(listOf("Воспроизвести"), value("mini-play-pause", SemanticsProperties.ContentDescription))
        shell.openNowPlaying()
        assertEquals(ToggleableState.Off, value("now-playing-shuffle", SemanticsProperties.ToggleableState))
        assertEquals("Выключен", value("now-playing-repeat", SemanticsProperties.StateDescription))
        assertEquals(false, value("panel-queue", SemanticsProperties.Selected))
        shell.click(hasTestTag("panel-queue"))
        assertEquals(true, value("panel-queue", SemanticsProperties.Selected))
    }

    /** The way from a shelf to an album and to an audiobook, with the server's own answers. */
    @Test
    @Config(qualifiers = "ru-w360dp-h800dp-port-xhdpi")
    fun anAlbumAndAnAudiobookOpenFromTheirTabs() {
        open(1.3f)
        shell.click(hasTestTag("tab-Music"))
        shell.click(hasAnyDescendant(hasText("Sample Record")) and hasClickAction())
        shell.waitFor(hasTestTag("play-all"))
        for (tag in listOf("play-all", "shuffle-all")) assertWhole(hasAnyAncestor(hasTestTag(tag)) and SemanticsMatcher.keyIsDefined(SemanticsProperties.Text))
        shell.waitFor(hasTestTag("track-15"))
        shell.click(hasTestTag("tab-Books"))
        shell.click(hasAnyDescendant(hasText("Chapter Book")) and hasClickAction())
        shell.waitFor(hasTestTag("book-listen"))
        shell.waitFor(hasTestTag("chapter-0"))
        assertWhole(hasAnyAncestor(hasTestTag("book-listen")) and SemanticsMatcher.keyIsDefined(SemanticsProperties.Text))
    }

    /** The gallery's shots: a sheet is a window of its own and is on them. */
    @Test
    @Config(qualifiers = "en-w360dp-h800dp-port-xhdpi")
    fun aShotShowsTheSheetOverThePage() {
        fun shot(): Bitmap {
            lateinit var bitmap: Bitmap
            compose.runOnUiThread { bitmap = shotOfAllWindows(compose.activity) }
            return bitmap
        }
        open()
        shell.click(hasTestTag("tab-Search"))
        val page = shot()
        assertTrue(page.sameAs(shot()))
        shell.click(hasContentDescription("Alex", substring = true))
        shell.settle(30)
        assertTrue(!page.sameAs(shot()))
    }
}
