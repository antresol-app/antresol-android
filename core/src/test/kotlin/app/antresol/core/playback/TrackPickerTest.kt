package app.antresol.core.playback

import app.antresol.core.api.AntresolClient
import app.antresol.core.model.AudioTrack
import app.antresol.core.model.PlaybackPrefs
import app.antresol.core.model.SeriesTracks
import app.antresol.core.model.SubTrack
import app.antresol.core.model.TrackChoice
import app.antresol.core.model.TrackPrefs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The same cases as the web's `trackPrefs.test.ts` and `trackPrefsUiLang.test.ts`. */
class TrackPickerTest {
    private fun a(index: Int, lang: String, title: String = "", def: Boolean = false) =
        AudioTrack(index = index, codec = "aac", lang = lang, title = title, isDefault = def)

    private fun s(index: Int, lang: String, title: String = "", forced: Boolean = false) =
        SubTrack(index = index, codec = "subrip", lang = lang, title = title, forced = forced, url = "/api/subs/1/$index.vtt")

    private fun prefs(
        langs: List<String> = listOf("ru", "en"),
        mode: String = "off",
        subs: List<String> = emptyList(),
        custom: Boolean = true,
    ) = PlaybackPrefs(audioLangs = langs, subMode = mode, subLangs = subs, custom = custom)

    private fun audio(tracks: List<AudioTrack>, series: TrackChoice? = null, prefs: PlaybackPrefs = prefs(), device: String? = null) =
        TrackPicker.audio(tracks, series, prefs, device)?.index

    private fun sub(
        subs: List<SubTrack>,
        playing: AudioTrack,
        prefs: PlaybackPrefs = prefs(),
        series: TrackChoice? = null,
        off: Boolean = false,
        device: String? = null,
        fallback: String = "",
    ) = TrackPicker.subtitle(subs, playing, series, off, prefs, device, fallback)?.index

    /** An English film with three Russian voice-overs, the original by default. */
    private val dubs = listOf(a(1, "eng", "Original", def = true), a(2, "rus", "Voice House"), a(3, "rus", "LineDub"), a(4, "rus", "Кубик в кубе"))

    @Test
    fun trackLangReadsTheTagElseTheTitle() {
        assertEquals("ru", TrackPicker.trackLang("rus", "Voice House"))
        assertEquals("en", TrackPicker.trackLang("English", ""))
        assertEquals("ru", TrackPicker.trackLang("und", "Кубик в кубе"))
        assertEquals("en", TrackPicker.trackLang("", "English 5.1"))
        assertEquals("", TrackPicker.trackLang("und", "Commentary"))
    }

    @Test
    fun sameTitleIgnoresCaseYoPunctuationAndAChannelSuffix() {
        assertTrue(TrackPicker.sameTitle("Кубик в кубе", "кубик в Кубе"))
        assertTrue(TrackPicker.sameTitle("Кубик в кубе", "MVO Кубик в Кубе (5.1)"))
        assertTrue(TrackPicker.sameTitle("LineDub", "Line Dub"))
        assertTrue(TrackPicker.sameTitle("Ёлки", "елки"))
        assertFalse(TrackPicker.sameTitle("LineDub", "Voice House"))
        assertFalse(TrackPicker.sameTitle("", ""))
    }

    @Test
    fun theSeriesVoiceByItsTitleWhereverTheNextFileListsIt() {
        val next = listOf(a(1, "eng", def = true), a(2, "rus", "Кубик в Кубе"), a(3, "rus", "LineDub"))
        assertEquals(2, audio(next, TrackChoice("rus", "Кубик в кубе")))
        // that voice is gone: the series' language
        val other = listOf(a(1, "eng", def = true), a(2, "rus", "Another Studio"))
        assertEquals(2, audio(other, TrackChoice("rus", "Кубик в кубе"), prefs(listOf("en"))))
    }

    @Test
    fun thenTheProfileLanguagesBestFirst() {
        assertEquals(2, audio(dubs))
        assertNull(audio(dubs, prefs = prefs(listOf("en", "ru")))) // the default already
    }

    @Test
    fun theFileDefaultWithinALanguageWinsAndStaysWhenNoneMatches() {
        assertNull(audio(listOf(a(1, "rus", "LineDub"), a(2, "rus", "Дубляж", def = true), a(3, "eng"))))
        assertEquals(2, audio(listOf(a(1, "eng", def = true), a(2, "rus", "LineDub"), a(3, "rus", "Дубляж"))))
        assertNull(audio(listOf(a(1, "jpn", def = true), a(2, "kor"))))
        assertNull(audio(emptyList()))
    }

    @Test
    fun withoutTheProfilesOwnDefaultsThisDevicesLastLanguageComesFirst() {
        val household = prefs(custom = false)
        assertNull(audio(dubs, prefs = household, device = "en"))
        assertEquals(2, audio(listOf(a(1, "rus", def = true), a(2, "eng")), prefs = household, device = "en"))
        assertNull(audio(listOf(a(1, "rus", def = true), a(2, "eng")), device = "en"))
    }

    @Test
    fun aCleanedVoiceIsAskedForWhenPreferredOrRemembered() {
        val tracks = listOf(
            a(1, "eng", def = true),
            a(2, "rus", "Studio"),
            AudioTrack(index = 2000, lang = "rus", title = "Studio", kind = "cleaned", cleanedFrom = 2, src = "c.mka"),
        )
        assertEquals(2000, audio(tracks, prefs = prefs().copy(preferCleaned = true)))
        assertEquals(2000, audio(tracks, TrackChoice("rus", "Studio", "cleaned")))
        assertEquals("c.mka", TrackPicker.audio(tracks, TrackChoice("rus", "Studio", "cleaned"), prefs())?.src)
        assertEquals(2, audio(tracks, TrackChoice("rus", "Studio")))
    }

    private val subs = listOf(
        s(3, "eng", "Forced", forced = true), s(4, "rus", "Forced", forced = true), s(5, "eng", "Full"), s(6, "rus", "Полные"), s(7, "rus", "SDH"),
    )
    private val ru = a(2, "rus", "Voice House")
    private val en = a(1, "eng", def = true)

    @Test
    fun offShowsOnlyTheForcedTrackOfTheAudioLanguage() {
        assertEquals(4, sub(subs, ru))
        assertEquals(3, sub(subs, en))
        assertNull(sub(listOf(s(5, "eng")), ru))
    }

    @Test
    fun foreignAndAlways() {
        val foreign = prefs(listOf("ru"), "foreign", listOf("ru", "en"))
        assertEquals(6, sub(subs, en, foreign))
        assertEquals(4, sub(subs, ru, foreign))
        assertEquals(5, sub(subs, ru, prefs(mode = "always", subs = listOf("en"))))
        assertEquals(6, sub(subs, ru, prefs(mode = "always")))
        assertEquals(3, sub(listOf(s(3, "eng", forced = true)), ru, prefs(mode = "always", subs = listOf("en"))))
    }

    @Test
    fun theSeriesChoiceComesFirst() {
        val p = prefs(mode = "always", subs = listOf("en"))
        assertEquals(7, sub(subs, ru, p, series = TrackChoice("rus", "SDH")))
        assertEquals(8, sub(listOf(s(5, "eng"), s(8, "rus", "Другие")), ru, p, series = TrackChoice("rus", "SDH")))
        assertEquals(4, sub(subs, ru, p, off = true))
    }

    @Test
    fun imageTracksAndTracksWithoutAUrlAreNeverPicked() {
        val image = s(9, "rus", "PGS").copy(burnIn = true, url = null)
        assertNull(sub(listOf(image), ru, prefs(mode = "always")))
    }

    @Test
    fun thisDevicesLastSubtitles() {
        val household = prefs(custom = false)
        assertEquals(5, sub(subs, ru, household, device = "en"))
        assertEquals(4, sub(subs, ru, household, device = ""))
    }

    @Test
    fun theDeviceSettingIsTheLastFallback() {
        assertEquals(5, sub(subs, ru, fallback = "en"))
        assertEquals(6, sub(subs, ru, prefs(mode = "always"), fallback = "en"))
        assertEquals(4, sub(subs, ru, off = true, fallback = "en"))
        assertEquals(4, sub(subs, ru, prefs(custom = false), device = "", fallback = "en"))
    }

    @Test
    fun anExactTitleWinsOverOneThatOnlyContainsIt() {
        val t = listOf(a(1, "eng", def = true), a(2, "rus", "Кубик в кубе (Director’s Cut)"), a(3, "rus", "Кубик в кубе"))
        assertEquals(3, audio(t, TrackChoice("rus", "Кубик в кубе")))
    }

    @Test
    fun codecOnlyTitlesNameNoVoice() {
        assertFalse(TrackPicker.sameTitle("AC3 5.1", "AC3 5.1"))
        assertFalse(TrackPicker.sameTitle("DTS", "DTS-HD MA"))
        assertFalse(TrackPicker.sameTitle("Stereo", "Stereo"))
        val t = listOf(a(1, "rus", "AC3 5.1", def = true), a(2, "eng", "Commentary"), a(3, "eng", "AC3 5.1"))
        assertEquals(2, audio(t, TrackChoice("eng", "AC3 5.1"))) // by language only: the first English one
    }

    @Test
    fun twoLetterWordsAreNoTagsAndUkrainianIsToldByItsLetters() {
        assertEquals("", TrackPicker.trackLang("und", "It"))
        assertEquals("", TrackPicker.trackLang("", "Be Kind Rewind"))
        assertEquals("", TrackPicker.trackLang("", "Hi-Fi"))
        assertEquals("uk", TrackPicker.trackLang("und", "Українська озвучка"))
        assertEquals("uk", TrackPicker.trackLang("und", "Їжак"))
        assertEquals("ru", TrackPicker.trackLang("und", "Кубик в кубе"))
    }

    @Test
    fun theHouseholdDefaultsFollowTheInterfaceLanguage() {
        val household = PlaybackPrefs(audioLangs = listOf("ru", "en"), subLangs = listOf("ru", "en"))
        assertEquals(listOf("en", "ru"), household.forInterface("en").audioLangs)
        assertEquals(listOf("en", "ru"), household.forInterface("en").subLangs)
        assertEquals(listOf("ru", "en"), household.copy(custom = true).forInterface("en").audioLangs)
        val other = PlaybackPrefs(audioLangs = listOf("en"))
        assertEquals(listOf("ru", "en"), other.forInterface("ru").audioLangs)
        assertTrue(other.forInterface("ru").subLangs.isEmpty())
    }

    // Episode 2 of a series whose viewer chose the original and its subtitles in episode 1.
    private val episode = listOf(
        a(1, "rus", "Многоголосый (Studio One) AC3 5.1 @ 384 kbps", def = true),
        a(2, "rus", "Многоголосый (Studio Two) AC3 5.1 @ 384 kbps"),
        a(3, "eng", "Оригинал AC3 5.1 @ 384 kbps"),
    )
    private val episodeSubs = listOf(s(4, "rus", "Полные"), s(5, "rus", "Форсированные", forced = true), s(6, "eng", "Full (SDH)"))
    private val original = TrackChoice("eng", "Оригинал AC3 5.1 @ 384 kbps")
    private val full = TrackChoice("eng", "Full (SDH)")

    private fun start(saved: TrackPrefs?, chosen: ChosenTracks, fallback: String = ""): Pair<Int?, Int?> {
        val voice = TrackPicker.startAudio(episode, saved, chosen, null)
        val playing = voice ?: episode.first()
        return voice?.index to TrackPicker.startSubtitle(episodeSubs, playing, saved, chosen, null, fallback)?.index
    }

    @Test
    fun theNextEpisodeStartsWithWhatWasChosen() {
        val saved = TrackPrefs(prefs(), SeriesTracks(audio = original, subtitle = full))
        assertEquals(3 to 6, start(saved, ChosenTracks()))
        // the server cannot be asked, or has not heard yet: the choice made in the player holds
        val chosen = ChosenTracks(original, SubtitleChoice.Track(full))
        assertEquals(3 to 6, start(null, chosen))
        assertEquals(3 to 6, start(TrackPrefs(prefs()), chosen))
        // turned off in this player, whatever the server still says
        assertEquals(3 to null, start(saved, ChosenTracks(original, SubtitleChoice.Off), fallback = "ru"))
    }

    @Test
    fun aServerWithoutTheCallPlaysAsBefore() {
        assertEquals(null to null, start(null, ChosenTracks()))
        // only the language of the device's settings, no forced track picked by the rules
        assertEquals(null to 6, start(null, ChosenTracks(), fallback = "en"))
    }

    @Test
    fun theServersAnswerIsRead() {
        val answer = AntresolClient.json.decodeFromString(
            TrackPrefs.serializer(),
            """{"prefs":{"audioLangs":["ru","en"],"subMode":"foreign","subLangs":[],"subSize":"l","subBackground":"solid","custom":true},
                "series":{"audio":{"lang":"rus","title":"LineDub"},"subtitle":null,"subtitlesOff":true},"offsets":{"9":-750}}""",
        )
        assertTrue(answer.prefs.custom)
        assertEquals("foreign", answer.prefs.subMode)
        assertEquals(SeriesTracks(TrackChoice("rus", "LineDub"), null, subtitlesOff = true), answer.series)
    }
}
