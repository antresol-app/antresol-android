package app.antresol.core.events

import app.antresol.core.api.AntresolClient
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.channels.ProducerScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.Request
import okhttp3.Response
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlin.time.Duration

/**
 * The server's event stream (`GET /api/events?lang=`, Bearer only) as the apps read it: server-sent events read
 * line by line from OkHttp's `body.source()`, no new dependency.
 *
 * [start] connects and, when the connection ends or fails, waits [Reconnect.delay] (the stream's own `retry:`, or
 * 1, 2, 4 … at most 60 s) and connects again; a connection that was made starts the count again. It runs while
 * somebody collects: cancel the collecting coroutine (the app is not on screen any more) and the call is closed
 * and nothing is sent again.
 *
 * Each connection reads the client's token and language at that moment, so a profile that changed the token
 * meanwhile is heard as itself. A `401` goes to the client's own `onUnauthorized` with the token that was sent
 * (the session manager decides whether the profile is gone) and the flow then **completes**: a token the server
 * refused is never sent again. Its owner starts a new stream when it has a session. A `200` that is not
 * `text/event-stream` (a captive portal's page) is a failure, not a connection.
 *
 * A cancel always closes the call: the watcher that does it starts at once (not dispatched later, so a cancel that
 * comes before it ran is not missed), and the read loop checks for a cancel at every line, so even a missed one
 * is bounded by the server's next ping.
 */
object EventStream {
    /** A silent connection (the server beats every 25 s) is taken as lost after three beats. */
    const val IDLE_TIMEOUT_SEC = 75L

    /**
     * @param onConnected runs after every connection that was made, the first one too: an offer sent while the
     *   stream was down (or before it first came up) is missed, so the app asks for the pending one here.
     * @param sleep the wait between connections (replaced in tests).
     */
    fun start(
        client: AntresolClient,
        onConnected: () -> Unit = {},
        sleep: suspend (Duration) -> Unit = { delay(it) },
    ): Flow<ServerEvent> = channelFlow {
        // No overall limit on the call; a silent stream is cut by the read timeout.
        val http = client.httpClient.newBuilder()
            .readTimeout(IDLE_TIMEOUT_SEC, TimeUnit.SECONDS)
            .callTimeout(0, TimeUnit.SECONDS)
            .build()
        val pace = Pace()
        while (true) {
            try {
                withContext(Dispatchers.IO) {
                    val sentToken = client.token ?: throw NotSignedIn()
                    val call = http.newCall(request(client, sentToken))
                    // A blocking read does not see the coroutine's cancellation: closing the call does.
                    val closer = launch(start = CoroutineStart.UNDISPATCHED) {
                        try {
                            awaitCancellation()
                        } finally {
                            call.cancel()
                        }
                    }
                    try {
                        call.execute().use { response ->
                            requireEventStream(response, sentToken)
                            pace.attempt = 0 // a connection was made: the next failure waits the short time again
                            onConnected()
                            read(response, pace)
                        }
                    } finally {
                        closer.cancel()
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Unauthorized) {
                // The token is refused: say so and stop. Asking again with it helps nobody; the owner decides
                // (through the usual onUnauthorized) and starts a new stream if it can.
                client.reportUnauthorized(e.token)
                return@channelFlow
            } catch (_: Exception) {
                // The network, the server, the stream: all the same to the listener, try again.
            }
            // A cancel that cut the read comes out as the read's own IOException: it is no failure to wait after.
            ensureActive()
            sleep(Reconnect.delay(pace.attempt, pace.retryMs))
            pace.attempt++
        }
    }

    private fun request(client: AntresolClient, token: String): Request =
        Request.Builder()
            .url(client.urls.events(client.serverLanguage))
            .get()
            .header("Authorization", "Bearer $token")
            .header("Accept", "text/event-stream")
            .header("Cache-Control", "no-cache")
            .build()

    private fun requireEventStream(response: Response, sentToken: String) {
        if (response.code == 401) throw Unauthorized(sentToken)
        if (response.code != 200) throw IOException("HTTP ${response.code}")
        val type = response.header("Content-Type").orEmpty()
        if (!type.startsWith("text/event-stream", ignoreCase = true)) throw IOException("Not an event stream: $type")
    }

    /**
     * Reads the stream to its end into the flow. The parser is the connection's own (half an event is lost
     * with it), the `retry:` it sets goes to [pace] at once, so a connection that breaks later keeps it.
     * Lines end with `\n` or `\r\n` (`readUtf8Line`).
     */
    private suspend fun ProducerScope<ServerEvent>.read(response: Response, pace: Pace) {
        val source = (response.body ?: throw IOException("Empty response")).source()
        val parser = EventStreamParser()
        while (true) {
            val line = source.readUtf8Line() ?: break
            currentCoroutineContext().ensureActive()
            val event = parser.feed(line)
            parser.retryMs?.let { pace.retryMs = it }
            if (event != null) send(event)
        }
    }

    /** What the next wait is made of: the failed attempts since the last connection, and the stream's `retry:`. */
    private class Pace {
        var attempt = 0
        var retryMs: Int? = null
    }

    private class Unauthorized(val token: String) : IOException("HTTP 401")

    private class NotSignedIn : IOException("No token")
}
