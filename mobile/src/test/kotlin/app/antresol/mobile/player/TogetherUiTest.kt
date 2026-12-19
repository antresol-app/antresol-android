package app.antresol.mobile.player

import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.antresol.core.together.REACTIONS
import app.antresol.core.together.TogetherApi
import app.antresol.core.together.TogetherConfig
import app.antresol.core.together.TogetherJoin
import app.antresol.core.together.TogetherMember
import app.antresol.core.together.TogetherPerson
import app.antresol.core.together.TogetherProfile
import app.antresol.core.together.TogetherSessionView
import app.antresol.core.together.TogetherState
import app.antresol.core.together.TogetherStateResult
import app.antresol.core.together.TogetherStatus
import app.antresol.mobile.R
import app.antresol.ui.theme.AntresolTheme
import app.antresol.ui.together.TogetherCaption
import app.antresol.ui.together.TogetherNotice
import app.antresol.ui.together.TogetherInvitation
import app.antresol.ui.together.TogetherInviteModel
import app.antresol.ui.together.TogetherView
import app.antresol.ui.together.TogetherWaiting
import kotlinx.coroutines.runBlocking
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.width
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/**
 * «Смотреть вместе» over the phone player: the capsule, the invitation row, the banner, what the session says over the
 * picture. Screenshots go to `mobile/build/screenshots/together-*.png`.
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [34], qualifiers = "ru-w780dp-h360dp-land-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class TogetherUiTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val shots = File("build/screenshots").apply { mkdirs() }

    private val mama = TogetherMember(1, "Мама", "grad-1", status = TogetherStatus.JOINED)
    private val dad = TogetherMember(2, "Папа", "grad-2", status = TogetherStatus.JOINED)
    private val kid = TogetherMember(3, "Саша", "grad-3", status = TogetherStatus.JOINED)

    private fun string(id: Int, vararg args: Any) = compose.activity.getString(id, *args)

    private fun show(content: @androidx.compose.runtime.Composable androidx.compose.foundation.layout.BoxScope.() -> Unit) {
        compose.setContent { AntresolTheme { Box(Modifier.fillMaxSize().background(Color(0xFF2A3440))) { content() } } }
    }

    // The capsule: the faces (the speaker with a ring), the microphone (crossed when off), the reactions, the way out.
    @Test
    fun theCapsuleShowsFacesAndTheButtonsWork() {
        var mics = 0
        var left = 0
        val reacted = ArrayList<String>()
        show {
            TogetherCapsule(
                people = listOf(mama, dad, kid),
                speaking = listOf(3L),
                micOn = false,
                micDenied = false,
                onMic = { mics++ },
                onReact = { reacted += it },
                onLeave = { left++ },
                modifier = Modifier.align(Alignment.TopCenter),
            )
        }
        compose.onAllNodesWithTag("together-person").assertCountEquals(2)
        compose.onAllNodesWithTag("together-speaking").assertCountEquals(1)
        compose.onNodeWithContentDescription(string(R.string.together_speaking, "Саша")).assertIsDisplayed()
        shot("together-capsule")

        compose.onNodeWithContentDescription(string(R.string.together_mic_on)).performClick()
        assertEquals(1, mics)
        compose.onNodeWithContentDescription(string(R.string.together_react)).performClick()
        compose.onAllNodesWithTag("together-emoji").assertCountEquals(REACTIONS.size)
        // the faces stay where they are while the reactions are open (a pill of its own under the capsule, as on the web)
        compose.onAllNodesWithTag("together-person").assertCountEquals(2)
        compose.onAllNodesWithTag("together-speaking").assertCountEquals(1)
        val capsule = compose.onNodeWithTag("together-capsule").getBoundsInRoot()
        val picker = compose.onNodeWithTag("together-picker").getBoundsInRoot()
        assertTrue("the picker is under the capsule's row", picker.top >= capsule.top + 40.dp)
        shot("together-reactions")
        compose.onNodeWithContentDescription(string(R.string.together_react_send, REACTIONS[2])).performClick()
        assertEquals(listOf(REACTIONS[2]), reacted)
        compose.onAllNodesWithTag("together-emoji").assertCountEquals(0)
        compose.onNodeWithContentDescription(string(R.string.together_leave)).performClick()
        assertEquals(1, left)
    }

    // «Звук»: the button before the microphone opens the panel with the one slider; moving it says the balance, in the words of the owner's pick.
    @Test
    fun theSoundButtonOpensThePanelWithTheBalanceSlider() {
        var balance by mutableStateOf(0.5)
        val moved = ArrayList<Double>()
        val sounding = ArrayList<Boolean>()
        show {
            TogetherCapsule(
                people = listOf(mama, dad),
                speaking = emptyList(),
                micOn = true,
                micDenied = false,
                onMic = {},
                onReact = {},
                onLeave = {},
                balance = balance,
                onBalance = {
                    moved += it
                    balance = it
                },
                onSounding = { sounding += it },
                modifier = Modifier.align(Alignment.TopCenter),
            )
        }
        compose.onAllNodesWithTag("together-sound-panel").assertCountEquals(0)
        // the button is before the microphone
        val sound = compose.onNodeWithTag("together-sound").getBoundsInRoot()
        val mic = compose.onNodeWithTag("together-mic").getBoundsInRoot()
        assertTrue("the sound button is left of the microphone", sound.right <= mic.left)

        compose.onNodeWithContentDescription(string(R.string.together_sound)).performClick()
        // the panel is a popup window: it is found, but Robolectric does not lay a popup's window out on the screen
        compose.onNodeWithTag("together-sound-panel").assertExists()
        compose.onNodeWithText(string(R.string.together_balance_title)).assertExists()
        compose.onNodeWithContentDescription(string(R.string.together_balance_label)).assertExists()
        // no «Фильм»/«Голоса» words and no footnote: the ends are told by the icons
        compose.onAllNodesWithText("Фильм").assertCountEquals(0)
        compose.onAllNodesWithText("Голоса").assertCountEquals(0)
        compose.onNodeWithTag("together-balance-value").assertTextEquals("50 %")
        // the panel is as wide as the capsule
        val capsule = compose.onNodeWithTag("together-capsule").getBoundsInRoot()
        val panel = compose.onNodeWithTag("together-sound-panel").getBoundsInRoot()
        assertEquals("the panel is as wide as the capsule", capsule.width.value, panel.width.value, 0.5f)

        // the slider has stops at every quarter: the nearest one is taken, and the value above follows
        compose.onNodeWithTag("together-balance").performSemanticsAction(SemanticsActions.SetProgress) { it(0.8f) }
        assertEquals(0.75, moved.last(), 1e-6)
        compose.onNodeWithTag("together-balance").assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "75 %"))
        compose.onNodeWithTag("together-balance-value").assertTextEquals("75 %")

        compose.onNodeWithContentDescription(string(R.string.together_sound)).performClick()
        compose.onAllNodesWithTag("together-sound-panel").assertCountEquals(0)
        assertEquals(listOf(true, false), sounding)
    }

    // A microphone that is not allowed says so in its label.
    @Test
    fun aDeniedMicrophoneSaysSo() {
        show {
            TogetherCapsule(listOf(mama), emptyList(), micOn = false, micDenied = true, onMic = {}, onReact = {}, onLeave = {})
        }
        compose.onNodeWithContentDescription(string(R.string.together_mic_denied)).assertIsDisplayed()
    }

    // The voice room is out: «Нет связи» under the capsule; with it back, nothing.
    @Test
    fun anOfflineCapsuleSaysThereIsNoConnection() {
        var offline by mutableStateOf(true)
        show {
            TogetherCapsule(listOf(mama), emptyList(), micOn = false, micDenied = false, offline = offline, onMic = {}, onReact = {}, onLeave = {})
        }
        compose.onNodeWithText(string(R.string.together_offline)).assertIsDisplayed()
        offline = false
        compose.waitForIdle()
        compose.onAllNodesWithTag("together-offline").assertCountEquals(0)
    }

    // The invitation row: a tap ticks (a blue tick), a grey face says why, «Позвать (N)» counts the ticked and asks them.
    @Test
    fun theInviteRowTicksExplainsAndCalls() {
        val api = object : TogetherApi {
            override suspend fun config() = TogetherConfig(available = true)
            override suspend fun people(itemId: Long) = listOf(
                TogetherPerson(2, "Папа", "grad-2"),
                TogetherPerson(3, "Саша", "grad-3", ok = false, reason = "детский профиль, фильм 18+"),
                TogetherPerson(4, "Тётя", "grad-4"),
            )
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
        val called = ArrayList<List<Long>>()
        var done = 0
        val model = TogetherInviteModel(api, itemId = 42, positionSec = 4_360.0) { users ->
            called += users
            api.create(42, users)
        }
        runBlocking { model.load() }
        show { InviteRow(model, onCalled = { done++ }, modifier = Modifier.align(Alignment.BottomCenter)) }

        compose.onAllNodesWithTag("together-tick", useUnmergedTree = true).assertCountEquals(0)
        compose.onNodeWithTag("together-face-2").performClick()
        compose.onNodeWithTag("together-face-4").performClick()
        compose.onAllNodesWithTag("together-tick", useUnmergedTree = true).assertCountEquals(2)
        compose.onNodeWithText(string(R.string.together_sheet_invite, 2)).assertIsDisplayed()

        compose.onNodeWithTag("together-face-3").performClick()
        compose.onNodeWithText(string(R.string.together_person_cannot, "Саша", "детский профиль, фильм 18+")).assertIsDisplayed()
        shot("together-invite")

        compose.onNodeWithTag("together-call").performClick()
        compose.waitUntil(5_000) { done == 1 }
        assertEquals(listOf(listOf(2L, 4L)), called)
    }

    // M3: nobody is picked when the sheet opens: «Позвать» without a count, off; after one tap «Позвать (1)», on; untick: off again.
    @Test
    fun theInviteSheetOpensWithNobodyPickedAndTheButtonOff() {
        val api = object : TogetherApi {
            override suspend fun config() = TogetherConfig(available = true)
            override suspend fun people(itemId: Long) = listOf(
                TogetherPerson(2, "Папа", "grad-2"),
                TogetherPerson(3, "Саша", "grad-3", ok = false, reason = "детский профиль, фильм 18+"),
                TogetherPerson(4, "Тётя", "grad-4"),
            )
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
        val called = ArrayList<List<Long>>()
        val model = TogetherInviteModel(api, itemId = 42, positionSec = 307.0, itemLine = "Сезон 1, серия 5 · Хорошая жизнь · Миллиарды") { users ->
            called += users
            api.create(42, users)
        }
        runBlocking { model.load() }
        var done = 0
        show { InviteRow(model, onCalled = { done++ }, modifier = Modifier.align(Alignment.BottomCenter)) }

        // open: nothing ticked, the button says «Позвать» and is off (a tap on it does nothing)
        compose.onAllNodesWithTag("together-tick", useUnmergedTree = true).assertCountEquals(0)
        compose.onNodeWithText("Позвать").assertIsDisplayed()
        compose.onNodeWithTag("together-call").assertIsNotEnabled()
        compose.onNodeWithTag("together-call").performClick()
        compose.waitForIdle()
        assertEquals(0, called.size)
        assertEquals(0, done)
        // what plays and from where
        compose.onNodeWithText("Сезон 1, серия 5 · Хорошая жизнь · Миллиарды").assertIsDisplayed()
        compose.onNodeWithText("с 5:07").assertIsDisplayed()

        // one tap: «Позвать (1)», on
        compose.onNodeWithTag("together-face-2").performClick()
        compose.onNodeWithText("Позвать (1)").assertIsDisplayed()
        compose.onNodeWithTag("together-call").assertIsEnabled()

        // a grey face does not count; untick: back to «Позвать», off
        compose.onNodeWithTag("together-face-3").performClick()
        compose.onNodeWithText("Позвать (1)").assertIsDisplayed()
        compose.onNodeWithTag("together-face-2").performClick()
        compose.onNodeWithText("Позвать").assertIsDisplayed()
        compose.onNodeWithTag("together-call").assertIsNotEnabled()
    }

    // The banner of an invitation: who asks, which title, and the two answers.
    @Test
    fun theBannerAsksAndAnswers() {
        var watch = 0
        var later = 0
        show {
            InviteBanner(
                TogetherInvitation(9, 42, "Песчаное море", TogetherProfile(2, "Мама", "grad-1")),
                onWatch = { watch++ },
                onLater = { later++ },
                modifier = Modifier.align(Alignment.TopCenter),
            )
        }
        compose.onNodeWithText(string(R.string.together_banner_title, "Мама", "Песчаное море")).assertIsDisplayed()
        shot("together-banner")
        compose.onNodeWithText(string(R.string.together_banner_later)).performClick()
        compose.onNodeWithText(string(R.string.together_banner_watch)).performClick()
        assertEquals(1, later)
        assertEquals(1, watch)
    }

    // Over the picture: the wait with «Начать без него» (after 20 s), the caption, the speaker while the controls are hidden.
    @Test
    fun theOverlaySaysWhatTheSessionDoes() {
        var started = 0
        var view by mutableStateOf(
            TogetherView(
                members = listOf(mama, dad, kid),
                speaking = listOf(3L),
                waiting = TogetherWaiting(listOf(2L), listOf("Папа"), canStartWithout = false),
                caption = TogetherCaption(1, TogetherCaption.Kind.Pause, "Папа"),
                notice = TogetherNotice(1, "Папа не может смотреть следующую серию"),
            ),
        )
        var controls by mutableStateOf(false)
        show { TogetherOverlay(view, controlsVisible = controls, onStartWithout = { started++ }) }

        compose.onNodeWithText(string(R.string.together_wait, "Папа")).assertIsDisplayed()
        compose.onNodeWithText(string(R.string.together_caption_pause, "Папа")).assertIsDisplayed()
        compose.onNodeWithText(string(R.string.together_speaking, "Саша")).assertIsDisplayed()
        compose.onNodeWithText("Папа не может смотреть следующую серию").assertIsDisplayed()
        compose.onAllNodesWithTag("together-start-without").assertCountEquals(0)
        shot("together-overlay")

        // 20 s later the way out of the wait is there; with the controls shown the capsule speaks for the speaker
        view = view.copy(waiting = TogetherWaiting(listOf(2L), listOf("Папа"), canStartWithout = true))
        controls = true
        compose.waitForIdle()
        compose.onNodeWithText(string(R.string.together_start_without)).performClick()
        assertEquals(1, started)
        compose.onAllNodesWithTag("together-speaker").assertCountEquals(0)
    }

    // M2: with the controls shown the notes are under the capsule (and its reactions), never over it; without them they are at the top.
    @Test
    fun theNotesStayUnderTheCapsuleWhileTheControlsAreShown() {
        var controls by mutableStateOf(true)
        var reacting by mutableStateOf(false)
        val view = TogetherView(
            members = listOf(mama, dad),
            caption = TogetherCaption(1, TogetherCaption.Kind.Pause, "Папа"),
            notice = TogetherNotice(1, "Папа не может смотреть следующую серию"),
            link = app.antresol.ui.together.TogetherLink.Reconnecting,
        )
        show {
            TogetherCapsule(
                people = listOf(mama, dad),
                speaking = emptyList(),
                micOn = true,
                micDenied = false,
                offline = true,
                onMic = {},
                onReact = {},
                onLeave = {},
                modifier = Modifier.align(Alignment.TopCenter).padding(top = CAPSULE_TOP),
                onPicking = { reacting = it },
            )
            TogetherOverlay(view, controlsVisible = controls, onStartWithout = {}, reacting = reacting)
        }
        fun below(): Boolean {
            val capsule = compose.onNodeWithTag("together-capsule").getBoundsInRoot()
            val caption = compose.onNodeWithTag("together-caption").getBoundsInRoot()
            val notice = compose.onNodeWithTag("together-notice").getBoundsInRoot()
            return caption.top >= capsule.bottom && notice.top >= capsule.bottom
        }
        assertTrue("the capsule with «Нет связи» under it", below())
        shot("together-notes-under-capsule")

        // the reactions open as a row under the capsule: the notes go on under it
        compose.onNodeWithContentDescription(string(R.string.together_react)).performClick()
        compose.waitForIdle()
        assertTrue("under the capsule and its reactions", below())
        shot("together-notes-under-reactions")

        // the controls are hidden: the notes go back to the top
        controls = false
        compose.waitForIdle()
        val caption = compose.onNodeWithTag("together-caption").getBoundsInRoot()
        assertTrue("at the top: ${caption.top}", caption.top < 100.dp)
    }

    // The reactions stand in a column at the left edge (as on the web): the newest at the bottom, at most four, nothing replaces the faces.
    @Test
    fun reactionsStandInAColumnAtTheLeftEdge() {
        val view = TogetherView(
            members = listOf(mama, dad, kid),
            speaking = listOf(2L),
            reactions = (1..6).map { app.antresol.ui.together.FloatingReaction(it, REACTIONS[it % REACTIONS.size], "Папа") },
        )
        // the clock stands still half way through the reactions' two seconds, so the screenshot sees them
        compose.mainClock.autoAdvance = false
        show {
            TogetherCapsule(
                people = listOf(mama, dad, kid),
                speaking = listOf(2L),
                micOn = true,
                micDenied = false,
                onMic = {},
                onReact = {},
                onLeave = {},
                modifier = Modifier.align(Alignment.TopCenter).padding(top = CAPSULE_TOP),
            )
            // the player's own bar of controls, for the column to stand clear of
            Box(
                Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .height(100.dp)
                    .background(Color.Black.copy(alpha = 0.5f)),
            )
            TogetherOverlay(view, controlsVisible = true, onStartWithout = {})
        }
        compose.mainClock.advanceTimeBy(1_000)
        compose.onAllNodesWithTag("together-reaction").assertCountEquals(4)
        val column = compose.onNodeWithTag("together-reactions").getBoundsInRoot()
        assertTrue("at the left edge: ${column.left}", column.left < 24.dp)
        compose.onAllNodesWithTag("together-person").assertCountEquals(2)
        compose.onAllNodesWithTag("together-speaking").assertCountEquals(1)
        shot("together-reactions-left")
    }

    // «Лучше в наушниках» is shown with the notes, once (the model clears it).
    @Test
    fun theHeadphonesHintIsShown() {
        var view by mutableStateOf(TogetherView(members = listOf(mama), headphonesHint = true))
        show { TogetherOverlay(view, controlsVisible = false, onStartWithout = {}) }
        compose.onNodeWithText(string(R.string.together_headphones_hint)).assertIsDisplayed()
        view = view.copy(headphonesHint = false)
        compose.waitForIdle()
        compose.onAllNodesWithTag("together-headphones").assertCountEquals(0)
    }

    private fun shot(name: String) {
        compose.waitForIdle()
        val view = compose.activity.window.decorView
        val bitmap = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
        compose.runOnUiThread { view.draw(Canvas(bitmap)) }
        File(shots, "$name.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }
}
