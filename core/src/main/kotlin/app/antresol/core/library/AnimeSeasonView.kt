package app.antresol.core.library

import app.antresol.core.model.AnimeSeason
import java.util.Collections
import java.util.IdentityHashMap

/**
 * How a series page groups its episodes into seasons. TMDB lists some anime as one long season while the
 * releases count several; the server then sends the anime's own seasons over the same episodes
 * (`animeSeasons` of the episode guide) and the page offers both: «Как в релизах» (the default) and «Как в TMDB».
 * The rows are always the episodes the guide built; only their grouping and the number shown first change.
 */
enum class GuideView(val key: String) {
    /** The anime's own seasons, each episode numbered inside its season. */
    Released("released"),

    /** TMDB's seasons, as the page had them before. */
    Tmdb("tmdb"),
    ;

    companion object {
        /** The view remembered under [key]; anything unknown (or nothing) is the default, [Released]. */
        fun of(key: String?): GuideView = if (key == Tmdb.key) Tmdb else Released
    }
}

/** What a season of the guide is. */
enum class SeasonKind {
    /** One of TMDB's seasons (every season of TMDB's view). */
    Tmdb,

    /** A season of the anime itself (the released view). */
    Anime,

    /** The released view: what lies outside the anime's seasons, still under its TMDB season. */
    Rest,
}

/** The grouping of the released view. */
object AnimeSeasonView {
    /**
     * [tmdb] seasons regrouped by the anime's own [anime] seasons, or null when no season of the anime holds an episode of
     * the list (the page then has no «Вид»).
     *
     * Each anime season takes its episodes by their TMDB keys, in the order the server gave; an episode the list lacks keeps
     * its place, so the next one is numbered as the server counts it. An episode named by several seasons goes to the first.
     * Episodes in none of them (specials, what the series' group lacks yet) follow under their TMDB seasons, specials last.
     * The rows are the episodes of [tmdb] themselves, copied only to carry their place in the anime's season.
     */
    fun released(tmdb: List<GuideSeason>, anime: List<AnimeSeason>): List<GuideSeason>? {
        if (anime.isEmpty()) return null
        val byKey = HashMap<Pair<Int, Int>, GuideEpisode>()
        for (episode in tmdb.flatMap { it.episodes }) byKey.putIfAbsent(episode.season to episode.number, episode)
        val taken = Collections.newSetFromMap(IdentityHashMap<GuideEpisode, Boolean>())
        val own = ArrayList<GuideSeason>()
        for (season in anime.sortedBy { it.season }) {
            val rows = ArrayList<GuideEpisode>()
            season.keys.forEachIndexed { index, key ->
                val episode = key?.let { byKey[it] } ?: return@forEachIndexed
                if (!taken.add(episode)) return@forEachIndexed
                rows += episode.copy(animeNumber = index + 1)
            }
            if (rows.isNotEmpty()) {
                own += GuideSeason(number = season.season, title = "", libraryId = null, episodes = rows, kind = SeasonKind.Anime)
            }
        }
        if (own.isEmpty()) return null
        val rest = tmdb.mapNotNull { season ->
            val left = season.episodes.filter { it !in taken }
            when {
                left.isEmpty() -> null
                // A season nothing was taken from stays the library's (its «mark watched» still means all of it).
                left.size == season.episodes.size -> season.copy(kind = SeasonKind.Rest)
                else -> season.copy(libraryId = null, episodes = left, kind = SeasonKind.Rest)
            }
        }.sortedWith { a, b -> specialsLast(a.number, b.number) }
        return own + rest
    }

    /** TMDB's order of seasons with the specials (season 0) last. */
    private fun specialsLast(a: Int, b: Int): Int = when {
        a == b -> 0
        a == 0 -> 1
        b == 0 -> -1
        else -> a.compareTo(b)
    }
}

/**
 * The view each series was left in, per title (kind and TMDB id), kept on this device. Only the choice of
 * [GuideView.Tmdb] is stored: a title not in it is in the default, [GuideView.Released].
 */
interface EpisodeViewMemory {
    fun get(kind: String, tmdbId: Long): GuideView

    fun set(kind: String, tmdbId: Long, view: GuideView)
}

/** [EpisodeViewMemory] that forgets with the process (tests, and screens without a store). */
class MemoryEpisodeViewMemory : EpisodeViewMemory {
    private val map = HashMap<String, GuideView>()

    override fun get(kind: String, tmdbId: Long): GuideView = synchronized(map) { map[key(kind, tmdbId)] } ?: GuideView.Released

    override fun set(kind: String, tmdbId: Long, view: GuideView) {
        synchronized(map) { map[key(kind, tmdbId)] = view }
    }

    private fun key(kind: String, tmdbId: Long) = "$kind/$tmdbId"
}
