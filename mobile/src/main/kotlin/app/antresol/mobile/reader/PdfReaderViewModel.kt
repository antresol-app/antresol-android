package app.antresol.mobile.reader

import android.graphics.Bitmap
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import androidx.compose.ui.graphics.toArgb
import androidx.lifecycle.viewModelScope
import app.antresol.core.api.AntresolClient
import app.antresol.core.playback.PendingWrites
import app.antresol.core.reading.ComicProgress
import app.antresol.core.reading.PageProgressSaver
import app.antresol.ui.LoadState
import app.antresol.ui.LoadViewModel
import app.antresol.ui.theme.AntresolColors
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.Closeable
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import java.util.concurrent.atomic.AtomicReference

/** An open PDF: page sizes in points and on-demand rendering (PdfRenderer allows one page at a time). */
class PdfDocument internal constructor(
    private val descriptor: ParcelFileDescriptor,
    private val renderer: PdfRenderer,
    /** `width / height` of every page. */
    val aspectRatios: List<Float>,
) : Closeable {
    private val lock = Mutex()
    private var closed = false

    val pageCount: Int get() = aspectRatios.size

    /**
     * The last few rendered pages (most recently used last), so scrolling back a page does not render
     * it again: as many as [pdfCachedPages] allows. Evicted bitmaps are left to the garbage
     * collector: a page still on screen may be drawing one.
     */
    private val rendered = LinkedHashMap<Pair<Int, Int>, Bitmap>(4, 0.75f, true)

    private val heapBytes = Runtime.getRuntime().maxMemory()

    /** The most pixels of a page here, see [pdfMaxPagePixels]. */
    private val maxPagePixels = pdfMaxPagePixels(heapBytes)

    /** Renders page [index] [widthPx] wide on white (smaller when the page would be over [maxPagePixels]). */
    suspend fun render(index: Int, widthPx: Int): Bitmap? = withContext(Dispatchers.IO) {
        lock.withLock {
            if (closed) return@withLock null
            rendered[index to widthPx]?.let { return@withLock it }
            renderer.openPage(index).use { page ->
                val (width, height) = pdfRenderSize(page.width, page.height, widthPx, maxPagePixels)
                Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888).also { bitmap ->
                    bitmap.eraseColor(AntresolColors.Paper.toArgb())
                    page.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                    rendered[index to widthPx] = bitmap
                    val keep = pdfCachedPages(heapBytes, rendered.values.maxOf { it.allocationByteCount.toLong() })
                    val eldest = rendered.keys.iterator()
                    while (rendered.size > keep && eldest.hasNext()) {
                        eldest.next()
                        eldest.remove()
                    }
                }
            }
        }
    }

    /**
     * Closes the renderer once no page render is running (PdfRenderer throws when closed with a page
     * open). Never throws: it runs on the app scope after the reader is gone.
     */
    suspend fun closeSafely() = withContext(Dispatchers.IO) {
        lock.withLock {
            if (closed) return@withLock
            closed = true
            rendered.clear()
            runCatching { renderer.close() }
            runCatching { descriptor.close() }
        }
    }

    /** Closes at once; only for a document nobody else has seen yet (the reader closed while it was opened). */
    override fun close() {
        if (closed) return
        closed = true
        runCatching { renderer.close() }
        runCatching { descriptor.close() }
    }

    companion object {
        /** Opens [file] and reads the size of every page; closes everything again when it cannot (a damaged file). */
        internal fun open(file: File, rendererOf: (ParcelFileDescriptor) -> PdfRenderer = ::PdfRenderer): PdfDocument {
            val descriptor = ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
            var renderer: PdfRenderer? = null
            try {
                val opened = rendererOf(descriptor).also { renderer = it }
                val ratios = List(opened.pageCount) { index ->
                    opened.openPage(index).use { page -> page.width.toFloat() / page.height.coerceAtLeast(1) }
                }
                return PdfDocument(descriptor, opened, ratios)
            } catch (e: Throwable) {
                runCatching { renderer?.close() }
                runCatching { descriptor.close() }
                throw e
            }
        }
    }
}

/** The widest a PDF page is rendered. */
private const val MAX_PAGE_WIDTH_PX = 2_400

/** How wide a page is rendered that is shown [widthPx] wide and zoomed [scale] times. */
internal fun pdfZoomWidth(widthPx: Int, scale: Float): Int = (widthPx * scale).toInt().coerceIn(widthPx, maxOf(widthPx, MAX_PAGE_WIDTH_PX))

/** The most pixels of one rendered PDF page on a small heap: 16 MB as ARGB_8888. */
internal const val MAX_PAGE_PIXELS = 4_000_000

/**
 * The most pixels of one rendered PDF page for an app heap of [heapBytes]: an eighth of the heap as
 * ARGB_8888, never under [MAX_PAGE_PIXELS]. An A4 page at the full [MAX_PAGE_WIDTH_PX] is 2400×3396,
 * 8.15 MP or 32.6 MB: a 256 MB heap (what phones and tablets give an app) allows 8.39 MP, so it is
 * rendered whole; 192 MB gives 6.3 MP (A4 2108 px wide), 128 MB 4.2 MP (1721 px). The bitmap is
 * outside the Java heap (Android 8 on), the heap only tells how much memory the device has to spare.
 */
internal fun pdfMaxPagePixels(heapBytes: Long): Int = (heapBytes / 8 / 4).coerceIn(MAX_PAGE_PIXELS.toLong(), Int.MAX_VALUE.toLong()).toInt()

/**
 * How many rendered pages of [pageBytes] each are kept for an app heap of [heapBytes]: what fits a
 * quarter of the heap, one to three. So two of the pages cut by [pdfMaxPagePixels] or just under it
 * (A4 at 2400 px on a 256 MB heap: 65 MB), three of anything smaller (a phone's 1080 px page is
 * 6.6 MB) and of the largest pages from 384 MB on.
 */
internal fun pdfCachedPages(heapBytes: Long, pageBytes: Long): Int = (heapBytes / 4 / pageBytes.coerceAtLeast(1)).coerceIn(1, 3).toInt()

/**
 * The bitmap size of a [pageWidth] by [pageHeight] page (points) drawn [widthPx] wide: the page's
 * shape, at most [MAX_PAGE_WIDTH_PX] wide and at most [maxPixels] in all.
 */
internal fun pdfRenderSize(pageWidth: Int, pageHeight: Int, widthPx: Int, maxPixels: Int = MAX_PAGE_PIXELS): Pair<Int, Int> {
    val aspect = pageHeight.coerceAtLeast(1).toDouble() / pageWidth.coerceAtLeast(1)
    val widest = Math.sqrt(maxPixels / aspect).toInt()
    val width = widthPx.coerceAtMost(MAX_PAGE_WIDTH_PX).coerceAtMost(widest).coerceAtLeast(1)
    return width to (width * aspect).toInt().coerceAtLeast(1)
}

/** The most the cached PDFs of all servers take together; the least recently opened go first. */
internal const val MAX_CACHED_PDF_BYTES = 500L * 1024 * 1024

/**
 * Deletes the least recently opened PDFs under [books] (a folder per server) until the rest take at most
 * [maxBytes]. A copy counts as opened when its modified time was set (on download and on every open). [keep],
 * the book being opened, is never deleted. A file that cannot be deleted is left; nothing here may fail the reader.
 */
internal fun prunePdfCache(books: File, keep: File, maxBytes: Long = MAX_CACHED_PDF_BYTES) {
    runCatching {
        val pdfs = books.walkTopDown().filter { it.isFile && it.extension == "pdf" }.sortedBy { it.lastModified() }.toList()
        var total = pdfs.sumOf { it.length() }
        for (file in pdfs) {
            if (total <= maxBytes) break
            if (file == keep) continue
            val size = file.length()
            if (file.delete()) total -= size
        }
    }
}

/** A book ready to read in the PDF reader. */
data class PdfBook(val bookId: Long, val title: String, val document: PdfDocument, val startPage: Int)

/**
 * Downloads a book's PDF (`/api/stream/{fileId}` with the Bearer header) into the cache, opens it
 * with [PdfRenderer], and saves the page as `page:<n>` like the comic reader. [client] should be
 * pinned to the profile that opened the book (the final save may run after a profile switch);
 * the final save is tracked in [pendingWrites] so the book page refreshes after it.
 */
class PdfReaderViewModel(
    private val client: AntresolClient,
    private val appScope: CoroutineScope,
    private val pendingWrites: PendingWrites,
    cacheDir: File,
    private val bookId: Long,
    fromStart: Boolean,
    openPdf: (File) -> PdfDocument = { PdfDocument.open(it) },
) : LoadViewModel<PdfBook>(fetch = { open(client, File(cacheDir, "books"), bookId, fromStart, openPdf) }) {
    private val saver = PageProgressSaver(viewModelScope, appScope, pendingWrites, SAVE_DELAY_MS) { client.saveProgress(bookId, it) }

    fun onPage(index: Int, total: Int) = saver.onPage(index, total)

    override fun onCleared() {
        val book = (state as? LoadState.Ready)?.value ?: return
        saver.close { book.document.closeSafely() }
    }

    companion object {
        private const val SAVE_DELAY_MS = 1_500L

        private suspend fun open(client: AntresolClient, dir: File, bookId: Long, fromStart: Boolean, openPdf: (File) -> PdfDocument): PdfBook {
            // Kept here from the moment it is open: a reader closed meanwhile never gets it, so it is closed here.
            val opened = AtomicReference<PdfDocument?>()
            try {
                return read(client, dir, bookId, fromStart) { file -> openPdf(file).also(opened::set) }
            } catch (e: Throwable) {
                opened.get()?.close()
                throw e
            }
        }

        private suspend fun read(client: AntresolClient, dir: File, bookId: Long, fromStart: Boolean, openPdf: (File) -> PdfDocument): PdfBook {
            val book = client.book(bookId)
            val pdf = book.files.firstOrNull { it.format.equals("PDF", ignoreCase = true) } ?: throw NothingToReadException()
            val serverDir = File(dir, serverFolder(client.baseUrl))
            val document = openCached(client, serverDir, pdf.id, pdf.size, openPdf)
            withContext(Dispatchers.IO) { prunePdfCache(dir, keep = File(serverDir, "${pdf.id}.pdf")) }
            val progress = book.progress
            return PdfBook(
                bookId = bookId,
                title = book.card.title,
                document = document,
                startPage = if (fromStart) 0 else ComicProgress.startPage(progress?.locator, progress?.finished == true, document.pageCount),
            )
        }

        /** File ids are per server: each server gets its own cache folder. */
        private fun serverFolder(baseUrl: String): String =
            MessageDigest.getInstance("SHA-1").digest(baseUrl.toByteArray()).joinToString("") { "%02x".format(it) }.take(16)

        /**
         * Opens the cached copy of [fileId], downloading it when missing, of another size than the
         * server reports (the file was replaced), or unreadable (a corrupt copy is fetched again once).
         */
        private suspend fun openCached(client: AntresolClient, dir: File, fileId: Long, size: Long, openPdf: (File) -> PdfDocument): PdfDocument {
            val target = File(dir, "$fileId.pdf")
            val cached = withContext(Dispatchers.IO) {
                target.takeIf { it.length() > 0 && (size <= 0 || it.length() == size) }?.let { file ->
                    runCatching { openPdf(file) }.getOrElse {
                        file.delete()
                        null
                    }?.also { file.setLastModified(System.currentTimeMillis()) } // opened now: the last to be pruned
                }
            }
            if (cached != null) return cached
            download(client, fileId, dir, target)
            return withContext(Dispatchers.IO) { openPdf(target) }
        }

        /** Downloads into a temporary file of its own, then moves it into place; a partial download never replaces a good copy. */
        private suspend fun download(client: AntresolClient, fileId: Long, dir: File, target: File) {
            val partial = withContext(Dispatchers.IO) {
                dir.mkdirs()
                File.createTempFile("pdf-$fileId-", ".part", dir) // a prefix under three letters is refused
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
    }
}
