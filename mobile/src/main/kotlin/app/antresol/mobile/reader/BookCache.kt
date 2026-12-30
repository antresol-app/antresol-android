package app.antresol.mobile.reader

import app.antresol.core.api.AntresolClient
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.security.MessageDigest

/** The most the cached books of all servers take together; the least recently opened go first. */
internal const val MAX_CACHED_BOOK_BYTES = 500L * 1024 * 1024

/** A download not written to for this long was left by a process that was killed. */
private const val STALE_PART_MS = 60L * 60 * 1000

/** What the readers keep: PDFs, and the text books of the page reader. */
private val CACHED_BOOKS = setOf("pdf", "book")

/** File ids are per server: each server gets its own cache folder under [books]. */
internal fun serverBooks(books: File, baseUrl: String): File =
    File(books, MessageDigest.getInstance("SHA-1").digest(baseUrl.toByteArray()).joinToString("") { "%02x".format(it) }.take(16))

/**
 * Downloads [fileId] with the session's token in the request's header into a temporary file of its own and then moves it
 * to [target]; a partial download never replaces a good copy.
 */
internal suspend fun downloadBook(client: AntresolClient, fileId: Long, target: File) {
    val dir = requireNotNull(target.parentFile)
    val partial = withContext(Dispatchers.IO) {
        dir.mkdirs()
        File.createTempFile("book-$fileId-", ".part", dir)
    }
    try {
        client.download(fileId, partial)
        withContext(Dispatchers.IO) {
            target.delete()
            if (!partial.renameTo(target)) throw IOException("Could not store the book")
        }
    } finally {
        withContext(NonCancellable + Dispatchers.IO) { partial.delete() }
    }
}

/** True when [target] is the whole file the server has ([size] bytes, or unknown). */
internal fun isCached(target: File, size: Long): Boolean = target.length() > 0 && (size <= 0 || target.length() == size)

/**
 * Deletes what an interrupted download left, then the least recently opened books under [books] (a folder per server)
 * until the rest take at most [maxBytes]. A copy counts as opened when its modified time was set (on download and on every open). [keep],
 * the book being opened, is never deleted. A file that cannot be deleted is left; nothing here may fail the reader.
 */
internal fun pruneBookCache(books: File, keep: File, maxBytes: Long = MAX_CACHED_BOOK_BYTES) {
    runCatching {
        val stale = System.currentTimeMillis() - STALE_PART_MS
        books.walkTopDown().filter { it.isFile && it.extension == "part" && it.lastModified() < stale }.forEach { it.delete() }
        val files = books.walkTopDown().filter { it.isFile && it.extension in CACHED_BOOKS }.sortedBy { it.lastModified() }.toList()
        var total = files.sumOf { it.length() }
        for (file in files) {
            if (total <= maxBytes) break
            if (file == keep) continue
            val size = file.length()
            if (file.delete()) total -= size
        }
    }
}
