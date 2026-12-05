package app.antresol.tv.ui.search

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.pm.ResolveInfo
import android.speech.RecognizerIntent
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/**
 * The parts of voice search that need no screen: what the recognizer is asked, which of its answers is a phrase,
 * and whether the TV has a recognizer at all (the microphone button is shown only if it has).
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [34])
class VoiceSearchTest {
    private val context: Context get() = ApplicationProvider.getApplicationContext()

    private fun answer(vararg phrases: String) =
        Intent().putStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS, arrayListOf(*phrases))

    @Test
    fun theRecognizerIsAskedForOneFreeFormPhraseInTheProfilesLanguage() {
        val intent = VoiceSearch.intent("ru-RU", "Назовите фильм")
        assertEquals(RecognizerIntent.ACTION_RECOGNIZE_SPEECH, intent.action)
        assertEquals(RecognizerIntent.LANGUAGE_MODEL_FREE_FORM, intent.getStringExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL))
        assertEquals("ru-RU", intent.getStringExtra(RecognizerIntent.EXTRA_LANGUAGE))
        assertEquals(1, intent.getIntExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 0))
        assertEquals("Назовите фильм", intent.getStringExtra(RecognizerIntent.EXTRA_PROMPT))
    }

    @Test
    fun theFirstPhraseHeardIsTheQueryTrimmed() {
        assertEquals("far away", VoiceSearch.spoken(Activity.RESULT_OK, answer("  far away ", "far a way")))
        assertEquals("far", VoiceSearch.spoken(Activity.RESULT_OK, answer(" ", "far")))
    }

    @Test
    fun aCancelNothingHeardOrABlankIsNoQuery() {
        assertNull("cancelled", VoiceSearch.spoken(Activity.RESULT_CANCELED, answer("far")))
        assertNull("no data", VoiceSearch.spoken(Activity.RESULT_OK, null))
        assertNull("no results", VoiceSearch.spoken(Activity.RESULT_OK, Intent()))
        assertNull("none", VoiceSearch.spoken(Activity.RESULT_OK, answer()))
        assertNull("blank", VoiceSearch.spoken(Activity.RESULT_OK, answer("", "  ")))
    }

    /** The system's recognizer hears the voice: the app never asks for the microphone (and Play's forms stay as they are). */
    @Test
    fun theAppAsksForNoMicrophonePermission() {
        val info = context.packageManager.getPackageInfo(context.packageName, android.content.pm.PackageManager.GET_PERMISSIONS)
        val asked = info.requestedPermissions.orEmpty().toList()
        assertTrue("the permissions asked: $asked", asked.isNotEmpty() && "android.permission.RECORD_AUDIO" !in asked)
    }

    @Test
    fun theButtonNeedsAnAppThatAnswersTheRecognizersAction() {
        assertFalse("a TV without Google's has no recognizer", VoiceSearch.available(context))
        val recognizer = ResolveInfo().apply {
            activityInfo = ActivityInfo().apply {
                packageName = "com.example.recognizer"
                name = "com.example.recognizer.Listen"
            }
        }
        shadowOf(context.packageManager).addResolveInfoForIntent(Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH), recognizer)
        assertTrue(VoiceSearch.available(context))
    }
}
