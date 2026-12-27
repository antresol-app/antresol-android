package app.antresol.ui.ways

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import app.antresol.core.model.RankedOffer
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class, qualifiers = "ru")
class OfferTextsTest {
    private val resources = ApplicationProvider.getApplicationContext<Application>().resources
    private val offer = RankedOffer(addonId = "alpha", way = "watch", ref = "r", label = "Source")

    private fun line(o: RankedOffer) = OfferTexts.line(resources, o)

    @Test
    fun thePictureAndTheVoiceWithUnknownPartsLeftOut() {
        assertEquals("4K HDR · Дубляж", line(offer.copy(resolution = 2160, hdr = true, dub = "dub")))
        assertEquals("4K Dolby Vision · Studio", line(offer.copy(resolution = 2160, hdr = true, dv = true, studio = "Studio")))
        assertEquals("1440p · Многоголосый", line(offer.copy(resolution = 1440, dub = "multi")))
        assertEquals("720p", line(offer.copy(resolution = 720)))
        assertEquals("Одноголосый", line(offer.copy(dub = "single")))
        assertEquals("", line(offer))
    }

    @Test
    fun theVoiceIsItsNameThenOriginalStudioKindLanguage() {
        val voice = { o: RankedOffer -> OfferTexts.voice(resources, o) }
        assertEquals("Name", voice(offer.copy(voice = "Name", original = true, studio = "S", dub = "dub", voiceLang = "en")))
        assertEquals("Оригинал", voice(offer.copy(original = true, studio = "S", dub = "dub")))
        assertEquals("S", voice(offer.copy(studio = "S", dub = "dub")))
        assertEquals("Дубляж", voice(offer.copy(dub = "dub", voiceLang = "en")))
    }

    @Test
    fun theHabitualVoiceThatIsNotThereStandsBeforeTheOneThatPlays() {
        val dubbed = offer.copy(resolution = 1080, dub = "dub")
        assertEquals("1080p · «Studio» пока нет · Дубляж", OfferTexts.line(resources, dubbed, "Studio"))
        assertEquals("«Studio» пока нет", OfferTexts.line(resources, null, "Studio"))
        assertEquals("", OfferTexts.line(resources, null))
    }

    @Test
    fun theButtonBesideASlowStartNamesTheVoiceItPlays() {
        assertEquals("Включить онлайн · Studio", OfferTexts.playOnline(resources, offer.copy(studio = "Studio")))
        assertEquals("Включить онлайн", OfferTexts.playOnline(resources, offer))
    }

    @Test
    fun theRowEndsWithTheSourceOrThatItHasToBePrepared() {
        assertEquals("Source", OfferTexts.source(resources, offer))
        assertEquals("нужно подготовить", OfferTexts.source(resources, offer.copy(start = "prepare")))
    }
}
