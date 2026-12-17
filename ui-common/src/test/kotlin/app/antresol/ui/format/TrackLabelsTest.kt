package app.antresol.ui.format

import android.content.res.Configuration
import android.content.res.Resources
import androidx.test.core.app.ApplicationProvider
import app.antresol.core.model.AudioTrack
import app.antresol.core.model.SubTrack
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Track names are in the interface language; a file title that only names the language is not shown as the file wrote it. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class TrackLabelsTest {
    private fun resources(language: String): Resources {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        val config = Configuration(context.resources.configuration).apply { setLocale(Locale(language)) }
        return context.createConfigurationContext(config).resources
    }

    private fun sub(lang: String, title: String = "", forced: Boolean = false) = SubTrack(index = 3, lang = lang, title = title, forced = forced)

    @Test
    fun aSubtitleTitledWithItsLanguageIsNamedInTheInterfaceLanguage() {
        val en = resources("en")
        assertEquals("Russian", TrackLabels.subtitle(en, sub("ru", "Русский"), Locale.ENGLISH))
        assertEquals("Russian", TrackLabels.subtitle(en, sub("ru", "Russian"), Locale.ENGLISH))
        assertEquals("Russian", TrackLabels.subtitle(en, sub("rus", "rus"), Locale.ENGLISH))
        assertEquals("Russian", TrackLabels.subtitle(en, sub("ru"), Locale.ENGLISH))
        assertEquals("Russian (Forced)", TrackLabels.subtitle(en, sub("ru", "Русский", forced = true), Locale.ENGLISH))
        val ru = resources("ru")
        assertEquals("Русский", TrackLabels.subtitle(ru, sub("ru", "Russian"), Locale("ru")))
        assertEquals("Английский", TrackLabels.subtitle(ru, sub("en", "English"), Locale("ru")))
    }

    @Test
    fun aTitleThatSaysMoreIsKept() {
        assertEquals("Full dialogue", TrackLabels.subtitle(resources("en"), sub("en", "Full dialogue"), Locale.ENGLISH))
        assertEquals("Signs", TrackLabels.subtitle(resources("en"), sub("", "Signs"), Locale.ENGLISH))
    }

    @Test
    fun anAudioTitleOfTheLanguageAloneIsNamedInTheInterfaceLanguage() {
        val en = resources("en")
        fun audio(title: String) = AudioTrack(index = 1, lang = "ru", title = title)
        assertEquals("Russian", TrackLabels.audio(en, audio("Русский"), Locale.ENGLISH))
        assertEquals("Russian — LostFilm", TrackLabels.audio(en, audio("LostFilm"), Locale.ENGLISH))
    }
}
