package app.antresol.core.ways

import app.antresol.core.api.AntresolClient
import app.antresol.core.model.AddonWay
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException

/**
 * A [WayCall] as text, for the saved state of a screen that outlives its process (a [WayTicket] does not). Without its
 * [WayCall.startSec]: the way run again goes on from the place the server or the addon has by then.
 */
object WayCallText {
    /** [AddonWay.addonId] is not part of a way's own JSON (the server names the addon beside it). */
    @Serializable
    private data class Saved(val addonId: String, val way: AddonWay, val target: WayTarget, val season: Int? = null, val episode: Int? = null)

    fun write(call: WayCall): String =
        AntresolClient.json.encodeToString(Saved.serializer(), Saved(call.way.addonId, call.way, call.target, call.season, call.episode))

    /** null for a text this version of the app cannot read. */
    fun read(text: String): WayCall? {
        val saved = try {
            AntresolClient.json.decodeFromString(Saved.serializer(), text)
        } catch (_: SerializationException) {
            return null
        }
        return WayCall(saved.way.copy(addonId = saved.addonId), saved.target, saved.season, saved.episode)
    }
}
