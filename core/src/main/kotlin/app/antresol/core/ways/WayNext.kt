package app.antresol.core.ways

import app.antresol.core.model.GuideEntry
import app.antresol.core.model.InputTitle
import app.antresol.core.model.Kind
import java.time.LocalDate
import java.time.format.DateTimeParseException

/**
 * The episode a way's series stream goes on to when it ends: the player's «Up Next» for a stream an addon serves (a
 * download it streams, an online source), which has no library item to ask for its next one.
 */
object WayNext {
    /**
     * The episode after [season]·[episode] in [episodes] (the title's episode guide): the next regular one (specials,
     * season 0, are skipped) that has aired by [today]. null at the end of the series, and when the next one is not
     * out yet or its date is unknown.
     */
    fun after(episodes: List<GuideEntry>, season: Int, episode: Int, today: LocalDate): GuideEntry? {
        val next = episodes
            .filter { it.season > 0 && it.number > 0 }
            .sortedWith(compareBy({ it.season }, { it.number }))
            .firstOrNull { it.season > season || (it.season == season && it.number > episode) }
            ?: return null
        val aired = try {
            LocalDate.parse(next.airDate)
        } catch (_: DateTimeParseException) {
            return null
        }
        return next.takeIf { !aired.isAfter(today) }
    }

    /**
     * The season and episode [call] plays: its own, else what the core says its input is ([title], of
     * `/api/play/input/{id}`): a way that asks for the season and the episode in its own steps runs without them.
     * null for anything but an episode of the series [call] is for.
     */
    fun episodeOf(call: WayCall, title: InputTitle? = null): Pair<Int, Int>? {
        if (call.target.kind != Kind.SERIES) return null
        val season = call.season ?: 0
        val episode = call.episode ?: 0
        if (season > 0 && episode > 0) return season to episode
        val t = title ?: return null
        if (t.kind != Kind.SERIES || t.tmdbId != call.target.tmdbId || t.season <= 0 || t.episode <= 0) return null
        return t.season to t.episode
    }

    /** The call of [entry], the episode after the one [call] plays: the same way and title, from the start. */
    fun callFor(call: WayCall, entry: GuideEntry): WayCall = call.copy(season = entry.season, episode = entry.number, startSec = null, byHand = false, voices = emptyList(), instead = null)

    /**
     * A quick run of [call] (the addon picks the release: the one this profile or the household chose, else its
     * best), or with [ref] a run of that offer: what it plays, or null when it cannot decide (`pick`) or answers nothing
     * to play.
     */
    suspend fun run(api: WaysApi, call: WayCall, maxHeight: Int?, ref: String? = null): WayPlayback? {
        val request = call.request(ref = ref, quick = if (ref == null) true else null, maxHeight = maxHeight)
        val result = api.run(call.way.addonId, request)
        return when {
            result.input != null -> WayPlayback.Input(result.input, call.display, call)
            result.play != null -> WayPlayback.Direct(call.way.addonId, request, result.play, call.display, call)
            else -> null
        }
    }
}
