package app.antresol.core.reading

import app.antresol.core.api.AntresolClient
import app.antresol.core.api.ApiException
import app.antresol.core.api.attempt
import app.antresol.core.model.Progress
import app.antresol.core.model.ProgressUpdate
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.Serializable

/** A place this device has read to that the server may not have yet, and the server's place it was read on from. */
@Serializable
data class UnsentPlace(
    val locator: String,
    val fraction: Double,
    /** The server's place as this device knew it then: its locator and when it was saved. */
    val seenLocator: String = "",
    val seenAt: String? = null,
    /** The locator last put on the wire: it may have arrived with no answer. */
    val sentLocator: String? = null,
)

/**
 * The unsent places of one profile, by book. An implementation keeps them over the process: what could not be sent goes
 * later. There is one instance per profile, shared by its readers.
 */
abstract class UnsentPlaces {
    abstract fun load(bookId: Long): UnsentPlace?
    abstract fun save(bookId: Long, place: UnsentPlace)
    abstract fun remove(bookId: Long)
    abstract fun books(): List<Long>

    /** Held while a place is checked against the server and sent: one at a time. */
    internal val lock = Mutex()

    /** The locator last put on the wire for each book by this process. */
    internal val sent = HashMap<Long, String>()
}

/**
 * The one way a reader's place reaches the server, so this device never puts an older place over a newer one of another:
 * it remembers the server's place as it last knew it (the locator and when it was saved), and before every write asks
 * whether the server still has it. When it does not, another device has read on: nothing is written and [onNewer] hears
 * of the server's place.
 */
class ServerPlace(
    private val bookId: Long,
    private val places: UnsentPlaces,
    private val ask: suspend () -> Progress,
    private val send: suspend (ProgressUpdate) -> Unit,
) {
    /** The server holds a newer place of another device: what was unsent is gone, and the reader should go there. */
    var onNewer: (Progress) -> Unit = {}

    private var known = Progress()

    /** What an earlier reader could not send and is still worth sending, or null. */
    val unsent: ProgressUpdate? get() = places.load(bookId)?.let { ProgressUpdate.reader(it.locator, it.fraction) }

    /**
     * The book opens, the server holding [server]. Gives the place to open at: the one left unsent here if the server has
     * not moved since it was read, else [server]'s.
     */
    fun opened(server: Progress): Progress {
        known = server
        val left = places.load(bookId) ?: return server
        val seen = Progress(locator = left.seenLocator, updatedAt = left.seenAt)
        if (server.locator == left.locator || server.movedSince(seen, left.sentLocator ?: places.sent[bookId])) {
            places.remove(bookId)
            return server
        }
        return server.copy(locator = left.locator, fraction = left.fraction, finished = false)
    }

    /** Sends what an earlier reader could not. */
    suspend fun sendUnsent() {
        unsent?.let { write(it) }
    }

    /** The reader moved: [update] is kept until the server has it. */
    fun keep(update: ProgressUpdate) {
        val locator = update.locator ?: return
        places.save(bookId, UnsentPlace(locator, update.fraction ?: 0.0, known.locator, known.updatedAt, places.sent[bookId]))
    }

    /** Sends [update] unless another device has moved on. Throws when the server cannot be asked or written. */
    suspend fun write(update: ProgressUpdate) = places.lock.withLock {
        val locator = update.locator ?: return@withLock
        val server = ask()
        if (server.locator == locator) {
            known = server
        } else {
            if (server.movedSince(known, places.sent[bookId])) return@withLock newer(server)
            places.sent[bookId] = locator
            places.load(bookId)?.let { places.save(bookId, it.copy(sentLocator = locator)) }
            send(update)
            known = Progress(locator = locator)
        }
        // It is there; what was read meanwhile stays, as read on from here.
        val left = places.load(bookId) ?: return@withLock
        if (left.locator == locator) {
            places.remove(bookId)
        } else {
            places.save(bookId, left.copy(seenLocator = known.locator, seenAt = known.updatedAt))
        }
    }

    /** A reader left open is back: has another device read on? A server that does not answer is asked again before a write. */
    suspend fun check() = places.lock.withLock {
        val server = attempt { ask() } ?: return@withLock
        if (server.locator != places.load(bookId)?.locator && server.movedSince(known, places.sent[bookId])) {
            newer(server)
        } else {
            known = server
        }
    }

    private fun newer(server: Progress) {
        known = server
        places.remove(bookId)
        places.sent.remove(bookId)
        onNewer(server)
    }

    private fun Progress.movedSince(seen: Progress, sent: String?): Boolean =
        locator != sent && (locator != seen.locator || (seen.updatedAt != null && updatedAt != seen.updatedAt))
}

/** The [ServerPlace] of [bookId] for the profile [client] is pinned to. */
fun serverPlace(client: AntresolClient, bookId: Long, places: UnsentPlaces) =
    ServerPlace(bookId, places, ask = { client.progress(bookId) }, send = { client.saveProgress(bookId, it) })

/**
 * Sends what earlier readers could not (the server was out of reach): each book's place, unless another device has read on
 * since. What still cannot be sent stays for the next time; a book the server no longer has is forgotten.
 */
suspend fun sendUnsentPlaces(client: AntresolClient, places: UnsentPlaces) {
    for (bookId in places.books()) {
        val place = serverPlace(client, bookId, places)
        attempt {
            try {
                place.opened(client.progress(bookId))
                place.sendUnsent()
            } catch (e: ApiException) {
                if (e.isNotFound) places.remove(bookId)
                throw e
            }
        }
    }
}
