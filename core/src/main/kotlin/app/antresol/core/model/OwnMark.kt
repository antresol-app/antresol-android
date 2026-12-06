package app.antresol.core.model

import kotlinx.serialization.Serializable

/**
 * A Family member whose own place a «Продолжить» card of the Family profile shows (`card.viewer`): who, and where in the
 * card's movie or episode.
 */
@Serializable
data class CardViewer(
    val userId: Long = 0,
    val name: String = "",
    val avatar: String = "",
    val photo: String = "",
    val positionMs: Long = 0,
) {
    /** The card's line: «Anna · 0:43», the name alone at the start. */
    val line: String get() = if (positionMs > 0) "$name · ${PositionClock.of(positionMs)}" else name
}

/**
 * A member's own mark in a library item (`GET /api/progress/{id}` → `own`): a movie's, or the episode (with its numbers) a
 * series or season was left at. `POST /api/progress/{id}/own` puts it back.
 */
@Serializable
data class OwnMark(
    val itemId: Long,
    val season: Int? = null,
    val episode: Int? = null,
    val positionMs: Long = 0,
    val played: Boolean = false,
)

/** The Family whose watching a place comes from (`viaFamily`). */
@Serializable
data class FamilyRef(val id: Long = 0, val name: String = "")

/** A place in an addon's title (`x/app/own`): the episode (0, 0 for a movie) and the position in it. */
@Serializable
data class AddonPlace(val season: Int = 0, val episode: Int = 0, val positionMs: Long = 0)

/**
 * `GET x/app/own`: the profile's own mark in an addon's title (null: none, or nothing a Family changed), its place now and the
 * name of the Family whose watching wrote it. A null [viaFamily] does not make the place the profile's own (the name may be
 * unknown): a mark is offered by [own].
 */
@Serializable
data class AddonOwnAnswer(
    val own: AddonPlace? = null,
    val viaFamily: String? = null,
    val current: AddonPlace? = null,
)

/** Body of `POST x/app/own`. */
@Serializable
internal data class AddonOwnBody(val kind: String, val tmdbId: Long)

/** «34:12», «1:02:03» (as `Durations.clock` of the apps writes a position). */
internal object PositionClock {
    fun of(ms: Long): String {
        val s = (ms / 1000).coerceAtLeast(0)
        val h = s / 3600
        val m = (s % 3600) / 60
        val ss = (s % 60).toString().padStart(2, '0')
        return if (h > 0) "$h:${m.toString().padStart(2, '0')}:$ss" else "$m:$ss"
    }
}
