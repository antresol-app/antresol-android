package app.antresol.core.reading

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class ReaderPrefsTest {
    @Test
    fun theSettingsComeBackAsTheyWereStored() {
        val prefs = ReaderPrefs(1.3, ReaderTheme.CALM, ReaderFont.SERIF, ReaderMargin.WIDE, ReaderSpacing.LOOSE, oneColumn = true, bold = true, justify = false)
        assertEquals(prefs, ReaderPrefs.parse(prefs.toJson().toString()))
    }

    @Test
    fun nothingStoredOrSomethingDamagedIsTheDefault() {
        for (text in listOf(null, "", "nonsense", "[]", """{"theme":"night","font":"iowan","fontScale":"big"}""")) {
            assertEquals(text, ReaderPrefs(), ReaderPrefs.parse(text))
        }
        assertEquals(2.0, ReaderPrefs.parse("""{"fontScale":9}""").fontScale, 0.0)
    }

    @Test
    fun theSizeStaysInThePagesRange() {
        var prefs = ReaderPrefs()
        repeat(30) { prefs = prefs.scaled(1) }
        assertEquals(2.0, prefs.fontScale, 0.0)
        assertFalse(prefs.canGrow)
        repeat(30) { prefs = prefs.scaled(-1) }
        assertEquals(0.8, prefs.fontScale, 0.0)
        assertFalse(prefs.canShrink)
        assertEquals(0.9, prefs.scaled(1).fontScale, 0.0)
    }

    @Test
    fun inTheDarkTheLightOriginalAndBoldDrawAsNight() {
        assertEquals(ReaderTheme.NIGHT, ReaderPrefs().rendered(dark = true).theme)
        assertEquals(ReaderPrefs(theme = ReaderTheme.NIGHT, bold = true), ReaderPrefs(theme = ReaderTheme.BOLD).rendered(dark = true))
        assertEquals(ReaderTheme.PAPER, ReaderPrefs(theme = ReaderTheme.PAPER).rendered(dark = true).theme)
        assertEquals(ReaderTheme.ORIGINAL, ReaderPrefs().rendered(dark = false).theme)
    }
}
