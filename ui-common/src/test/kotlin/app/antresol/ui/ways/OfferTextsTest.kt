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

    @Test
    fun thePictureWithUnknownPartsLeftOut() {
        assertEquals("4K HDR", OfferTexts.quality(offer.copy(resolution = 2160, hdr = true)))
        assertEquals("4K Dolby Vision", OfferTexts.quality(offer.copy(resolution = 2160, hdr = true, dv = true)))
        assertEquals("720p", OfferTexts.quality(offer.copy(resolution = 720)))
        assertEquals("", OfferTexts.quality(offer))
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
