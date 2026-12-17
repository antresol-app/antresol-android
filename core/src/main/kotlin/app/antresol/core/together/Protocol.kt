package app.antresol.core.together

import kotlinx.serialization.EncodeDefault
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json

/**
 * The room's data channel: one JSON object per message, its kind in `t`. The same format on the web and on iPhone.
 *
 * | `t`     | fields                       | meaning                                                       |
 * |---------|------------------------------|---------------------------------------------------------------|
 * | `state` | `s`: [TogetherState], `server`? | the position changed (play, pause, seek, speed, another title); `server: true`: the server's own state, passed on by the loser of a tie |
 * | `react` | `e` (one of [REACTIONS]), `by` | a reaction; it floats up at the left edge for 2 s on every screen |
 * | `wait`  | `by`, `waiting`              | `by` is buffering (or no longer): everyone pauses, «Ждём <имя>…» |
 * | `hello` |                              | a newcomer asks for the state; the answer is a `state`        |
 */
@Serializable
sealed class TogetherMessage {
    @Serializable
    @SerialName("state")
    data class StateChanged(
        val s: TogetherState,
        /**
         * `true` marks the server's own state, passed on by a client whose put the server turned down; at the same seq as the
         * one held such a state replaces it (a peer's own does not). Left out of the message when it is false.
         */
        @OptIn(ExperimentalSerializationApi::class)
        @EncodeDefault(EncodeDefault.Mode.NEVER)
        val server: Boolean = false,
    ) : TogetherMessage()

    @Serializable
    @SerialName("react")
    data class React(val e: String, val by: Long) : TogetherMessage()

    @Serializable
    @SerialName("wait")
    data class Wait(val by: Long, val waiting: Boolean) : TogetherMessage()

    @Serializable
    @SerialName("hello")
    data object Hello : TogetherMessage()
}

/** The five reactions, in the order the apps offer them: ❤️ 😂 😮 😢 👏 (escaped: the first has a variation selector). */
val REACTIONS: List<String> = listOf(
    "❤️", // red heart
    "😂", // face with tears of joy
    "😮", // face with open mouth
    "😢", // crying face
    "👏", // clapping hands
)

object TogetherProtocol {
    /** How long a reaction floats on every screen. */
    const val REACTION_MS = 2000L

    private val json = Json {
        classDiscriminator = "t"
        ignoreUnknownKeys = true
        coerceInputValues = true
        encodeDefaults = true
        explicitNulls = false
    }

    fun encode(message: TogetherMessage): String = json.encodeToString(TogetherMessage.serializer(), message)

    /**
     * A message the channel carried, or null for what is not one of ours: not JSON, an unknown `t`, a field missing,
     * or a reaction that is not one of [REACTIONS] (a newer client's). Never throws.
     */
    fun decode(text: String): TogetherMessage? {
        val message = try {
            json.decodeFromString(TogetherMessage.serializer(), text)
        } catch (_: SerializationException) {
            return null
        } catch (_: IllegalArgumentException) {
            return null
        }
        return message.takeUnless { it is TogetherMessage.React && it.e !in REACTIONS }
    }

    fun decode(bytes: ByteArray): TogetherMessage? = decode(String(bytes, Charsets.UTF_8))
}
