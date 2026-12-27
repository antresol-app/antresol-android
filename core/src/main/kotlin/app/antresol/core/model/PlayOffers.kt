package app.antresol.core.model

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

// The server's offers for a movie or series that is not in the library
// (`POST /api/title/{kind}/{tmdbId}/offers`): the ways the addons can play it on this device, best first.

/**
 * What a device plays, as the server is told when offers are asked. A field that is absent is unknown: the server never
 * leaves an offer out for it. [dvProfiles] empty: none; null: not said.
 */
@Serializable
data class OfferCaps(
    val videoCodecs: List<String>? = null,
    /** The tallest picture worth sending. */
    val maxHeight: Int? = null,
    /** The tallest picture each decoder takes, by codec. */
    val maxHeights: Map<String, Int>? = null,
    val hdr: Boolean? = null,
    val dvProfiles: List<Int>? = null,
    /** Whether HEVC in MPEG-TS segments plays. */
    val hevcTS: Boolean? = null,
)

/** Body of the offers call; [season] and [episode] are absent for a movie. */
@Serializable
data class OffersRequest(val caps: OfferCaps, val season: Int? = null, val episode: Int? = null)

/** Values of [RankedOffer.start]. */
object OfferStart {
    /** A stream that plays at once. */
    const val NOW = "now"

    /** The server has to fetch the title first. */
    const val PREPARE = "prepare"
}

/** Values of [RankedOffer.dub]. */
object OfferDub {
    const val DUB = "dub"
    const val MULTI = "multi"
    const val SINGLE = "single"
}

/**
 * One way an addon can play a title, as the server ranked it. [way] and [ref] are opaque: they go back into the addon's
 * run as they are. [label] is the addon's name in the viewer's language.
 */
@Serializable
data class RankedOffer(
    val addonId: String = "",
    val label: String = "",
    val way: String = "",
    val ref: String = "",
    /** The resolution class: 2160, 1440, 1080, 720, 480, or 0 when unknown. */
    @SerialName("class") val resolution: Int = 0,
    val start: String = OfferStart.NOW,
    val hdr: Boolean = false,
    val dv: Boolean = false,
    val voice: String = "",
    val voiceLang: String = "",
    val dub: String = "",
    val original: Boolean = false,
    val studio: String = "",
    /** Of a [OfferStart.PREPARE] offer: it plays while it is being fetched, within seconds. */
    val live: Boolean = false,
    /** The sound is the voice the profile goes on with in the series. */
    val habit: Boolean = false,
) {
    val prepares: Boolean get() = start == OfferStart.PREPARE
}

/** The voice the profile goes on with in a series. [here]: an offer is in it, or an addon still looks. */
@Serializable
data class VoiceHabit(val voice: String = "", val here: Boolean = true)

/**
 * The answer of the offers call. [more]: an addon is still looking, ask again. [habit] is absent from an older server, for
 * a movie and for a series without one.
 */
@Serializable
data class OffersResponse(val offers: List<RankedOffer> = emptyList(), val more: Boolean = false, val habit: VoiceHabit? = null)

/**
 * The offer the viewer picked by hand for a title, as it is recognised again: a ref may name one episode, so it is the
 * addon, its way, the sound and the picture.
 */
@Serializable
data class OfferChoice(
    val addonId: String = "",
    val way: String = "",
    val sound: String = "",
    val resolution: Int = 0,
    /** `""`, `hdr` or `dv`. */
    val dynamic: String = "",
)
