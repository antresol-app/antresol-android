package app.antresol.tv.ui.search

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.speech.RecognizerIntent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import app.antresol.tv.R

/**
 * Voice search through the system's speech recognizer (`RECOGNIZE_SPEECH`): it hears the voice and gives the app the
 * words, so the app needs no microphone permission and shows no recognizer of its own.
 */
internal object VoiceSearch {
    private const val ACTION = RecognizerIntent.ACTION_RECOGNIZE_SPEECH

    /** What the app asks the recognizer: one free-form phrase in [language] (a language tag), under [prompt]. */
    fun intent(language: String, prompt: String): Intent =
        Intent(ACTION)
            .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            .putExtra(RecognizerIntent.EXTRA_LANGUAGE, language)
            .putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
            .putExtra(RecognizerIntent.EXTRA_PROMPT, prompt)

    /** Whether the TV has an app that answers the recognizer's action (a box without Google's has none). */
    @Suppress("DEPRECATION")
    fun available(context: Context): Boolean {
        val probe = Intent(ACTION)
        val packages = context.packageManager
        return if (Build.VERSION.SDK_INT >= 33) {
            packages.queryIntentActivities(probe, PackageManager.ResolveInfoFlags.of(0)).isNotEmpty()
        } else {
            packages.queryIntentActivities(probe, 0).isNotEmpty()
        }
    }

    /** The phrase the recognizer heard (its first, trimmed), or null for a cancel, no result or only blanks. */
    fun spoken(resultCode: Int, data: Intent?): String? {
        if (resultCode != Activity.RESULT_OK) return null
        return data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)
            ?.firstNotNullOfOrNull { it.trim().ifEmpty { null } }
    }
}

/**
 * The microphone button's action: opens the recognizer in the profile's interface language and hands the phrase it
 * heard to [onSpoken]; [onReturned] runs when the recognizer is back, with a phrase or without (a cancel). Null while
 * the TV has no recognizer, so the button is not shown.
 */
@Composable
internal fun rememberVoiceSearch(onSpoken: (String) -> Unit, onReturned: () -> Unit): (() -> Unit)? {
    val context = LocalContext.current
    val available = remember(context) { VoiceSearch.available(context) }
    val spoken by rememberUpdatedState(onSpoken)
    val returned by rememberUpdatedState(onReturned)
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        VoiceSearch.spoken(result.resultCode, result.data)?.let(spoken)
        returned()
    }
    val prompt = stringResource(R.string.search_voice_prompt)
    if (!available) return null
    return {
        try {
            // The language of the interface (the activity's resources are the profile's), not the TV's own.
            launcher.launch(VoiceSearch.intent(context.resources.configuration.locales[0].toLanguageTag(), prompt))
        } catch (_: ActivityNotFoundException) {
            // The recognizer went away since the check: the button does nothing rather than crash.
        }
    }
}
