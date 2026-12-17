package app.antresol.core.together

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.double
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** The room's data channel: the JSON every platform sends and reads. */
class ProtocolTest {
    private val state = TogetherState(itemId = 7, position = 61.25, rate = 1.0, playing = true, atMs = 1_700_000_000_123, by = 2, seq = 9)

    private fun json(message: TogetherMessage): JsonObject =
        Json.parseToJsonElement(TogetherProtocol.encode(message)).jsonObject

    @Test
    fun stateIsWrittenWithTheKindInTAndTheStateInS() {
        val obj = json(TogetherMessage.StateChanged(state))
        assertEquals(setOf("t", "s"), obj.keys)
        assertEquals("state", obj.getValue("t").jsonPrimitive.content)
        val s = obj.getValue("s").jsonObject
        assertEquals(setOf("itemId", "position", "rate", "playing", "atMs", "by", "seq"), s.keys)
        assertEquals(7L, s.getValue("itemId").jsonPrimitive.long)
        assertEquals(61.25, s.getValue("position").jsonPrimitive.double, 0.0)
        assertEquals(1.0, s.getValue("rate").jsonPrimitive.double, 0.0)
        assertEquals(true, s.getValue("playing").jsonPrimitive.boolean)
        assertEquals(1_700_000_000_123, s.getValue("atMs").jsonPrimitive.long)
        assertEquals(2L, s.getValue("by").jsonPrimitive.long)
        assertEquals(9L, s.getValue("seq").jsonPrimitive.long)
    }

    @Test
    fun reactWaitAndHelloAreWrittenWithTheirFields() {
        val react = json(TogetherMessage.React(REACTIONS[1], by = 3))
        assertEquals(setOf("t", "e", "by"), react.keys)
        assertEquals("react", react.getValue("t").jsonPrimitive.content)
        assertEquals(REACTIONS[1], react.getValue("e").jsonPrimitive.content)
        assertEquals(3L, react.getValue("by").jsonPrimitive.long)

        val wait = json(TogetherMessage.Wait(by = 4, waiting = true))
        assertEquals(setOf("t", "by", "waiting"), wait.keys)
        assertEquals("wait", wait.getValue("t").jsonPrimitive.content)
        assertEquals(true, wait.getValue("waiting").jsonPrimitive.boolean)

        assertEquals(buildJsonObject { put("t", JsonPrimitive("hello")) }, json(TogetherMessage.Hello))
    }

    @Test
    fun everyMessageReadsBackAsItWasWritten() {
        val messages = listOf(
            TogetherMessage.StateChanged(state),
            TogetherMessage.StateChanged(TogetherState()),
            TogetherMessage.React(REACTIONS[0], 1),
            TogetherMessage.Wait(5, false),
            TogetherMessage.Hello,
        )
        for (message in messages) {
            assertEquals(message, TogetherProtocol.decode(TogetherProtocol.encode(message)))
            assertEquals(message, TogetherProtocol.decode(TogetherProtocol.encode(message).toByteArray()))
        }
    }

    @Test
    fun aMessageFromAnotherPlatformReads() {
        val text = """{"t":"state","s":{"itemId":12,"position":3.5,"rate":1,"playing":false,"atMs":1700000000000,"by":4,"seq":2}}"""
        assertEquals(
            TogetherMessage.StateChanged(TogetherState(12, 3.5, 1.0, false, 1_700_000_000_000, 4, 2)),
            TogetherProtocol.decode(text),
        )
        assertEquals(TogetherMessage.Hello, TogetherProtocol.decode("""{"t":"hello"}"""))
        assertEquals(TogetherMessage.Wait(2, true), TogetherProtocol.decode("""{"waiting":true,"by":2,"t":"wait"}"""))
    }

    @Test
    fun fieldsAMessageDoesNotKnowAreIgnored() {
        assertEquals(TogetherMessage.Hello, TogetherProtocol.decode("""{"t":"hello","v":2}"""))
        assertEquals(
            TogetherMessage.React(REACTIONS[4], 6),
            TogetherProtocol.decode("""{"t":"react","e":"${REACTIONS[4]}","by":6,"extra":[1]}"""),
        )
    }

    @Test
    fun whatIsNotOurMessageReadsAsNull() {
        assertNull(TogetherProtocol.decode(""))
        assertNull(TogetherProtocol.decode("not json"))
        assertNull(TogetherProtocol.decode("[1,2]"))
        assertNull(TogetherProtocol.decode("""{"t":"newkind","x":1}"""))
        assertNull(TogetherProtocol.decode("""{"s":{"seq":1}}"""))
        assertNull(TogetherProtocol.decode("""{"t":"react","by":1}"""))
        assertNull(TogetherProtocol.decode("""{"t":"wait","by":"x","waiting":true}"""))
        assertNull(TogetherProtocol.decode(byteArrayOf(0xC3.toByte(), 0x28)))
    }

    @Test
    fun aReactionOutsideTheFiveReadsAsNull() {
        assertNull(TogetherProtocol.decode("""{"t":"react","e":"🔥","by":1}"""))
        assertNull(TogetherProtocol.decode("""{"t":"react","e":"","by":1}"""))
        // The heart without its variation selector is another string.
        assertNull(TogetherProtocol.decode("""{"t":"react","e":"❤","by":1}"""))
    }

    @Test
    fun theFiveReactionsAreExactlyThese() {
        assertEquals(
            listOf(
                intArrayOf(0x2764, 0xFE0F),
                intArrayOf(0x1F602),
                intArrayOf(0x1F62E),
                intArrayOf(0x1F622),
                intArrayOf(0x1F44F),
            ).map { String(it, 0, it.size) },
            REACTIONS,
        )
        assertEquals(2_000L, TogetherProtocol.REACTION_MS)
    }

    @Test
    fun theServersOwnStateIsMarkedAndAPeersIsNot() {
        val marked = json(TogetherMessage.StateChanged(state, server = true))
        assertEquals(setOf("t", "s", "server"), marked.keys)
        assertEquals(true, marked.getValue("server").jsonPrimitive.boolean)
        assertEquals(TogetherMessage.StateChanged(state, server = true), TogetherProtocol.decode(TogetherProtocol.encode(TogetherMessage.StateChanged(state, server = true))))
        // a state without the marker reads as the sender's own
        val plain = TogetherProtocol.decode("""{"t":"state","s":{"itemId":7,"position":61.25,"playing":true,"atMs":1,"by":2,"seq":9}}""")
        assertEquals(false, (plain as TogetherMessage.StateChanged).server)
    }
}
