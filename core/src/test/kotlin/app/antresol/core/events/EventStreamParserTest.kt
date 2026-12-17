package app.antresol.core.events

import app.antresol.core.together.TogetherItem
import app.antresol.core.together.TogetherProfile
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.time.Duration.Companion.seconds

/** The event stream's format: lines to events, `retry:`, comments; and how long the stream waits to connect again. */
class EventStreamParserTest {
    private fun sample(name: String): String =
        requireNotNull(javaClass.classLoader.getResource("api-samples/$name")) { "$name missing" }.readText()

    /** All events of [text] (read as lines, as OkHttp's `readUtf8Line` gives them), and the parser's `retry:`. */
    private fun parse(text: String): Pair<List<ServerEvent>, Int?> {
        val parser = EventStreamParser()
        val events = text.lines().mapNotNull { parser.feed(it) }
        return events to parser.retryMs
    }

    @Test
    fun theServersOwnOpeningHasNoEventAndSetsTheRetryTime() {
        val (events, retry) = parse(sample("sse-stream.txt"))
        assertTrue("`: connected` and `: ping` are comments", events.isEmpty())
        assertEquals(5000, retry)
    }

    @Test
    fun sendtoOfferedAndClearedWithTheirJson() {
        val (events, retry) = parse(sample("sse-sendto.txt"))
        assertEquals(5000, retry)
        assertEquals(listOf(ServerEvent.SENDTO_OFFERED, ServerEvent.SENDTO_CLEARED), events.map { it.type })
        assertEquals("sendto.offered", ServerEvent.SENDTO_OFFERED)
        assertEquals("sendto.cleared", ServerEvent.SENDTO_CLEARED)
        assertEquals(SendtoEventData("tv-key-1", 5), events[0].decoded<SendtoEventData>())
        assertEquals(5L, events[1].decoded<SendtoEventData>()?.id)
    }

    @Test
    fun togetherInvitedChangedAndEndedWithTheirJson() {
        val (events, retry) = parse(sample("sse-together.txt"))
        assertEquals(5000, retry)
        assertEquals(
            listOf(ServerEvent.TOGETHER_INVITED, ServerEvent.TOGETHER_CHANGED, ServerEvent.TOGETHER_ENDED),
            events.map { it.type },
        )
        assertEquals("together.invited", ServerEvent.TOGETHER_INVITED)
        assertEquals("together.changed", ServerEvent.TOGETHER_CHANGED)
        assertEquals("together.ended", ServerEvent.TOGETHER_ENDED)
        assertEquals(
            TogetherInvitedEventData(
                sessionId = 9,
                from = TogetherProfile(2, "Алекс", "grad-1", "/api/profiles/2/photo?v=3"),
                item = TogetherItem(42, "Фильм", "p/42.jpg"),
                userIds = listOf(3, 4),
            ),
            events[0].decoded<TogetherInvitedEventData>(),
        )
        assertEquals(TogetherSessionEventData(9, listOf(2, 3, 4)), events[1].decoded<TogetherSessionEventData>())
        assertEquals(TogetherSessionEventData(9, listOf(2, 3, 4)), events[2].decoded<TogetherSessionEventData>())
    }

    @Test
    fun aTogetherInvitationWithBareIdsAndMissingFieldsStillReads() {
        val bare = ServerEvent("together.invited", """{"sessionId":9,"from":2,"item":42,"userIds":[3]}""").decoded<TogetherInvitedEventData>()
        assertEquals(TogetherInvitedEventData(9, TogetherProfile(id = 2), TogetherItem(id = 42), listOf(3)), bare)
        val names = ServerEvent("together.invited", """{"sessionId":9,"from":"Алекс","item":"Фильм"}""").decoded<TogetherInvitedEventData>()
        assertEquals(TogetherInvitedEventData(9, TogetherProfile(name = "Алекс"), TogetherItem(title = "Фильм"), emptyList()), names)
        assertNull(ServerEvent("together.ended", """{"userIds":[1]}""").decoded<TogetherSessionEventData>())
    }

    @Test
    fun aPingBetweenEventsIsSkipped() {
        val (events, _) = parse("event: a\ndata: 1\n\n: ping\n\n: ping\n\nevent: b\ndata: 2\n\n")
        assertEquals(listOf("a", "b"), events.map { it.type })
        assertEquals(listOf("1", "2"), events.map { it.data })
    }

    @Test
    fun dataLinesAreJoinedWithANewline() {
        val (events, _) = parse("event: x\ndata: first\ndata: second\ndata:\ndata: last\n\n")
        assertEquals(1, events.size)
        assertEquals("first\nsecond\n\nlast", events[0].data)
    }

    @Test
    fun oneSpaceAfterTheColonIsDroppedAndNoSpaceIsFine() {
        val (events, _) = parse("event:a\ndata:{\"id\":1}\n\nevent:  b\ndata:  two spaces\n\n")
        assertEquals(listOf("a", " b"), events.map { it.type })
        assertEquals(listOf("{\"id\":1}", " two spaces"), events.map { it.data })
    }

    @Test
    fun anEventWithoutANameIsAMessageAndTheNameDoesNotCarryOver() {
        val (events, _) = parse("event: named\ndata: 1\n\ndata: 2\n\n")
        assertEquals(listOf("named", "message"), events.map { it.type })
    }

    @Test
    fun aBlankLineWithoutDataEndsNothingAndDropsTheName() {
        val (events, _) = parse("event: lonely\n\ndata: 1\n\n")
        assertEquals("the name of an event that had no data is not used for the next one", listOf("message"), events.map { it.type })
        assertEquals(listOf("1"), events.map { it.data })
    }

    @Test
    fun anEventWaitsForItsBlankLine() {
        val parser = EventStreamParser()
        assertNull(parser.feed("event: a"))
        assertNull(parser.feed("data: 1"))
        assertEquals("a", parser.feed("")?.type)
        assertNull("a second blank line ends nothing", parser.feed(""))
    }

    @Test
    fun otherFieldsAreIgnored() {
        val (events, _) = parse("id: 7\nunknown: x\nevent: a\ndata: 1\n\n")
        assertEquals(listOf("a"), events.map { it.type })
        assertEquals(listOf("1"), events.map { it.data })
    }

    @Test
    fun retryKeepsTheLastValidValue() {
        assertEquals(5000, parse("retry: 5000\n").second)
        assertEquals(2000, parse("retry: 5000\nretry: 2000\n").second)
        for (bad in listOf("retry: abc", "retry: -5", "retry: 5 000", "retry: 1.5", "retry:", "retry", "retry: 99999999999")) {
            assertEquals("$bad leaves the time as it was", 3000, parse("retry: 3000\n$bad\n").second)
        }
        assertNull("a comment is not a field", parse(": retry: 5000\n").second)
    }

    @Test
    fun multiByteTextIsRead() {
        val (events, _) = parse("event: t\ndata: {\"title\":\"Дом у дороги\"}\n\n")
        assertEquals("{\"title\":\"Дом у дороги\"}", events[0].data)
    }

    @Test
    fun dataThatIsNotTheExpectedJsonDecodesToNull() {
        assertNull(ServerEvent("sendto.offered", "not json").decoded<SendtoEventData>())
        assertNull(ServerEvent("sendto.offered", "{\"id\":\"x\"}").decoded<SendtoEventData>())
        assertNotNull(ServerEvent("sendto.offered", "{\"deviceKey\":\"k\",\"id\":1,\"more\":true}").decoded<SendtoEventData>())
    }

    // region Reconnect

    private fun waits(retryMs: Int?, count: Int): List<Long> =
        (0 until count).map { Reconnect.delay(it, retryMs).inWholeSeconds }

    @Test
    fun theWaitsDoubleFromOneSecondUpToAMinute() {
        assertEquals(listOf(1L, 2, 4, 8, 16, 32, 60, 60), waits(null, 8))
    }

    @Test
    fun theStreamsOwnRetryIsTheFirstWait() {
        assertEquals(listOf(5L, 10, 20, 40, 60, 60), waits(5000, 6))
    }

    @Test
    fun aRetryOfZeroOrLessIsNotUsedAndAHugeOneIsCapped() {
        assertEquals(1.seconds, Reconnect.delay(0, 0))
        assertEquals(2.seconds, Reconnect.delay(1, -10))
        assertEquals(60.seconds, Reconnect.delay(0, 600_000))
        assertEquals(60.seconds, Reconnect.delay(0, Int.MAX_VALUE))
    }

    @Test
    fun noCountIsTooBigAndNoneIsTooSmall() {
        assertEquals(60.seconds, Reconnect.delay(1_000_000, null))
        assertEquals(1.seconds, Reconnect.delay(-3, null))
    }

    // endregion
}
