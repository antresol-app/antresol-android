package app.antresol.mobile.player

import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.DpRect
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.height
import androidx.compose.ui.unit.width
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.antresol.core.model.ItemDetail
import app.antresol.core.model.Kind
import app.antresol.core.together.TogetherApi
import app.antresol.core.together.TogetherConfig
import app.antresol.core.together.TogetherJoin
import app.antresol.core.together.TogetherPerson
import app.antresol.core.together.TogetherSessionView
import app.antresol.core.together.TogetherState
import app.antresol.core.together.TogetherStateResult
import app.antresol.ui.theme.AntresolColors
import app.antresol.ui.theme.AntresolShapes
import app.antresol.ui.theme.AntresolTheme
import app.antresol.ui.together.TogetherInviteModel
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.io.IOException

/**
 * The «Смотреть вместе» sheet on a 360 dp phone: the centred composition (title, what plays and from where, faces that wrap,
 * the button), its measures, the longest texts. Renders (1080 px wide, English and Russian) go to
 * `mobile/build/test-results/invite-shots/android-after-<lang>-<people>[-long|-picked|-refusal].png`.
 */
abstract class InviteSheetShotsBase(private val lang: String) {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val shots = File("build/test-results/invite-shots").apply { mkdirs() }

    private val ru = lang == "ru"

    private fun say(en: String, ru: String) = if (this.ru) ru else en

    private val grey get() = say("kid profile, 18+ film", "детский профиль, фильм 18+")
    private val three get() = if (ru) {
        listOf(TogetherPerson(2, "Мама", "grad-2"), TogetherPerson(3, "Папа", "grad-3"), TogetherPerson(4, "Саша", "grad-4"))
    } else {
        listOf(TogetherPerson(2, "Mom", "grad-2"), TogetherPerson(3, "Dad", "grad-3"), TogetherPerson(4, "Sasha", "grad-4"))
    }
    private val five get() = if (ru) {
        listOf(
            TogetherPerson(2, "Мама", "grad-2"), TogetherPerson(3, "Папа", "grad-3"),
            TogetherPerson(4, "Саша", "grad-4", ok = false, reason = grey),
            TogetherPerson(5, "Тётя Катя", "grad-5"), TogetherPerson(6, "Дядя Миша", "grad-6"),
        )
    } else {
        listOf(
            TogetherPerson(2, "Mom", "grad-2"), TogetherPerson(3, "Dad", "grad-3"),
            TogetherPerson(4, "Sasha", "grad-4", ok = false, reason = grey),
            TogetherPerson(5, "Aunt Kate", "grad-5"), TogetherPerson(6, "Uncle Mike", "grad-6"),
        )
    }
    private val long = listOf(
        TogetherPerson(2, "Константин Константинопольский", "grad-2"),
        TogetherPerson(3, "Maximilian Montgomery", "grad-3"),
        TogetherPerson(4, "Александра Святославовна", "grad-4", ok = false, reason = grey),
        TogetherPerson(5, "Bartholomew Featherstonehaugh", "grad-5"),
        TogetherPerson(6, "Анастасия-Мария", "grad-6"),
    )

    // The episode as the server sends it («Сериал · Сезон 1, серия 5») and the line the sheet makes of it.
    private val episode get() = ItemDetail(
        id = 7,
        kind = Kind.EPISODE,
        title = say("The Good Life", "Хорошая жизнь"),
        subtitle = say("Billions · Season 1, episode 5", "Миллиарды · Сезон 1, серия 5"),
    )
    private val longEpisode get() = if (ru) {
        ItemDetail(
            id = 8,
            kind = Kind.EPISODE,
            title = "Эпизод, в котором все обо всём узнают и никто не молчит",
            subtitle = "Властелин колец: Две крепости. Расширенная версия · С12, Э105",
        )
    } else {
        ItemDetail(
            id = 8,
            kind = Kind.EPISODE,
            title = "The One Where Everybody Finds Out About Everything",
            subtitle = "The Lord of the Rings: The Two Towers Extended Edition · S12, E105",
        )
    }

    private fun api(people: List<TogetherPerson>) = object : TogetherApi {
        override suspend fun config() = TogetherConfig(available = true)
        override suspend fun people(itemId: Long) = people
        override suspend fun create(itemId: Long, invite: List<Long>) = TogetherSessionView(id = 5)
        override suspend fun mine() = emptyList<TogetherSessionView>()
        override suspend fun session(id: Long): TogetherSessionView = error("n/a")
        override suspend fun join(id: Long): TogetherJoin = error("n/a")
        override suspend fun leave(id: Long) = Unit
        override suspend fun decline(id: Long) = Unit
        override suspend fun invite(id: Long, users: List<Long>) = Unit
        override suspend fun putState(id: Long, state: TogetherState): TogetherStateResult = error("n/a")
        override suspend fun diag(id: Long, report: app.antresol.core.together.VoiceDiag) = Unit
        override suspend fun clock() = 0L
    }

    private fun model(people: List<TogetherPerson>, item: ItemDetail?, refuse: Boolean = false): TogetherInviteModel {
        val api = api(people)
        val model = TogetherInviteModel(api, itemId = 42, positionSec = 307.0, itemLine = TogetherInviteModel.itemLine(item)) { users ->
            if (refuse) throw IOException("down") else api.create(42, users)
        }
        runBlocking { model.load() }
        return model
    }

    /** The sheet's content in the sheet's own frame (its colour, corners and drag handle) over a dark player-like backdrop. */
    @OptIn(ExperimentalMaterial3Api::class)
    private fun show(model: TogetherInviteModel) {
        compose.setContent {
            AntresolTheme {
                Box(Modifier.fillMaxSize().background(Color(0xFF2A3440))) {
                    Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.32f)))
                    Column(
                        Modifier.align(Alignment.BottomCenter).fillMaxWidth().clip(AntresolShapes.sheet)
                            .background(AntresolColors.BackgroundElevated).testTag("sheet-frame"),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        BottomSheetDefaults.DragHandle()
                        InviteRow(model, onCalled = {})
                    }
                }
            }
        }
    }

    private fun bounds(tag: String): DpRect = compose.onNodeWithTag(tag).getBoundsInRoot()

    private fun face(id: Long) = bounds("together-face-$id")

    private fun centre(r: DpRect) = (r.left + r.right).value / 2

    private fun near(expected: Float, actual: Float, what: String, tolerance: Float = 0.6f) =
        assertTrue("$what: expected $expected dp, was $actual dp", kotlin.math.abs(expected - actual) <= tolerance)

    /** Everything on the sheet's centre axis, nothing past the margins. */
    private fun assertCentred(vararg tags: String) {
        val axis = centre(bounds("sheet-frame"))
        for (tag in tags) {
            val b = bounds(tag)
            near(axis, centre(b), "$tag centre")
            assertTrue("$tag inside the 16 dp margins: ${b.left}..${b.right}", b.left >= 16.dp - 0.6.dp && b.right <= 344.dp + 0.6.dp)
        }
    }

    private fun shot(name: String) {
        compose.waitForIdle()
        val view = compose.activity.window.decorView
        val bitmap = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
        compose.runOnUiThread { view.draw(Canvas(bitmap)) }
        val density = compose.activity.resources.displayMetrics.density
        val top = (bounds("sheet-frame").top.value * density).toInt()
        val from = (top - (48 * density).toInt()).coerceAtLeast(0)
        val cropped = Bitmap.createBitmap(bitmap, 0, from, bitmap.width, bitmap.height - from)
        assertEquals("1080 px wide", 1080, cropped.width)
        File(shots, "android-after-$lang-$name.png").outputStream().use { cropped.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    // Three profiles in one row: nobody picked, the button says «Invite» and is off; the measures of the centred column.
    @Test
    fun threeFacesStandInOneCentredRowWithNobodyPicked() {
        show(model(three, episode))
        compose.onAllNodesWithTag("together-tick", useUnmergedTree = true).assertCountEquals(0)
        compose.onNodeWithText(say("Invite", "Позвать")).assertIsDisplayed()
        compose.onNodeWithTag("together-call").assertIsNotEnabled()
        compose.onNodeWithText(say("Season 1, episode 5 · The Good Life · Billions", "Сезон 1, серия 5 · Хорошая жизнь · Миллиарды")).assertIsDisplayed()
        compose.onNodeWithText(say("from 5:07", "с 5:07")).assertIsDisplayed()

        assertCentred("together-title", "together-item", "together-from", "together-faces", "together-call")
        // the faces: 56 dp each in a tile 72 dp wide, one row, the group centred
        val a = face(2)
        val b = face(3)
        val c = face(4)
        near(72f, a.width.value, "tile width")
        near(72f, b.left.value - a.left.value, "tile pitch")
        near(a.top.value, c.top.value, "one row")
        near(centre(bounds("sheet-frame")), (a.left.value + c.right.value) / 2, "the group's centre")
        // the gaps: title → item 4, item block → faces 20, faces → button 20, margin 16, bottom 16
        near(4f, bounds("together-item").top.value - bounds("together-title").bottom.value, "title → item")
        near(20f, bounds("together-faces").top.value - bounds("together-from").bottom.value, "item block → faces")
        near(20f, bounds("together-call").top.value - bounds("together-faces").bottom.value, "faces → button")
        near(16f, bounds("together-call").left.value, "left margin")
        near(344f, bounds("together-call").right.value, "right margin")
        near(16f, bounds("sheet-frame").bottom.value - bounds("together-call").bottom.value, "bottom")
        shot("3")

        // one tap: «Invite (1)», on
        compose.onNodeWithTag("together-face-2").performClick()
        compose.onNodeWithText(say("Invite (1)", "Позвать (1)")).assertIsDisplayed()
        compose.onNodeWithTag("together-call").assertIsEnabled()
        // two: the picked shot
        compose.onNodeWithTag("together-face-4").performClick()
        compose.onNodeWithText(say("Invite (2)", "Позвать (2)")).assertIsDisplayed()
        shot("3-picked")
    }

    // Five profiles do not fit in a row at 360 dp: the fifth wraps to a second row, centred, a 16 dp row gap; the reason is centred under them.
    @Test
    fun fiveFacesWrapToASecondCentredRow() {
        show(model(five, episode))
        compose.onNodeWithTag("together-face-4").performClick()
        val axis = centre(bounds("sheet-frame"))
        val first = face(2)
        val fourth = face(5)
        val fifth = face(6)
        near(first.top.value, fourth.top.value, "the first four in one row")
        assertTrue("the fifth in the next row", fifth.top > first.bottom)
        near(16f, fifth.top.value - first.bottom.value, "row gap")
        near(axis, centre(fifth), "the lone fifth tile centred")
        near(axis, (first.left.value + fourth.right.value) / 2, "the row of four centred")
        compose.onNodeWithTag("together-reason").assertIsDisplayed()
        assertCentred("together-reason", "together-faces", "together-call")
        val reason = bounds("together-reason")
        assertTrue("the reason under the faces", reason.top >= bounds("together-faces").bottom)
        compose.onNodeWithTag("together-call").assertIsNotEnabled()
        shot("5")

        compose.onNodeWithTag("together-face-2").performClick()
        compose.onNodeWithTag("together-face-6").performClick()
        compose.onNodeWithText(say("Invite (2)", "Позвать (2)")).assertIsDisplayed()
        shot("5-picked")
    }

    // The longest texts: five long names, a title that needs more than two lines.
    @Test
    fun theLongestTextsStayInsideTheSheet() {
        show(model(long, longEpisode))
        compose.onNodeWithTag("together-face-4").performClick()
        assertCentred("together-title", "together-item", "together-from", "together-faces", "together-reason", "together-call")
        // the item line is two lines at most (15 sp with a 1.35 line height is 20.25 dp a line)
        val item = bounds("together-item")
        assertTrue("two lines at most: ${item.height}", item.height.value <= 2 * 20.25f + 1f)
        // a name is one line under a 56 dp face (4 dp, a 13 sp caption of 15.6 dp), in a tile 72 dp wide: never broken inside a word
        for (id in 2L..6L) {
            val tile = face(id)
            near(72f, tile.width.value, "tile $id width")
            assertTrue("tile $id: ${tile.height}", tile.height.value <= 56f + 4f + 15.6f + 1f)
        }
        shot("5-long")
    }

    // A refusal of the server stands centred under the faces, the picked stay picked.
    @Test
    fun aRefusalStandsCentredUnderTheFaces() {
        show(model(five, episode, refuse = true))
        compose.onNodeWithTag("together-face-3").performClick()
        compose.onNodeWithTag("together-call").performClick()
        compose.waitUntil(5_000) { compose.onAllNodesWithTag("together-refusal").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText(say("Invite (1)", "Позвать (1)")).assertIsDisplayed()
        assertCentred("together-refusal", "together-faces", "together-call")
        assertTrue("under the faces", bounds("together-refusal").top >= bounds("together-faces").bottom)
        shot("5-refusal")
    }

    // Without the playing item's line the sheet is still whole: the title, «From 5:07», the faces.
    @Test
    fun withoutAnItemLineTheSheetIsWhole() {
        show(model(three, null))
        compose.onAllNodesWithTag("together-item").assertCountEquals(0)
        compose.onNodeWithText(say("from 5:07", "с 5:07")).assertIsDisplayed()
        assertCentred("together-title", "together-from", "together-faces", "together-call")
        near(4f, bounds("together-from").top.value - bounds("together-title").bottom.value, "title → from")
    }

    // The real sheet (a modal bottom sheet) is as high as its content and the drag handle: no empty band above it.
    @Test
    fun theSheetIsAsHighAsItsContent() {
        val model = model(five, episode)
        compose.setContent {
            AntresolTheme { Box(Modifier.fillMaxSize().background(Color(0xFF2A3440))) { InviteSheet(model, onDismiss = {}, onCalled = {}) } }
        }
        compose.waitForIdle()
        val sheet = bounds("together-sheet")
        val content = bounds("together-invite-sheet")
        // the handle (a 4 dp bar between 22 dp) above the content, nothing else: no band of air, whatever the window is
        val band = sheet.height.value - content.height.value
        assertTrue("an empty band of $band dp (sheet ${sheet.height}, content ${content.height})", band >= 0f && band <= 80f)
        assertTrue("a sheet of five faces in two rows is ${sheet.height} high", sheet.height.value in 300f..460f)
    }
}

@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "en-w360dp-h800dp-xxhdpi")
class InviteSheetShotsEn : InviteSheetShotsBase("en")

@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "ru-w360dp-h800dp-xxhdpi")
class InviteSheetShotsRu : InviteSheetShotsBase("ru")
