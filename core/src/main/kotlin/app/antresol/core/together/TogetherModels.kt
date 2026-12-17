package app.antresol.core.together

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.JsonTransformingSerializer
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

// «Смотреть вместе» (`together`): a few profiles of one server watch one title in step, with voice and reactions.
// The models of `/api/me/together/*` and of the room's data channel. Field names are the server's.

/** A member's [TogetherMember.status]. */
object TogetherStatus {
    const val INVITED = "invited"
    const val JOINED = "joined"
    const val LEFT = "left"
    const val DECLINED = "declined"
}

/**
 * Where the session stands in the title, as the server and every client keep it: the title's absolute [position] in
 * seconds at the server time [atMs], and whether it [playing] at [rate] since then. [by] is the profile that made the
 * change, [seq] orders changes (the server takes a state whose seq is greater than the one it has).
 */
@Serializable
data class TogetherState(
    val itemId: Long = 0,
    val position: Double = 0.0,
    val rate: Double = 1.0,
    val playing: Boolean = false,
    val atMs: Long = 0,
    val by: Long = 0,
    val seq: Long = 0,
)

/** `PUT /api/me/together/{id}/state`'s answer: the state is now the server's, or it was stale and this is the server's. */
sealed interface TogetherStateResult {
    val state: TogetherState

    data class Accepted(override val state: TogetherState) : TogetherStateResult

    /** `409`: a state with a greater seq is already there; adopt [state] instead. */
    data class Stale(override val state: TogetherState) : TogetherStateResult
}

/** A profile as the server shows it: [avatar] is a `grad-N` preset, [photo] a server path or "". */
@Serializable
data class TogetherProfile(val id: Long = 0, val name: String = "", val avatar: String = "", val photo: String = "")

/** The title a session plays; [poster] is the server's image address. */
@Serializable
data class TogetherItem(val id: Long = 0, val title: String = "", val poster: String = "")

/** A session's member (`members` of a session view). */
@Serializable
data class TogetherMember(
    val id: Long,
    val name: String = "",
    val avatar: String = "",
    val photo: String = "",
    /** One of [TogetherStatus]. */
    val status: String = "",
)

/**
 * `GET /api/me/together/{id}` (and the elements of `GET /api/me/together`, and `session` of a join): [serverMs] is the
 * server's clock when it answered, [state] the position to come in at.
 */
@Serializable
data class TogetherSessionView(
    val id: Long,
    val item: TogetherItem = TogetherItem(),
    @Serializable(with = ProfileOrIdSerializer::class) val host: TogetherProfile = TogetherProfile(),
    val members: List<TogetherMember> = emptyList(),
    val state: TogetherState = TogetherState(),
    val serverMs: Long = 0,
)

/** The voice room a join gives: [url] is the address under the server (`<origin>/api/together/rtc`), [token] a six-hour pass. */
@Serializable
data class TogetherRtc(val url: String, val token: String)

/** `POST /api/me/together/{id}/join`'s answer. */
@Serializable
data class TogetherJoin(val session: TogetherSessionView, val rtc: TogetherRtc)

/**
 * `GET /api/me/together/config`'s answer: [available] when the voice service answers (without it the feature is
 * hidden). [admin] comes to admins only, with what they put into the server's compose file.
 */
@Serializable
data class TogetherConfig(val available: Boolean = false, val admin: TogetherAdmin? = null)

/** What an admin needs to set the voice service up: the compose [block] and the [reason] it is not there yet. */
@Serializable
data class TogetherAdmin(val block: String = "", val reason: String = "")

/**
 * A profile that may be asked (`GET /api/me/together/people?item=` lists them): [ok] is false when it may not watch the
 * title, and [reason] says why in the server's words.
 */
@Serializable
data class TogetherPerson(
    val id: Long,
    val name: String = "",
    val avatar: String = "",
    val photo: String = "",
    val isKid: Boolean = false,
    val ok: Boolean = true,
    val reason: String? = null,
)

/** `POST /api/me/together`'s body. */
@Serializable
data class TogetherCreateBody(val itemId: Long, val invite: List<Long>)

/** `POST /api/me/together/{id}/invite`'s body. */
@Serializable
data class TogetherInviteBody(val users: List<Long>)

/** `GET /api/me/together/clock`'s answer. */
@Serializable
data class TogetherClock(val serverMs: Long)

/** One round trip to the server's clock: this device's clock before ([sentMs]) and after ([recvMs]), the server's between. */
data class ClockSample(val sentMs: Long, val serverMs: Long, val recvMs: Long)

/**
 * A profile in an event or a view may come as the object or as a bare id (a number) or a bare name (a string): all
 * read as a [TogetherProfile].
 */
internal object ProfileOrIdSerializer : JsonTransformingSerializer<TogetherProfile>(TogetherProfile.serializer()) {
    override fun transformDeserialize(element: JsonElement): JsonElement = bare(element, "name")
}

/** A title in an event may come as the object or as a bare id (a number) or a bare title (a string). */
internal object ItemOrIdSerializer : JsonTransformingSerializer<TogetherItem>(TogetherItem.serializer()) {
    override fun transformDeserialize(element: JsonElement): JsonElement = bare(element, "title")
}

private fun bare(element: JsonElement, textField: String): JsonElement {
    if (element !is JsonPrimitive || element is JsonNull) return element
    return buildJsonObject { put(if (element.isString) textField else "id", element) }
}
