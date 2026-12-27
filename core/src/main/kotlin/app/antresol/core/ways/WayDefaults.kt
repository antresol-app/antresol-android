package app.antresol.core.ways

import app.antresol.core.model.AddonWay
import app.antresol.core.model.OfferChoice

/**
 * The way each title plays with its «Play» button: the one the viewer last chose for it (kept on this
 * device only), else the first the addons offer. A way is named by [AddonWay.key], a title by its kind and
 * TMDB id; the series' episodes follow their series.
 */
interface WayDefaults {
    /** The [AddonWay.key] remembered for the title, or null. */
    fun get(kind: String, tmdbId: Long): String?

    /** A way the viewer picked by hand: it is the title's choice from now on, and an offer picked before is not. */
    fun set(kind: String, tmdbId: Long, wayKey: String)

    /** The offer the viewer picked by hand for the title, or null. */
    fun offer(kind: String, tmdbId: Long): OfferChoice?

    /** An offer picked by hand: the title's choice, and its way ([wayKey]) the title's way. */
    fun setOffer(kind: String, tmdbId: Long, wayKey: String, choice: OfferChoice)
}

/** [WayDefaults] that forgets with the process (tests, and screens without a store). */
class MemoryWayDefaults : WayDefaults {
    private val map = HashMap<String, String>()
    private val offers = HashMap<String, OfferChoice>()

    override fun get(kind: String, tmdbId: Long): String? = synchronized(map) { map[key(kind, tmdbId)] }

    override fun set(kind: String, tmdbId: Long, wayKey: String) {
        synchronized(map) {
            map[key(kind, tmdbId)] = wayKey
            offers.remove(key(kind, tmdbId))
        }
    }

    override fun offer(kind: String, tmdbId: Long): OfferChoice? = synchronized(map) { offers[key(kind, tmdbId)] }

    override fun setOffer(kind: String, tmdbId: Long, wayKey: String, choice: OfferChoice) {
        synchronized(map) {
            map[key(kind, tmdbId)] = wayKey
            offers[key(kind, tmdbId)] = choice
        }
    }

    private fun key(kind: String, tmdbId: Long) = "$kind/$tmdbId"
}

/**
 * The way «Play» runs among [this]: the one [rememberedKey] names while the addons still offer it, else the
 * first. Null when there is no way at all.
 */
fun List<AddonWay>.defaultWay(rememberedKey: String?): AddonWay? =
    firstOrNull { rememberedKey != null && it.key == rememberedKey } ?: firstOrNull()
