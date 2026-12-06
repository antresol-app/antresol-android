package app.antresol.core.model

import kotlinx.serialization.Serializable
import java.time.Instant
import java.time.format.DateTimeParseException

// «Продолжить на TV» (`sendto`): a profile sends the place it is watching to this TV, the TV shows an offer, and
// «Watch» takes the place over as its own profile's (`/api/sendto/*` of the server).

/** The profile that sent an offer. [avatar] is a `grad-N` preset, [photo] a server path or "". */
@Serializable
data class OfferSender(val id: Long = 0, val name: String = "", val avatar: String = "", val photo: String = "")

/** A library title an offer carries: a movie or an episode. */
@Serializable
data class OfferItem(val id: Long)

/**
 * An addon's title an offer carries: its way and the play-ref of `x/app/run` (the only form of it). The addon's id and
 * the way's id come from the offer; the app never names them itself. A movie's [season] and [episode] are 0.
 */
@Serializable
data class OfferOnline(
    val addon: String,
    val way: String = "",
    val kind: String = "movie",
    val tmdbId: Long = 0,
    val season: Int = 0,
    val episode: Int = 0,
    val ref: String,
) {
    /** `POST x/app/run` that plays the offer's stream from [startSec]: the ref as it is, no chooser. */
    fun runRequest(startSec: Double, maxHeight: Int? = null): RunRequest {
        val season = season.takeIf { it > 0 }
        return RunRequest(
            way = way,
            kind = kind,
            tmdbId = tmdbId,
            season = season,
            episode = episode.takeIf { it > 0 && season != null },
            ref = ref,
            startSec = startSec.coerceAtLeast(0.0),
            maxHeight = maxHeight,
        )
    }
}

/** The TV's offer (`GET /api/sendto/pending` → `offer`): exactly one of [item] and [online]. */
@Serializable
data class Offer(
    val id: Long,
    val from: OfferSender = OfferSender(),
    val title: String = "",
    val subtitle: String = "",
    val poster: String = "",
    val item: OfferItem? = null,
    val online: OfferOnline? = null,
    val positionMs: Long = 0,
    /** When the server drops it (RFC 3339). It sends no `sendto.cleared` then: the app hides it by itself. */
    val expiresAt: String = "",
) {
    /** [expiresAt] in epoch milliseconds; null when it does not read. */
    val expiresAtMs: Long?
        get() = try {
            Instant.parse(expiresAt).toEpochMilli()
        } catch (_: DateTimeParseException) {
            null
        }

    /** Carries one title: a library item or an addon's. */
    val isPlayable: Boolean get() = (item == null) != (online == null)
}

/** `GET /api/sendto/pending`'s answer. */
@Serializable
data class PendingOffer(val offer: Offer)

/**
 * `POST /api/sendto/{id}/accept`'s answer: what to play and from where. The server already wrote a library title's place
 * to the TV's history; an addon's place went to the addon.
 */
@Serializable
data class AcceptedOffer(val item: OfferItem? = null, val online: OfferOnline? = null, val positionMs: Long = 0)
