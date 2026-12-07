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
 * [title] and [poster] are what the sender shows of it: set when an offer is sent (the poster as the server's
 * `/api/images/` address). The server hands both on to the TV inside the offer's `online` too (beside the [Offer]'s own
 * title and poster), so a TV may read them from either.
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
    val title: String? = null,
    val poster: String? = null,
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

/** A TV a profile may send a title to (`GET /api/sendto/targets` → `targets`): [deviceKey] names it in [SendBody]. */
@Serializable
data class SendTarget(
    val deviceKey: String,
    val name: String = "",
    val model: String = "",
    val platform: String = "",
    /** The profile the TV is on now (same shape as an offer's sender). */
    val profile: OfferSender = OfferSender(),
    /** When the TV was last on (RFC 3339). */
    val lastSeen: String = "",
    /** When this profile last sent to it (RFC 3339); null when it never did. */
    val lastUsed: String? = null,
)

/** `GET /api/sendto/targets`'s answer: most recently used first, then the one on most recently. */
@Serializable
data class SendTargets(val targets: List<SendTarget> = emptyList())

/**
 * `POST /api/sendto`'s body: the place being watched, for the TV named by [deviceKey]. Exactly one of [item] (a library
 * title) and [online] (an addon's title, with its play-ref); [positionMs] is where it stands.
 */
@Serializable
data class SendBody(
    val deviceKey: String,
    val item: OfferItem? = null,
    val online: OfferOnline? = null,
    val positionMs: Long = 0,
) {
    init {
        require((item == null) != (online == null)) { "a send carries exactly one of item and online" }
        require(positionMs >= 0) { "positionMs is not negative" }
    }
}

/** `POST /api/sendto`'s answer: the offer [id], the TV's name for the «Sent to {device}» toast, and when it lapses. */
@Serializable
data class SendResult(val id: Long, val deviceName: String = "", val expiresAt: String = "")
