package app.antresol.tv.ui.music

import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.KeyEvent
import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.hasAnyDescendant
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.antresol.core.api.AntresolClient
import app.antresol.core.model.Kind
import app.antresol.tv.AntresolTvApp
import app.antresol.tv.AntresolTvTheme
import app.antresol.tv.ui.components.PillButton
import app.antresol.tv.ui.detail.DetailScreen
import app.antresol.tv.ui.detail.DetailViewModel
import app.antresol.ui.theme.AntresolColors
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowLooper

/**
 * The album and the songs page in Russian, whose button names are the longest, with the remote. Screenshots go to
 * `tv/build/screenshots/music-*.png`.
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [34], qualifiers = "ru-w960dp-h540dp-land-television-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class MusicPagesTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val server = MockWebServer()
    private val app get() = ApplicationProvider.getApplicationContext<AntresolTvApp>()
    private val songsAnswer = CountDownLatch(1)

    @Before
    fun setUp() {
        val tracks = (1..12).joinToString(",") { """{"id":$it,"title":"Песня $it","artist":"Артист","albumId":14,"album":"Альбом","trackNo":$it,"durationMs":200000}""" }
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val body = when (request.path.orEmpty().substringBefore('?')) {
                    "/api/music/albums/14" -> """{"card":{"id":14,"kind":"album","title":"Альбом","subtitle":"Артист"},"artist":{"id":13,"name":"Артист"},"trackCount":12,"tracks":[$tracks],"starred":true}"""
                    "/api/music/playlists" -> """{"items":[]}"""
                    "/api/music/songs" -> {
                        songsAnswer.await(10, TimeUnit.SECONDS)
                        """{"items":[$tracks],"total":12}"""
                    }
                    else -> return MockResponse().setResponseCode(404)
                }
                return MockResponse().setHeader("Content-Type", "application/json").setBody(body)
            }
        }
        server.start()
    }

    @After
    fun tearDown() {
        songsAnswer.countDown()
        server.shutdown()
    }

    private fun show(content: @Composable () -> Unit) = compose.setContent {
        AntresolTvTheme { Box(Modifier.fillMaxSize().background(AntresolColors.Background)) { content() } }
    }

    private fun album() {
        val viewModel = DetailViewModel(AntresolClient(server.url("/").toString()), app.audio, Kind.ALBUM, 14, app.pendingWrites)
        show {
            DetailScreen(viewModel, app.audio, {}, { _, _, _ -> }, {}, { _, _ -> }, { _, _ -> }, {}, { true }, {}, {})
        }
        waitFor(hasTestTag("album-add-to-playlist"))
    }

    @Test
    fun theButtonsOfAnAlbumAreWholeAndSayWhatMusicIsFor() {
        album()
        shot("music-album")
        val buttons = compose.onAllNodes(hasClickAction() and (hasText("Слушать") or hasText("Перемешать") or hasText("В избранном") or hasText("Добавить в плейлист")))
            .fetchSemanticsNodes()
        assertEquals(4, buttons.size)
        for (button in buttons) {
            assertTrue("cut: ${button.boundsInRoot}", button.boundsInRoot.right <= compose.activity.window.decorView.width * 912f / 960f + 1f)
            assertTrue("a label is cut", layouts(button).none { it.didOverflowWidth || it.isLineEllipsized(0) })
        }
        assertTrue("music is not watched", compose.onAllNodes(hasText("Смотреть"), useUnmergedTree = true).fetchSemanticsNodes().isEmpty())
        // The remote walks them all, whatever line they are on.
        waitFor(isFocused() and hasAnyDescendant(hasText("Слушать")))
        for (label in listOf("Перемешать", "В избранном")) {
            key(KeyEvent.KEYCODE_DPAD_RIGHT)
            waitFor(isFocused() and hasAnyDescendant(hasText(label)))
        }
        repeat(2) { if (!focusedIs(hasTestTag("album-add-to-playlist"))) key(if (it == 0) KeyEvent.KEYCODE_DPAD_RIGHT else KeyEvent.KEYCODE_DPAD_DOWN) }
        waitFor(isFocused() and hasTestTag("album-add-to-playlist"))
    }

    @Test
    fun theNameOfANewPlaylistKeepsTheFocusFromThePageBehindIt() {
        album()
        compose.onNodeWithTag("album-add-to-playlist").performSemanticsAction(SemanticsActions.OnClick)
        waitFor(isFocused() and hasAnyDescendant(hasText("Новый плейлист")))
        key(KeyEvent.KEYCODE_DPAD_CENTER)
        waitFor(hasText("Название плейлиста"))
        shot("music-new-playlist")
        waitFor(isFocused() and hasSetTextAction())
        assertEquals("the field ends at the margin", 912f, compose.onNode(isFocused()).getBoundsInRoot().right.value, 0.5f)
        compose.onNode(isFocused()).performTextInput("Road")
        key(KeyEvent.KEYCODE_DPAD_DOWN)
        val submit = isFocused() and hasAnyDescendant(hasText("Создать"))
        waitFor(submit)
        for (code in listOf(KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.KEYCODE_DPAD_RIGHT)) {
            key(code)
            val focused = compose.onNode(isFocused()).getBoundsInRoot()
            assertTrue("focus left the panel for $focused", focused.left > 512.dp)
        }
        key(KeyEvent.KEYCODE_BACK)
        waitFor(isFocused() and hasTestTag("album-add-to-playlist"))
    }

    /** The songs arrive after the viewer went up to the navigation: focus stays there, else it goes to the first one. */
    @Test
    fun lateSongsDoNotTakeTheFocusFromTheNavigation() = songs(mayTakeFocus = false)

    @Test
    fun theFirstSongTakesTheFocusOnThePage() = songs(mayTakeFocus = true)

    private fun songs(mayTakeFocus: Boolean) {
        val viewModel = SongsViewModel(AntresolClient(server.url("/").toString()), app.audio, app.appScope)
        show {
            val tab = remember { FocusRequester() }
            LaunchedEffect(Unit) { tab.requestFocus() }
            Column {
                PillButton("Tab", onClick = {}, modifier = Modifier.focusRequester(tab))
                SongsScreen(viewModel, app.audio, onNowPlaying = {}, onScrolledToTop = {}, canTakeFocus = { mayTakeFocus })
            }
        }
        compose.waitForIdle()
        songsAnswer.countDown()
        waitFor(hasText("Песня 1"))
        settle()
        assertTrue(focusedIs(if (mayTakeFocus) hasText("Песня 1") else hasText("Tab")))
        assertTrue("a song is listened to", compose.onAllNodes(hasText("Слушать"), useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty())
    }

    private fun focusedIs(matcher: SemanticsMatcher) =
        compose.onAllNodes(isFocused() and (matcher or hasAnyDescendant(matcher)), useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()

    private fun layouts(node: SemanticsNode): List<TextLayoutResult> = buildList { node.config[SemanticsActions.GetTextLayoutResult].action?.invoke(this) }

    private fun settle() {
        repeat(20) {
            Thread.sleep(20)
            ShadowLooper.idleMainLooper(50, TimeUnit.MILLISECONDS)
            compose.waitForIdle()
        }
    }

    private fun key(code: Int) {
        compose.runOnUiThread {
            compose.activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, code))
            compose.activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, code))
        }
        settle()
    }

    private fun waitFor(matcher: SemanticsMatcher) = compose.waitUntil(15_000) {
        Thread.sleep(10)
        ShadowLooper.idleMainLooper(50, TimeUnit.MILLISECONDS)
        compose.onAllNodes(matcher, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()
    }

    private fun shot(name: String) {
        settle()
        val view = compose.activity.window.decorView
        val bitmap = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
        compose.runOnUiThread { view.draw(Canvas(bitmap)) }
        File("build/screenshots").apply { mkdirs() }.resolve("$name.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }
}
