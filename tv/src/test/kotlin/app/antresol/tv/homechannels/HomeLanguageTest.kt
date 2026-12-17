package app.antresol.tv.homechannels

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The tiles carry the server's titles in the language the app asked for; a new language needs a new run. */
class HomeLanguageTest {
    @Test
    fun aNewLanguageMakesTheTilesStale() {
        assertTrue(HomeChannels.languageChanged("ru", "en"))
        assertTrue(HomeChannels.languageChanged("en", "ru"))
    }

    @Test
    fun theSameLanguageOrNothingMadeYetIsNoChange() {
        assertFalse(HomeChannels.languageChanged("en", "en"))
        assertFalse(HomeChannels.languageChanged(null, "en"))
    }
}
