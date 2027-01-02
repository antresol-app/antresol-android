package app.antresol.core.playback

import app.antresol.core.model.AudioTrack
import app.antresol.core.model.PlaybackPrefs
import app.antresol.core.model.SubTrack
import app.antresol.core.model.TrackChoice
import app.antresol.core.model.TrackPrefs

/** The subtitles a viewer picked by hand: a track, or none. */
sealed interface SubtitleChoice {
    data object Off : SubtitleChoice
    data class Track(val track: TrackChoice) : SubtitleChoice
}

/** What was picked by hand in the videos of one title: it goes to the next episode and outranks what the server keeps. */
data class ChosenTracks(val audio: TrackChoice? = null, val subtitle: SubtitleChoice? = null)

/** The household's defaults (not the profile's own) put the interface's [language] first: what one reads, one watches in. */
fun PlaybackPrefs.forInterface(language: String): PlaybackPrefs {
    if (custom) return this
    fun first(langs: List<String>) = listOf(language) + langs.filter { it.substringBefore('-') != language }
    return copy(audioLangs = first(audioLangs), subLangs = if (subLangs.isEmpty()) subLangs else first(subLangs))
}

/**
 * Which audio and subtitle track a file starts with (the web's `trackPrefs.ts`, the same rules): what the profile chose in
 * this series (a voice-over by its title), this device's last choice (only while the profile keeps the household's
 * defaults), the profile's languages, and the file's own default.
 */
object TrackPicker {
    /** Language tags and names in tracks → the canonical code. */
    private val ALIASES: Map<String, String> = listOf(
        "ru" to "ru rus russian русский",
        "en" to "en eng english английский",
        "uk" to "uk ukr ukrainian украинский",
        "de" to "de ger deu german",
        "fr" to "fr fre fra french",
        "es" to "es spa spanish",
        "it" to "it ita italian",
        "ja" to "ja jpn japanese",
        "zh" to "zh chi zho chinese",
        "ko" to "ko kor korean",
        "pl" to "pl pol",
        "pt" to "pt por",
        "tr" to "tr tur",
        "be" to "be bel",
        "kk" to "kk kaz",
        "he" to "he heb",
        "ar" to "ar ara",
        "sv" to "sv swe",
        "fi" to "fi fin",
        "nl" to "nl dut nld",
        "cs" to "cs cze ces",
        "hi" to "hi hin",
    ).flatMap { (code, tags) -> tags.split(' ').map { it to code } }.toMap()

    /** Words that say what a track is technically, not whose voice it is. */
    private val GENERIC = (
        "ac3 eac3 dts hd ma truehd atmos aac flac mp3 opus pcm lpcm dd ddp dolby digital " +
            "plus stereo mono surround ch x kbps kbit khz bit audio track default original orig"
        ).split(' ').toSet()

    private val NOT_LETTERS = Regex("[^\\p{L}]+")
    private val NOT_WORD = Regex("[^\\p{L}\\p{N}]+")

    /** Letters only Ukrainian has among the Cyrillic ones. */
    private val UKRAINIAN = Regex("[\u0456\u0457\u0454\u0491]")

    /** The canonical code of a tag or name ("rus", "Russian" → "ru"); "" unknown. */
    fun langCode(tag: String): String = ALIASES[tag.trim().lowercase()].orEmpty()

    /** A language as this device remembers it: its code, else the tag itself. */
    fun langKey(tag: String): String = langCode(tag).ifEmpty { tag.trim().lowercase() }

    /**
     * The track's language: its tag, else a language named in its title (a word of 3+ letters: «it», «be», «he» are words,
     * not tags), else the script of a Cyrillic title (Ukrainian by its own letters, else Russian); "" unknown.
     */
    fun trackLang(lang: String, title: String): String {
        val code = langCode(lang)
        if (code.isNotEmpty()) return code
        val lower = title.lowercase()
        lower.split(NOT_LETTERS).forEach { word ->
            if (word.length >= 3) langCode(word).takeIf { it.isNotEmpty() }?.let { return it }
        }
        if (lower.none { it in '\u0400'..'\u04FF' }) return ""
        return if (UKRAINIAN.containsMatchIn(lower)) "uk" else "ru"
    }

    private fun langOf(t: AudioTrack) = trackLang(t.lang, t.title)
    private fun langOf(s: SubTrack) = trackLang(s.lang, s.title)

    private fun norm(s: String) = s.lowercase().replace('\u0451', '\u0435').replace(NOT_WORD, "")

    /** A title of codec and channel words only («AC3 5.1», «DTS», «Stereo»): it names no voice. */
    fun genericTitle(title: String): Boolean =
        title.lowercase().split(NOT_WORD).filter { it.isNotEmpty() }.all { word -> word in GENERIC || word.all(Char::isDigit) }

    /** Two track titles name the same voice: equal but for case, ё and punctuation, or one inside the other; never a codec-only title. */
    fun sameTitle(x: String, y: String): Boolean {
        if (genericTitle(x) || genericTitle(y)) return false
        val a = norm(x)
        val b = norm(y)
        if (a == b) return true
        val (short, long) = if (a.length < b.length) a to b else b to a
        return short.length >= 4 && short in long
    }

    /** Languages agree unless both are known and differ. */
    private fun agree(x: String, y: String) = x.isEmpty() || y.isEmpty() || x == y

    /** The track whose title names the same voice as [wanted] (an exact match before one inside another), in an agreeing language. */
    private fun <T> byTitle(list: List<T>, wanted: TrackChoice, title: (T) -> String, lang: (T) -> String): T? {
        if (genericTitle(wanted.title)) return null
        val want = trackLang(wanted.lang, wanted.title)
        val fitting = list.filter { agree(lang(it), want) }
        val exact = norm(wanted.title)
        return fitting.firstOrNull { norm(title(it)) == exact } ?: fitting.firstOrNull { sameTitle(title(it), wanted.title) }
    }

    /** The file's own default among the tracks [match] takes, else the first of them. */
    private fun bestAudio(tracks: List<AudioTrack>, match: (AudioTrack) -> Boolean): AudioTrack? {
        val hits = tracks.filter(match)
        return hits.firstOrNull { it.isDefault } ?: hits.firstOrNull()
    }

    /** A full subtitle track over a forced one. */
    private fun bestSub(subs: List<SubTrack>): SubTrack? = subs.firstOrNull { !it.forced } ?: subs.firstOrNull()

    /** The voice [wanted] among [tracks]: by its title, else the default of its language; null: neither is there. */
    fun matchAudio(tracks: List<AudioTrack>, wanted: TrackChoice): AudioTrack? {
        // the studio's track before its cleaned version (the caller swaps to that)
        val ordered = tracks.filterNot { it.isCleaned } + tracks.filter { it.isCleaned }
        byTitle(ordered, wanted, { it.title }, ::langOf)?.let { return it }
        val want = trackLang(wanted.lang, wanted.title)
        return if (want.isEmpty()) null else bestAudio(tracks) { langOf(it) == want }
    }

    /** The subtitles [wanted] among [subs]: by their title, else a full track of their language. */
    fun matchSubtitle(subs: List<SubTrack>, wanted: TrackChoice): SubTrack? {
        byTitle(subs, wanted, { it.title }, ::langOf)?.let { return it }
        val want = trackLang(wanted.lang, wanted.title)
        return if (want.isEmpty()) null else bestSub(subs.filter { langOf(it) == want })
    }

    /**
     * The audio track to ask for, or null for the file's default. [series] is the voice remembered for the series,
     * [device] this device's last audio language (a [langKey]).
     */
    fun audio(tracks: List<AudioTrack>, series: TrackChoice?, prefs: PlaybackPrefs, device: String? = null): AudioTrack? {
        val default = tracks.firstOrNull { it.isDefault } ?: tracks.firstOrNull() ?: return null
        var pick = series?.let { matchAudio(tracks, it) }
            ?: device?.takeIf { !prefs.custom }?.let { wanted -> bestAudio(tracks) { langKey(it.lang) == wanted } }
            ?: prefs.audioLangs.firstNotNullOfOrNull { l -> bestAudio(tracks) { langOf(it) == l } }
            ?: default
        // «Выбирать очищенную озвучку», or the series voice was its cleaned version: that version of the chosen voice
        if (prefs.preferCleaned || series?.kind == AudioTrack.KIND_CLEANED) {
            pick = tracks.firstOrNull { it.isCleaned && it.cleanedFrom == pick.index } ?: pick
        }
        return pick.takeIf { it.index != default.index }
    }

    /**
     * The subtitle track to show, or null for none; [audio] is the track that plays. [series] and [seriesOff] are what the
     * series remembers, [device] this device's last subtitle language (a [langKey]; "" = off), [fallback] the language set
     * in this device's settings ("" none): it counts when nothing above asks for subtitles.
     */
    fun subtitle(
        subs: List<SubTrack>,
        audio: AudioTrack?,
        series: TrackChoice?,
        seriesOff: Boolean,
        prefs: PlaybackPrefs,
        device: String? = null,
        fallback: String = "",
    ): SubTrack? {
        val usable = subs.filter { !it.burnIn && !it.url.isNullOrEmpty() }
        val audioLang = audio?.let(::langOf).orEmpty()
        // forced subtitles translate the odd foreign line of the audio's language
        fun forced() = usable.firstOrNull { it.forced && agree(langOf(it), audioLang) }
        fun byLangs(langs: List<String>) = langs.firstNotNullOfOrNull { l -> bestSub(usable.filter { langOf(it) == l }) }
        if (seriesOff) return forced()
        if (series != null) matchSubtitle(usable, series)?.let { return it }
        if (!prefs.custom && device != null) {
            if (device.isEmpty()) return forced()
            bestSub(usable.filter { langKey(it.lang) == device })?.let { return it }
        }
        val mine = prefs.audioLangs
        val foreign = audioLang.isNotEmpty() && audioLang !in mine
        if (prefs.subMode == PlaybackPrefs.SUB_ALWAYS || (prefs.subMode == PlaybackPrefs.SUB_FOREIGN && foreign)) {
            byLangs(prefs.subLangs.ifEmpty { mine })?.let { return it }
        }
        return SubtitleLanguages.preferred(usable, fallback) ?: forced()
    }

    /**
     * The audio a video starts with, null for its default. [saved] is the server's `track-prefs` answer (null: a server
     * without the call, or a video with no library item): then only what was [chosen] by hand counts.
     */
    fun startAudio(tracks: List<AudioTrack>, saved: TrackPrefs?, chosen: ChosenTracks, device: String?): AudioTrack? {
        if (saved == null && chosen.audio == null) return null
        return audio(tracks, chosen.audio ?: saved?.series?.audio, saved?.prefs ?: PlaybackPrefs(), device.takeIf { saved != null })
    }

    /** The subtitles a video starts with, as [startAudio]; with neither, the device's setting alone ([fallback]). */
    fun startSubtitle(
        subs: List<SubTrack>,
        audio: AudioTrack?,
        saved: TrackPrefs?,
        chosen: ChosenTracks,
        device: String?,
        fallback: String,
    ): SubTrack? {
        if (saved == null && chosen.subtitle == null) return SubtitleLanguages.preferred(subs, fallback)
        val (series, off) = when (val own = chosen.subtitle) {
            SubtitleChoice.Off -> null to true
            is SubtitleChoice.Track -> own.track to false
            null -> saved?.series?.subtitle to (saved?.series?.subtitlesOff == true)
        }
        return subtitle(subs, audio, series, off, saved?.prefs ?: PlaybackPrefs(), device.takeIf { saved != null }, fallback)
    }
}
