package app.antresol.ui.sendto

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import app.antresol.core.model.OfferItem
import app.antresol.core.model.OfferOnline
import app.antresol.core.model.SendBody
import app.antresol.core.model.SendTarget
import app.antresol.core.sendto.SendToApi
import app.antresol.core.ways.WayPlayback
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/** What a send came to, for a moment over the picture. */
sealed interface SendToTvNotice {
    /** The TV took the offer: «Sent to {device}». */
    data class Sent(val device: String) : SendToTvNotice

    /** The server refused it (403: that TV's profile may not play it, with the server's own words) or it failed. */
    data class Refused(val error: Throwable) : SendToTvNotice
}

/**
 * «Continue on TV» in the phone's player: the TVs this profile may send to (asked once when the player opens), whether
 * the button shows, and a send. One TV: a tap sends at once; more: the picker, in the server's order (the one sent to
 * last first). A send the server took pauses the player and says «Sent to …»; a refusal keeps playing and shows the
 * server's words. Used on the main thread.
 *
 * The screen starts a tap or a send with [tapAction] / [pick]: they run in [scope], which outlives the picker and the
 * auto-hiding controls (the player's view model scope), so closing either never cancels a send still on its way.
 */
class SendToTvModel(
    private val api: SendToApi,
    /** The player's [app.antresol.ui.playback.VideoPlayerViewModel.sendPayload]; "" asks only whether there is one. */
    private val payload: suspend (deviceKey: String) -> SendBody?,
    private val isOffline: () -> Boolean,
    private val pause: () -> Unit,
    /** Where taps and sends run: something that lives as long as the player, not the sheet or the controls. */
    private val scope: CoroutineScope,
) {
    var targets: List<SendTarget> by mutableStateOf(emptyList())
        private set

    /** The player has something a TV can play (an addon's stream: once its play-ref came). */
    var hasPayload: Boolean by mutableStateOf(false)
        private set

    /** The picker is open. */
    var picking: Boolean by mutableStateOf(false)

    var sending: Boolean by mutableStateOf(false)
        private set

    /** What the last send came to; the screen shows it and clears it ([clearNotice]). */
    var notice: SendToTvNotice? by mutableStateOf(null)
        private set

    private var loaded = false

    /** The button: a TV to send to, the server in reach, and something to send. */
    val visible: Boolean get() = targets.isNotEmpty() && hasPayload && !isOffline()

    /** Once, when the player opens (later calls only look at the payload again). No TV, an older server or a failed list: no button, no error. */
    suspend fun load() {
        if (!loaded && !isOffline()) {
            loaded = true
            targets = try {
                api.targets()
            } catch (e: CancellationException) {
                loaded = false
                throw e
            } catch (_: Exception) {
                emptyList()
            }
        }
        refreshPayload()
    }

    /** The player loaded something else (another episode, another stream, a new answer): whether it can be sent. */
    suspend fun refreshPayload() {
        hasPayload = payload("") != null
    }

    /** The button. */
    suspend fun tap() {
        refreshPayload()
        if (!visible || sending) return
        val only = targets.singleOrNull()
        if (only != null) send(only) else picking = true
    }

    /** The button, from the screen: runs in [scope]. */
    fun tapAction() {
        scope.launch { tap() }
    }

    /** A row of the picker, from the screen: the picker closes at once, the send runs on in [scope]. */
    fun pick(target: SendTarget) {
        picking = false
        scope.launch { send(target) }
    }

    suspend fun send(target: SendTarget) {
        picking = false
        if (sending) return
        val body = payload(target.deviceKey)
        if (body == null) {
            hasPayload = false
            return
        }
        sending = true
        try {
            val result = api.send(body)
            pause()
            notice = SendToTvNotice.Sent(result.deviceName.ifBlank { target.name })
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            notice = SendToTvNotice.Refused(e)
        } finally {
            sending = false
        }
    }

    fun clearNotice() {
        notice = null
    }
}

/** What «Continue on TV» hands to a TV from what the player plays. */
object SendPayload {
    /**
     * A library title ([itemId]) and its place, or an addon's stream ([way]) with the play-ref of its last answer. null:
     * nothing a TV could play (the core's input player has no addon ref; a stream before its ref came; nothing loaded).
     */
    fun body(deviceKey: String, itemId: Long, way: WayPlayback?, positionMs: Long): SendBody? {
        val at = positionMs.coerceAtLeast(0)
        return when (way) {
            null -> if (itemId > 0) SendBody(deviceKey = deviceKey, item = OfferItem(itemId), positionMs = at) else null
            is WayPlayback.Input -> null
            is WayPlayback.Direct -> {
                val ref = way.play.ref?.takeIf { it.isNotBlank() } ?: return null
                val request = way.request
                // A catalogue title that is no TMDB one has nothing a TV could open it by.
                val tmdbId = request.tmdbId ?: return null
                val online = OfferOnline(
                    addon = way.addonId,
                    way = request.way,
                    kind = request.kind,
                    tmdbId = tmdbId,
                    // a movie's go as 0, as the server reads them
                    season = request.season ?: 0,
                    episode = request.episode ?: 0,
                    ref = ref,
                    title = way.display.title.ifBlank { null },
                    poster = way.display.poster.ifBlank { null },
                )
                SendBody(deviceKey = deviceKey, online = online, positionMs = at)
            }
        }
    }
}
