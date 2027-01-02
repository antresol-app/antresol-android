package app.antresol.ui.ways

import android.content.res.Resources
import app.antresol.core.model.OfferDub
import app.antresol.core.model.RankedOffer
import app.antresol.ui.R
import app.antresol.ui.format.TrackLabels

/** The words of an offer: what a row of the list says, and the button beside a slow start. */
object OfferTexts {
    private val CLASSES = mapOf(2160 to "4K", 1440 to "1440p", 1080 to "1080p", 720 to "720p", 480 to "480p")

    /** «4K HDR», «1080p», «4K Dolby Vision»; "" when neither is known. */
    fun quality(offer: RankedOffer): String = listOfNotNull(
        CLASSES[offer.resolution],
        if (offer.dv) "Dolby Vision" else "HDR".takeIf { offer.hdr },
    ).joinToString(" ")

    /** The sound as a person reads it: its name, else that it is the original, its studio, kind or language; "" when unknown. */
    fun voice(resources: Resources, offer: RankedOffer): String = when {
        offer.voice.isNotBlank() -> offer.voice
        offer.original -> resources.getString(R.string.offer_original)
        offer.studio.isNotBlank() -> offer.studio
        offer.dub == OfferDub.DUB -> resources.getString(R.string.offer_dub)
        offer.dub == OfferDub.MULTI -> resources.getString(R.string.offer_multi)
        offer.dub == OfferDub.SINGLE -> resources.getString(R.string.offer_single)
        else -> TrackLabels.language(offer.voiceLang).orEmpty()
    }

    /** The quiet end of a row: where it comes from, or that it has to be fetched first. */
    fun source(resources: Resources, offer: RankedOffer): String =
        if (offer.prepares) resources.getString(R.string.offer_needs_preparing) else offer.label

    /** «Включить онлайн · Дубляж»: the button beside a slow start, for the stream [offer]. */
    fun playOnline(resources: Resources, offer: RankedOffer): String =
        listOf(resources.getString(R.string.offer_play_online), voice(resources, offer)).filter { it.isNotEmpty() }.joinToString(" · ")
}
