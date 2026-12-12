package app.antresol.core.model

import kotlinx.serialization.Serializable

/**
 * `GET /api/tracking/{series|movie}/{tmdbId}/episodes` (server 0.5.0+): every episode TMDB knows
 * (plus library files TMDB lacks), with the profile's watched state and the sources it may use.
 */
@Serializable
data class EpisodeGuideResponse(
    val title: GuideTitle = GuideTitle(),
    val episodes: List<GuideEntry> = emptyList(),
    /**
     * Only an anime series whose seasons TMDB lacks (it lists one long season): the anime's own seasons over the same
     * [episodes]; absent (empty) for any other title. The [episodes] list is the same either way.
     */
    val animeSeasons: List<AnimeSeason> = emptyList(),
)

/** One season of an anime as the releases count it, named by the TMDB keys of its episodes. */
@Serializable
data class AnimeSeason(
    val season: Int = 0,
    /** TMDB's name of the group ("Season 3"); the apps label the season their own way. */
    val name: String = "",
    /** The TMDB `[season, number]` of the season's episodes 1, 2, … in this order. */
    val episodes: List<List<Int>> = emptyList(),
) {
    /**
     * [episodes] as TMDB (season, number) keys, one per place in the season. A malformed pair is null, so the places after it
     * keep their numbers.
     */
    val keys: List<Pair<Int, Int>?> get() = episodes.map { if (it.size >= 2) it[0] to it[1] else null }
}

@Serializable
data class GuideTitle(
    val kind: String = "",
    val tmdbId: Long = 0,
    val name: String = "",
    val poster: String = "",
    /** TMDB status ("Returning Series", "Ended", …). */
    val status: String = "",
    /** The library item of the title, when it is in the library. */
    val itemId: Long? = null,
)

@Serializable
data class GuideEntry(
    val season: Int = 0,
    val number: Int = 0,
    val name: String = "",
    /** `YYYY-MM-DD`; empty when unknown (not announced, or a library file TMDB does not list). */
    val airDate: String = "",
    val watched: Boolean = false,
    val positionSec: Int? = null,
    /** Unwatched news by the feed's rule (has a source other than the library's). */
    val new: Boolean = false,
    val sources: List<GuideSource> = emptyList(),
) {
    /** The library's copy of the episode, if any. */
    val librarySource: GuideSource? get() = sources.firstOrNull { it.kind == GuideSource.KIND_LIBRARY }
}

@Serializable
data class GuideSource(
    /** An opaque source kind; `library` is the core's and the only one the apps play. */
    val kind: String = "",
    val ref: String = "",
    val provider: String? = null,
    val quality: String? = null,
    val labels: List<String> = emptyList(),
    val firstSeen: String = "",
    val meta: GuideSourceMeta = GuideSourceMeta(),
) {
    companion object {
        const val KIND_LIBRARY = "library"
    }
}

@Serializable
data class GuideSourceMeta(
    /** Library: the episode item to play (`/api/items/{itemId}`). */
    val itemId: Long? = null,
    /** Library: the file. */
    val fileId: Long? = null,
    val sourceId: String? = null,
    val providerId: String? = null,
    val voice: String? = null,
    val lang: String? = null,
)
