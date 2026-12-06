package app.antresol.core.events

import app.antresol.core.api.AntresolClient
import app.antresol.core.api.ServerLanguage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.SocketPolicy
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.IOException
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import kotlin.concurrent.thread
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds

/**
 * The reconnecting reader against a mock server. The waits between connections run in the test's virtual time
 * (`runTest`), the connections themselves are real sockets.
 */
class EventStreamTest {
    private lateinit var server: MockWebServer
    private val unauthorized = CopyOnWriteArrayList<String>()
    private val connected = AtomicInteger()
    private val waits = CopyOnWriteArrayList<Duration>()

    @Before
    fun setUp() {
        server = MockWebServer().apply { start() }
    }

    @After
    fun tearDown() = server.shutdown()

    private fun client(token: String? = "tok") = AntresolClient(
        baseUrl = server.url("/").toString(),
        language = { ServerLanguage.RU },
        token = token,
        onUnauthorized = { unauthorized += it },
    )

    private fun offer(id: Int) = "event: sendto.offered\ndata: {\"deviceKey\":\"k\",\"id\":$id}\n\n"

    private fun stream(body: String) = MockResponse()
        .setHeader("Content-Type", "text/event-stream")
        .setHeader("Cache-Control", "no-cache")
        .setBody(body)

    /** A stream the server cuts: it promised more than it wrote, so the client sees the connection break. */
    private fun broken(body: String) = stream(body)
        .setHeader("Content-Length", body.length + 1000)
        .setSocketPolicy(SocketPolicy.DISCONNECT_AT_END)

    private fun refused(code: Int = 503) = MockResponse().setResponseCode(code)

    private fun TestScope.collecting(
        client: AntresolClient,
        events: MutableList<ServerEvent>,
    ) = launch {
        EventStream.start(
            client,
            onConnected = { connected.incrementAndGet() },
            sleep = { waits += it; delay(it) },
        ).collect { events += it }
    }

    /** Waits in real time for [condition] (the sockets are real); the virtual clock does not move meanwhile. */
    private suspend fun awaitReal(what: String, condition: () -> Boolean) = withContext(Dispatchers.Default) {
        val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(20)
        while (!condition()) {
            check(System.nanoTime() < deadline) { "timed out waiting for $what (requests ${server.requestCount}, waits $waits)" }
            delay(5)
        }
    }

    private fun ids(events: List<ServerEvent>) = events.mapNotNull { it.decoded<SendtoEventData>()?.id }

    @Test
    fun eventsArriveWithTheTokenTheLanguageAndAnAcceptOfAnEventStream() = runTest {
        server.enqueue(stream("retry: 5000\n: connected\n\n${offer(5)}: ping\n\n"))
        val events = CopyOnWriteArrayList<ServerEvent>()
        val job = collecting(client(), events)
        awaitReal("the offer") { events.isNotEmpty() }
        job.cancelAndJoin()

        val request = server.takeRequest()
        assertEquals("GET", request.method)
        assertEquals("/api/events?lang=ru", request.path)
        assertEquals("Bearer tok", request.getHeader("Authorization"))
        assertEquals("text/event-stream", request.getHeader("Accept"))
        assertEquals("ru", request.getHeader("Accept-Language"))
        assertEquals(listOf(ServerEvent.SENDTO_OFFERED), events.map { it.type })
        assertEquals(listOf(5L), ids(events))
        assertEquals(1, connected.get())
    }

    @Test
    fun aStreamTheServerCutIsConnectedAgainAfterItsRetryTime() = runTest {
        server.enqueue(broken("retry: 5000\n${offer(1)}"))
        server.enqueue(stream(offer(2)))
        val events = CopyOnWriteArrayList<ServerEvent>()
        val job = collecting(client(), events)
        awaitReal("both offers and the wait after the second stream") { events.size == 2 && waits.size >= 2 }
        job.cancelAndJoin()
        assertEquals(listOf(1L, 2L), ids(events))
        assertEquals("the stream's retry: after each of the two connections", listOf(5L, 5L), waits.take(2).map { it.inWholeSeconds })
        assertEquals("the virtual clock moved by the waits, the real one did not", waits.sumOf { it.inWholeMilliseconds }, currentTime)
        assertEquals(2, connected.get())
    }

    @Test
    fun networkLostForTenMinutesBacksOffToAMinuteAndStartsOverAfterAConnection() = runTest {
        // Review focus 4: connected, then 14 refused attempts (the network is gone), then it is back, then lost again.
        server.enqueue(broken("retry: 5000\n${offer(1)}"))
        repeat(14) { server.enqueue(refused()) }
        server.enqueue(stream(offer(2)))
        server.enqueue(refused())
        val events = CopyOnWriteArrayList<ServerEvent>()
        val job = collecting(client(), events)
        awaitReal("the second offer and the wait after the next refusal") { waits.size >= 17 }
        job.cancelAndJoin()

        val seconds = waits.map { it.inWholeSeconds }
        // after the first stream 5 s, then 10, 20, 40, 60 and 60 …: nothing is asked for more often than once a minute
        assertEquals(listOf(5L, 10, 20, 40) + List(11) { 60L }, seconds.take(15))
        assertTrue("ten minutes pass with a few attempts", seconds.take(15).sum() > 600)
        // the connection made after the outage starts the count again: 5 s, 10 s
        assertEquals(listOf(5L, 10L), seconds.drop(15).take(2))
        assertEquals(listOf(1L, 2L), ids(events))
        assertEquals("a refused attempt is not a connection", 2, connected.get())
    }

    @Test
    fun withoutARetryTheWaitsStartAtOneSecondAndTheCountResetsAfterAConnection() = runTest {
        server.enqueue(refused())
        server.enqueue(refused())
        server.enqueue(refused())
        server.enqueue(stream(""))
        server.enqueue(refused())
        val job = collecting(client(), CopyOnWriteArrayList())
        awaitReal("the waits") { waits.size >= 5 }
        job.cancelAndJoin()
        assertEquals(listOf(1L, 2L, 4L, 1L, 2L), waits.take(5).map { it.inWholeSeconds })
    }

    @Test
    fun anUnauthorizedAnswerGoesToTheClientsOnUnauthorizedAndEndsTheStream() = runTest {
        server.enqueue(refused(401))
        server.enqueue(stream(offer(3))) // never asked for: the refused token is not sent again
        val job = collecting(client(), CopyOnWriteArrayList())
        job.join() // the flow completes by itself
        assertTrue("it ended, it was not cancelled", job.isCompleted && !job.isCancelled)
        assertEquals("the token that failed, once", listOf("tok"), unauthorized.toList())
        assertEquals(1, server.requestCount)
        assertEquals("and nothing was waited for", 0, waits.size)
        assertEquals(0, connected.get())
        withContext(Dispatchers.Default) { delay(200) }
        assertEquals("no later request", 1, server.requestCount)
    }

    @Test
    fun anUnauthorizedAnswerAfterAConnectionEndsTheStreamToo() = runTest {
        server.enqueue(stream("retry: 1000\n${offer(1)}"))
        server.enqueue(refused(401))
        server.enqueue(stream(offer(2)))
        val events = CopyOnWriteArrayList<ServerEvent>()
        val job = collecting(client(), events)
        job.join()
        assertEquals(listOf(1L), ids(events))
        assertEquals(listOf("tok"), unauthorized.toList())
        assertEquals(2, server.requestCount)
        assertEquals(1, waits.size) // the one wait between the clean end and the refused attempt
    }

    @Test
    fun theOwnerStartsANewStreamAfterA401() = runTest {
        server.enqueue(refused(401))
        server.enqueue(stream(offer(5)))
        val client = client("old")
        collecting(client, CopyOnWriteArrayList()).join()
        assertEquals(listOf("old"), unauthorized.toList())
        client.token = "new"
        val events = CopyOnWriteArrayList<ServerEvent>()
        val job = collecting(client, events)
        awaitReal("the offer") { events.isNotEmpty() }
        job.cancelAndJoin()
        assertEquals("Bearer old", server.takeRequest().getHeader("Authorization"))
        assertEquals("Bearer new", server.takeRequest().getHeader("Authorization"))
        assertEquals(listOf(5L), ids(events))
    }

    @Test
    fun otherFailuresAreNotReportedAsUnauthorized() = runTest {
        server.enqueue(refused(500))
        server.enqueue(refused(403))
        server.enqueue(refused(404))
        val job = collecting(client(), CopyOnWriteArrayList())
        awaitReal("the waits") { waits.size >= 3 }
        job.cancelAndJoin()
        assertTrue(unauthorized.isEmpty())
        assertEquals(listOf(1L, 2L, 4L), waits.take(3).map { it.inWholeSeconds })
    }

    @Test
    fun a200ThatIsNotAnEventStreamIsAFailure() = runTest {
        server.enqueue(MockResponse().setHeader("Content-Type", "text/html").setBody("<html>sign in to the network</html>"))
        server.enqueue(stream(offer(4)))
        val events = CopyOnWriteArrayList<ServerEvent>()
        val job = collecting(client(), events)
        awaitReal("the offer") { events.isNotEmpty() }
        job.cancelAndJoin()
        assertEquals(1, connected.get())
        assertEquals(1L, waits.first().inWholeSeconds)
        assertEquals(listOf(4L), ids(events))
    }

    @Test
    fun aHalfEventLostWithTheConnectionIsNotDelivered() = runTest {
        server.enqueue(broken("event: sendto.offered\ndata: {\"deviceKey\":\"k\","))
        server.enqueue(stream(offer(9)))
        val events = CopyOnWriteArrayList<ServerEvent>()
        val job = collecting(client(), events)
        awaitReal("the offer") { events.isNotEmpty() }
        job.cancelAndJoin()
        assertEquals(listOf(9L), ids(events))
    }

    @Test
    fun withoutATokenNothingIsSentAndTheStreamWaits() = runTest {
        val job = collecting(client(token = null), CopyOnWriteArrayList())
        awaitReal("the waits") { waits.size >= 3 }
        job.cancelAndJoin()
        assertEquals(0, server.requestCount)
        assertEquals(listOf(1L, 2L, 4L), waits.take(3).map { it.inWholeSeconds })
    }

    @Test
    fun theTokenOfEachConnectionIsTheClientsTokenAtThatMoment() = runTest {
        server.enqueue(stream("retry: 1000\n${offer(1)}"))
        server.enqueue(stream(offer(2)))
        val client = client("first")
        val events = CopyOnWriteArrayList<ServerEvent>()
        val job = launch {
            EventStream.start(client, sleep = { client.token = "second"; delay(it) }).collect { events += it }
        }
        awaitReal("both offers") { events.size == 2 }
        job.cancelAndJoin()
        assertEquals("Bearer first", server.takeRequest().getHeader("Authorization"))
        assertEquals("Bearer second", server.takeRequest().getHeader("Authorization"))
    }

    @Test
    fun aCancelRightAfterStartStillClosesTheConnection() = runTest(UnconfinedTestDispatcher(), timeout = 60.seconds) {
        // The collector is started and cancelled at once, at every distance from a few microseconds to a few
        // milliseconds: before the call exists, while it connects, while it reads. A cancel that is missed leaves a
        // stream that the server never ends, so cancelAndJoin() would not return; and every connection the
        // server saw must be seen closed by the client.
        HoldingServer().use { holding ->
            val client = AntresolClient(baseUrl = "http://127.0.0.1:${holding.port}", token = "tok")
            repeat(120) { round ->
                val job = launch { EventStream.start(client, sleep = { delay(it) }).collect {} }
                if (round % 4 != 0) withContext(Dispatchers.Default) { delay((round % 4).toLong()) }
                job.cancelAndJoin()
            }
            awaitReal("the server to see every connection closed") { holding.closedByClient.get() == holding.accepted.get() }
            assertTrue("some connections were made", holding.accepted.get() > 0)
        }
    }

    @Test
    fun whenTheCollectorLeavesTheOpenCallIsClosedAndNothingIsSentAgain() = runTest {
        // the server answers and then says nothing: the client sits in a blocking read
        HoldingServer().use { holding ->
            val client = AntresolClient(baseUrl = "http://127.0.0.1:${holding.port}", token = "tok")
            val job = launch {
                EventStream.start(client, onConnected = { connected.incrementAndGet() }, sleep = { waits += it; delay(it) }).collect {}
            }
            awaitReal("the connection") { connected.get() == 1 }
            job.cancelAndJoin() // returns only if the blocked read was cut
            awaitReal("the server to see the client leave") { holding.closedByClient.get() == 1 }
            withContext(Dispatchers.Default) { delay(300) }
            assertEquals("no second connection", 1, holding.accepted.get())
            assertEquals("it did not wait for another try", 0, waits.size)
        }
    }
}

/**
 * A server that answers `200 text/event-stream` with its opening and then keeps the connection open until the
 * client closes it (MockWebServer cannot stall a body without sleeping a thread it never wakes).
 */
private class HoldingServer : AutoCloseable {
    private val socket = ServerSocket(0, 50, InetAddress.getByName("127.0.0.1"))
    val port: Int get() = socket.localPort
    val accepted = AtomicInteger()
    val closedByClient = AtomicInteger()

    init {
        thread(isDaemon = true) {
            while (true) {
                val connection = try {
                    socket.accept()
                } catch (_: IOException) {
                    break
                }
                accepted.incrementAndGet()
                thread(isDaemon = true) { hold(connection) }
            }
        }
    }

    private fun hold(connection: Socket) {
        connection.use {
            try {
                val input = connection.getInputStream()
                val request = StringBuilder()
                while (!request.endsWith("\r\n\r\n")) {
                    val b = input.read()
                    if (b < 0) {
                        closedByClient.incrementAndGet()
                        return@use
                    }
                    request.append(b.toChar())
                }
                connection.getOutputStream().apply {
                    write("HTTP/1.1 200 OK\r\nContent-Type: text/event-stream\r\nConnection: close\r\n\r\nretry: 5000\n: connected\n\n".toByteArray())
                    flush()
                }
                if (input.read() < 0) closedByClient.incrementAndGet()
            } catch (_: IOException) {
                closedByClient.incrementAndGet()
            }
        }
    }

    override fun close() = socket.close()
}
