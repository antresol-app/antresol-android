package app.antresol.tv

import android.app.Activity
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.pm.ResolveInfo
import android.graphics.Bitmap
import android.graphics.Canvas
import android.speech.RecognizerIntent
import android.view.KeyEvent
import androidx.activity.ComponentActivity
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.text.TextRange
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.antresol.core.model.Profile
import app.antresol.core.session.AuthState
import app.antresol.fixtures.FakeServer
import app.antresol.tv.ui.shell.MainShell
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowLooper
import java.io.File
import java.util.concurrent.TimeUnit

/**
 * Voice search on the TV's Search page against [FakeServer], with D-pad key events and a recognizer Robolectric
 * answers for: the microphone button beside the field only where the TV has a recognizer, a Right at the end of the
 * text reaching it, and what the recognizer heard searching as if typed. Screenshots go to `tv/build/screenshots/voice-*.png`.
 */
abstract class TvVoiceSearchBase {
    @get:org.junit.Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val fake = FakeServer()
    private val app get() = ApplicationProvider.getApplicationContext<AntresolTvApp>()
    private val shots = File("build/screenshots").apply { mkdirs() }

    protected abstract val lang: String
    private val label get() = if (lang == "ru") "Голосовой поиск" else "Voice search"
    private val voiceButton get() = hasContentDescription(label)

    /** Search opened, with the field focused. [recognizer]: whether the TV has an app that answers the recognizer. */
    private fun start(recognizer: Boolean) {
        if (recognizer) {
            val info = ResolveInfo().apply {
                activityInfo = ActivityInfo().apply {
                    packageName = "com.example.recognizer"
                    name = "com.example.recognizer.Listen"
                }
            }
            shadowOf(app.packageManager).addResolveInfoForIntent(Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH), info)
        }
        fake.start()
        val session = app.session
        runBlocking {
            session.restore()
            if (session.state.value !is AuthState.NoServer) session.changeServer()
            session.connect(fake.baseUrl)
            session.signIn(Profile(1, "Alex", "grad-3"), null)
        }
        coil.Coil.setImageLoader(app.newImageLoader().newBuilder().crossfade(false).build())
        compose.setContent {
            val state by session.state.collectAsState()
            (state as? AuthState.SignedIn)?.let { AntresolTvTheme { MainShell(session, it) } }
        }
        waitFor(hasText("The Test Show") and SemanticsMatcher.keyIsDefined(SemanticsProperties.Text))
        waitFor(isFocused())
        key(KeyEvent.KEYCODE_DPAD_UP) // the nav, on Home
        key(KeyEvent.KEYCODE_DPAD_LEFT) // the search pill
        runFor(900)
        key(KeyEvent.KEYCODE_DPAD_DOWN) // into the page: the field
        waitFor(hasSetTextAction())
        waitFor(isFocused() and hasSetTextAction())
    }

    @After
    fun tearDown() {
        fake.shutdown()
    }

    private fun cursor() = compose.onNode(hasSetTextAction(), useUnmergedTree = true).fetchSemanticsNode().config[SemanticsProperties.TextSelectionRange]

    private fun exists(matcher: SemanticsMatcher) = compose.onAllNodes(matcher, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()

    @Test
    fun withoutARecognizerThereIsNoMicrophoneButton() {
        start(recognizer = false)
        settle()
        shot("voice-none-$lang")
        assertTrue(!exists(voiceButton))
        // Right at the end of the text has nowhere to go: the field keeps focus and the search still works.
        compose.onNode(hasSetTextAction()).performTextInput("far")
        key(KeyEvent.KEYCODE_DPAD_RIGHT)
        assertTrue(exists(isFocused() and hasSetTextAction()))
        waitUntil { fake.requests.any { it.startsWith("GET /api/search?q=far") } }
    }

    @Test
    fun theButtonStandsBesideTheFieldAsTallAsItAndRightAtTheEndOfTheTextReachesIt() {
        start(recognizer = true)
        waitFor(voiceButton)
        settle()
        shot("voice-rest-$lang")
        val field = compose.onNode(hasSetTextAction(), useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
        val button = compose.onNode(voiceButton, useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
        assertTrue("the button is right of the field: $field, $button", button.left >= field.right)
        assertEquals("as tall as the field: $field, $button", field.height, button.height, 1f)
        assertEquals("level with the field: $field, $button", field.center.y, button.center.y, 1f)

        compose.onNode(hasSetTextAction()).performTextInput("far")
        assertEquals("the cursor is at the end of what was typed", TextRange(3), cursor())
        key(KeyEvent.KEYCODE_DPAD_LEFT) // the cursor steps back in the text: still the field
        assertTrue(exists(isFocused() and hasSetTextAction()))
        assertEquals("Left moved the cursor", TextRange(2), cursor())
        key(KeyEvent.KEYCODE_DPAD_RIGHT) // and forward again to the end: still the field
        assertTrue("Right moved the cursor, not the focus (focus: ${compose.onAllNodes(isFocused(), useUnmergedTree = true).fetchSemanticsNodes().map { it.config }})", exists(isFocused() and hasSetTextAction()))
        assertEquals("Right moved the cursor to the end", TextRange(3), cursor())
        key(KeyEvent.KEYCODE_DPAD_RIGHT) // the end of the text: the button
        waitFor(isFocused() and voiceButton)
        shot("voice-focused-$lang")
        key(KeyEvent.KEYCODE_DPAD_LEFT) // and back
        waitFor(isFocused() and hasSetTextAction())
    }

    @Test
    fun aPhraseTheRecognizerHeardSearchesAsIfTypedAndFocusIsBackOnTheButton() {
        start(recognizer = true)
        waitFor(voiceButton)
        key(KeyEvent.KEYCODE_DPAD_RIGHT) // an empty field: Right is at the end already
        waitFor(isFocused() and voiceButton)
        key(KeyEvent.KEYCODE_DPAD_CENTER)

        val request = shadowOf(compose.activity).nextStartedActivityForResult
        assertNotNull("OK on the button opens the recognizer", request)
        val asked = request.intent
        assertEquals(RecognizerIntent.ACTION_RECOGNIZE_SPEECH, asked.action)
        assertEquals(RecognizerIntent.LANGUAGE_MODEL_FREE_FORM, asked.getStringExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL))
        // The language of the interface, not the TV's other settings: what the process default (the profile's) says.
        val language = asked.getStringExtra(RecognizerIntent.EXTRA_LANGUAGE)
        assertEquals(compose.activity.resources.configuration.locales[0].toLanguageTag(), language)
        assertTrue("the language is $lang: $language", language!!.startsWith(lang))
        assertEquals(1, asked.getIntExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 0))
        assertEquals(if (lang == "ru") "Назовите фильм, сериал или исполнителя" else "Say a movie, show or artist", asked.getStringExtra(RecognizerIntent.EXTRA_PROMPT))

        // Focus leaves for the recognizer and the TV sends the app back to where it was.
        val heard = Intent().putStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS, arrayListOf(" far ", "fur"))
        compose.runOnUiThread { shadowOf(compose.activity).receiveResult(asked, Activity.RESULT_OK, heard) }
        compose.waitForIdle()
        waitUntil { fake.requests.any { it.startsWith("GET /api/search?q=far") } }
        waitFor(hasText("far") and hasSetTextAction())
        waitFor(isFocused() and voiceButton)
        settle()
        shot("voice-heard-$lang")
    }

    @Test
    fun aCancelledOrBlankRecognizerLeavesTheQueryAndFocusIsBackOnTheButton() {
        start(recognizer = true)
        waitFor(voiceButton)
        key(KeyEvent.KEYCODE_DPAD_RIGHT)
        waitFor(isFocused() and voiceButton)

        key(KeyEvent.KEYCODE_DPAD_CENTER)
        val cancelled = shadowOf(compose.activity).nextStartedActivityForResult.intent
        compose.runOnUiThread { shadowOf(compose.activity).receiveResult(cancelled, Activity.RESULT_CANCELED, null) }
        compose.waitForIdle()
        waitFor(isFocused() and voiceButton)

        key(KeyEvent.KEYCODE_DPAD_CENTER)
        val blank = shadowOf(compose.activity).nextStartedActivityForResult.intent
        val heard = Intent().putStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS, arrayListOf("  "))
        compose.runOnUiThread { shadowOf(compose.activity).receiveResult(blank, Activity.RESULT_OK, heard) }
        compose.waitForIdle()
        waitFor(isFocused() and voiceButton)
        settle()
        assertTrue("nothing was searched: ${fake.requests}", fake.requests.none { it.startsWith("GET /api/search") })
        assertTrue("the empty page is still there", exists(hasText("Find movies, shows and music", substring = true)) || exists(hasText("Ищите фильмы", substring = true)))
    }

    // region Helpers

    private fun runFor(ms: Long) {
        var left = ms
        while (left > 0) {
            Thread.sleep(8)
            ShadowLooper.idleMainLooper()
            compose.mainClock.advanceTimeBy(16)
            left -= 16
        }
        ShadowLooper.idleMainLooper()
    }

    private fun press(code: Int) {
        compose.runOnUiThread {
            compose.activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, code))
            compose.activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, code))
        }
    }

    private fun key(code: Int) {
        press(code)
        compose.waitForIdle()
        Thread.sleep(150)
        ShadowLooper.idleMainLooper(50, TimeUnit.MILLISECONDS)
        compose.waitForIdle()
    }

    private fun settle() {
        repeat(20) {
            Thread.sleep(50)
            ShadowLooper.idleMainLooper(50, TimeUnit.MILLISECONDS)
            compose.mainClock.advanceTimeBy(50)
        }
        compose.waitForIdle()
    }

    /** Waits for [condition] on something the app does off the main thread, on the rule's own loop (it moves the test clock). */
    private fun waitUntil(timeoutMs: Long = 15_000, condition: () -> Boolean) {
        try {
            compose.waitUntil(timeoutMs) {
                Thread.sleep(10)
                ShadowLooper.idleMainLooper(50, TimeUnit.MILLISECONDS)
                if (!compose.mainClock.autoAdvance) compose.mainClock.advanceTimeBy(16)
                condition()
            }
        } catch (e: Throwable) {
            shot("voice-failure-$lang")
            throw IllegalStateException("${e.message}; requests ${fake.requests.takeLast(12)}", e)
        }
    }

    private fun waitFor(matcher: SemanticsMatcher, timeoutMs: Long = 10_000) = waitUntil(timeoutMs) { exists(matcher) }

    private fun shot(name: String) {
        if (compose.mainClock.autoAdvance) compose.waitForIdle()
        val view = compose.activity.window.decorView
        val bitmap = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
        compose.runOnUiThread { view.draw(Canvas(bitmap)) }
        File(shots, "$name.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    // endregion
}

@RunWith(AndroidJUnit4::class)
@Config(sdk = [34], qualifiers = "en-w960dp-h540dp-land-television-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class TvVoiceSearchEnUiTest : TvVoiceSearchBase() {
    override val lang = "en"
}

@RunWith(AndroidJUnit4::class)
@Config(sdk = [34], qualifiers = "ru-w960dp-h540dp-land-television-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class TvVoiceSearchRuUiTest : TvVoiceSearchBase() {
    override val lang = "ru"
}
