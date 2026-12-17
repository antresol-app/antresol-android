package app.antresol.core.events

import app.antresol.core.api.AntresolClient
import app.antresol.core.together.ItemOrIdSerializer
import app.antresol.core.together.ProfileOrIdSerializer
import app.antresol.core.together.TogetherItem
import app.antresol.core.together.TogetherProfile
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.decodeFromString

/**
 * One message of the server's event stream (`GET /api/events`): the name of its `event:` line and the text of
 * its `data:` lines (the server writes JSON there).
 */
data class ServerEvent(val type: String, val data: String) {
    /** [data] read as [T]; null when it is not that JSON. */
    inline fun <reified T> decoded(): T? = try {
        AntresolClient.json.decodeFromString<T>(data)
    } catch (_: SerializationException) {
        null
    } catch (_: IllegalArgumentException) {
        null
    }

    companion object {
        /** A place was sent to this TV («Continue on TV»): [data] is [SendtoEventData]. Only that TV's sessions get it. */
        const val SENDTO_OFFERED = "sendto.offered"

        /** The TV's offer was accepted, declined or replaced: [data] is [SendtoEventData] (the offer's `id`). */
        const val SENDTO_CLEARED = "sendto.cleared"

        /** This profile is asked to watch together: [data] is [TogetherInvitedEventData]. Only the asked get it. */
        const val TOGETHER_INVITED = "together.invited"

        /** The members or their statuses of a session this profile is in changed: [data] is [TogetherSessionEventData]. */
        const val TOGETHER_CHANGED = "together.changed"

        /** A session this profile was asked to or in is over: [data] is [TogetherSessionEventData]. */
        const val TOGETHER_ENDED = "together.ended"
    }
}

/**
 * The data of `sendto.offered` and `sendto.cleared` (`events.Sendto` of the server): the TV's public key and the
 * offer. The server sends the event to the sessions of the TV it names only, so the app need not compare
 * [deviceKey]; it reads the offer from `GET /api/sendto/pending`.
 */
@Serializable
data class SendtoEventData(val deviceKey: String, val id: Long)

/**
 * The data of `together.invited` (`events.Together` of the server): the session, who asks, the title and the profiles
 * that are asked ([userIds]; the server sends the event to those only). `from` and `item` are objects; a bare id or
 * name is read too. The session itself is `GET /api/me/together/{id}`.
 */
@Serializable
data class TogetherInvitedEventData(
    val sessionId: Long,
    @Serializable(with = ProfileOrIdSerializer::class) val from: TogetherProfile = TogetherProfile(),
    @Serializable(with = ItemOrIdSerializer::class) val item: TogetherItem = TogetherItem(),
    val userIds: List<Long> = emptyList(),
)

/** The data of `together.changed` and `together.ended`: the session and the profiles the event is for. */
@Serializable
data class TogetherSessionEventData(val sessionId: Long, val userIds: List<Long> = emptyList())

/**
 * Reads an event stream line by line (the format of server-sent events): `event:` names the next event, `data:`
 * lines are joined with `\n`, a blank line ends the event, a line that starts with `:` is a comment (the server's
 * `: connected` and `: ping`), `retry:` sets the reconnection time in milliseconds, and any other field (`id:`) is
 * ignored. A blank line with no `data:` before it ends nothing. An event without an `event:` line is `message`.
 * Lines come without their line end.
 */
class EventStreamParser {
    /** The last valid `retry:` of the stream: the server's own reconnection time, in milliseconds. */
    var retryMs: Int? = null
        private set

    private var eventName = ""
    private val dataLines = mutableListOf<String>()

    /** Feeds one line; the event a blank line ends, if there is one. */
    fun feed(line: String): ServerEvent? {
        if (line.isEmpty()) return dispatch()
        if (line.startsWith(":")) return null
        val colon = line.indexOf(':')
        val field = if (colon < 0) line else line.substring(0, colon)
        var value = if (colon < 0) "" else line.substring(colon + 1)
        if (value.startsWith(" ")) value = value.substring(1)
        when (field) {
            "event" -> eventName = value
            "data" -> dataLines += value
            // Digits only, as the format says; anything else keeps the old time.
            "retry" -> if (value.isNotEmpty() && value.all { it in '0'..'9' }) value.toIntOrNull()?.let { retryMs = it }
        }
        return null
    }

    private fun dispatch(): ServerEvent? {
        val name = eventName.ifEmpty { "message" }
        val data = dataLines.joinToString("\n")
        val had = dataLines.isNotEmpty()
        eventName = ""
        dataLines.clear()
        return if (had) ServerEvent(name, data) else null
    }
}
