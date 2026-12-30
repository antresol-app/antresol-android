package app.antresol.mobile.reader

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.viewModelScope
import app.antresol.core.api.AntresolClient
import app.antresol.core.api.attempt
import app.antresol.core.model.Progress
import app.antresol.core.model.ProgressUpdate
import app.antresol.core.playback.PendingWrites
import app.antresol.core.reading.LocatorProgressSaver
import app.antresol.core.reading.ReaderMessage
import app.antresol.core.reading.ReaderPrefs
import app.antresol.core.reading.ReaderRequests
import app.antresol.core.reading.ReaderScript
import app.antresol.core.reading.ReadingPlace
import app.antresol.core.reading.ReadingPosition
import app.antresol.core.reading.SearchHit
import app.antresol.core.reading.ServerPlace
import app.antresol.core.reading.TEXT_BOOK_FORMATS
import app.antresol.core.reading.TapZone
import app.antresol.core.reading.TocEntry
import app.antresol.core.reading.UnsentPlaces
import app.antresol.core.reading.serverPlace
import app.antresol.ui.LoadState
import app.antresol.ui.LoadViewModel
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/** A text book ready for the reader page: the downloaded [file] and the place to open it at. */
data class TextBook(val bookId: Long, val title: String, val fileId: Long, val format: String, val file: File, val start: ReadingPosition?)

/** Why the page on screen is not the book. */
enum class ReaderFailure {
    /** The reader page could not make sense of the file. */
    BOOK,

    /** The reader page itself did not start: the phone's web view is too old or gone. */
    PAGE,

    /** The reader page worked and is gone, and a new one as well (the phone is out of memory, say). */
    GONE,
}

/**
 * The book reader: the file is downloaded with the session's token into the cache, and the reader page shows that copy.
 * The place is the server's `locator` and `fraction`, the same ones the web app and the other apps keep, saved a moment
 * after the reader moves and when the app goes to the background; a newer place of another device is never written over
 * ([ServerPlace]), the reader goes to it instead. [client] should be pinned to the profile that opened the book.
 */
class BookReaderViewModel private constructor(
    client: AntresolClient,
    private val appScope: CoroutineScope,
    private val pendingWrites: PendingWrites,
    cacheDir: File,
    bookId: Long,
    private val fromStart: Boolean,
    private val saved: SavedStateHandle,
    private val settings: ReaderSettings,
    private val server: ServerPlace,
) : LoadViewModel<TextBook>(fetch = { openTextBook(client, File(cacheDir, "books"), bookId, server) }) {
    constructor(
        client: AntresolClient,
        appScope: CoroutineScope,
        pendingWrites: PendingWrites,
        cacheDir: File,
        bookId: Long,
        fromStart: Boolean,
        saved: SavedStateHandle,
        settings: ReaderSettings,
        places: UnsentPlaces,
    ) : this(client, appScope, pendingWrites, cacheDir, bookId, fromStart, saved, settings, serverPlace(client, bookId, places))

    private val saver = LocatorProgressSaver(viewModelScope, appScope, pendingWrites, SAVE_DELAY_MS, server::write)
    val saveFailing: StateFlow<Boolean> = saver.failing

    var prefs: ReaderPrefs by mutableStateOf(settings.load())
        private set
    var chapter: String by mutableStateOf("")
        private set

    /** 0 to 1; null before the first page. */
    var fraction: Double? by mutableStateOf(null)
        private set
    var page: Int? by mutableStateOf(null)
        private set
    var pages: Int? by mutableStateOf(null)
        private set
    var toc: List<TocEntry> by mutableStateOf(emptyList())
        private set
    var hits: List<SearchHit> by mutableStateOf(emptyList())
        private set
    var query: String by mutableStateOf("")
        private set
    var searching: Boolean by mutableStateOf(false)
        private set

    /** A page of the book is on screen. */
    var shown: Boolean by mutableStateOf(false)
        private set
    var failure: ReaderFailure? by mutableStateOf(null)
        private set

    private var place: ReadingPlace? = null
    private var run: ((String) -> Unit)? = null
    private var heard = false

    /** A reader page has started at some time: the web view is not too old. */
    private var worked = false
    private var away = false

    /** Another device's place that came after the book was opened. */
    private var newer: ReadingPosition? = null

    init {
        server.onNewer = ::takeNewer
        server.onMarked = saver::forget
    }

    /** The web page takes calls through [evaluate] from now on. */
    fun attach(evaluate: (String) -> Unit) {
        run = evaluate
        heard = false
        shown = false
    }

    fun detach(evaluate: (String) -> Unit) {
        if (run === evaluate) run = null
    }

    /** A message of the reader page. [dark]: the system's appearance; [language]: «ru» or «en». */
    fun handle(message: ReaderMessage, dark: Boolean, language: String) {
        val book = (state as? LoadState.Ready)?.value ?: return
        when (message) {
            ReaderMessage.Ready -> {
                heard = true
                worked = true
                val place = place ?: restore(book)
                place.settling()
                shown = false
                run?.invoke(ReaderScript.open(ReaderRequests.bookUrl(book.fileId), book.format, place.anchor?.locator, prefs.rendered(dark), language))
            }
            is ReaderMessage.Relocate -> {
                chapter = message.chapter
                fraction = message.position.fraction
                page = message.page
                pages = message.pages
                shown = true
                place?.shown(message.position)?.let(::keep)
            }
            is ReaderMessage.Toc -> toc = message.entries
            is ReaderMessage.Search -> if (searching) {
                hits = hits + message.hits
                searching = !message.done
            }
            is ReaderMessage.Tap -> if (message.zone != TapZone.CENTER) userMoved()
            is ReaderMessage.Failed -> failure = ReaderFailure.BOOK
        }
    }

    private fun restore(book: TextBook): ReadingPlace {
        sendUnsent()
        // «From the beginning» is how the book was opened; a reader made again after its process was killed goes on where it had got to.
        val start = newer ?: book.start.takeUnless { fromStart && saved.get<Boolean>(MOVED) != true }
        return ReadingPlace(start).also { place = it }
    }

    private fun keep(position: ReadingPosition) {
        saved[MOVED] = true
        server.keep(ProgressUpdate.reader(position.locator, position.fraction))
        saver.moved(position)
    }

    /** What could not be sent before goes now, unless another device has read on. */
    private fun sendUnsent() {
        if (server.unsent != null) pendingWrites.track(appScope.launch { attempt { server.sendUnsent() } })
    }

    private fun takeNewer(progress: Progress) {
        saver.forget()
        saved[MOVED] = true
        val position = ReadingPosition(progress.locator, progress.fraction).takeIf { it.isCfi } ?: return
        newer = position
        place?.let {
            it.take(position)
            run?.invoke(ReaderScript.goTo(position.locator))
        }
    }

    /** The reader's own swipe on the page. */
    fun userMoved() {
        if (shown) place?.userMoved()
    }

    fun turn(forward: Boolean) = move(if (forward) ReaderScript.NEXT else ReaderScript.PREVIOUS)

    /** A contents entry or a search result. */
    fun goTo(target: String) = move(ReaderScript.goTo(target))

    fun seek(to: Double) = move(ReaderScript.goToFraction(to))

    private fun move(script: String) {
        userMoved()
        run?.invoke(script)
    }

    fun changePrefs(changed: ReaderPrefs, dark: Boolean) {
        if (changed == prefs) return
        prefs = changed
        settings.save(changed)
        place?.settling()
        run?.invoke(ReaderScript.setPrefs(changed.rendered(dark)))
    }

    fun search(text: String) {
        query = text.trim()
        hits = emptyList()
        searching = query.isNotEmpty()
        run?.invoke(ReaderScript.search(query))
    }

    /** The search sheet closed without a result being picked: its marks leave the pages. */
    fun clearSearch() {
        search("")
    }

    /** The app goes to the background. */
    fun flush() {
        away = true
        saver.flush()
    }

    /** The app is back with the book open: where another device has read on meanwhile, the reader goes. */
    fun back() {
        if (!away || state !is LoadState.Ready) return
        away = false
        viewModelScope.launch {
            server.check()
            sendUnsent()
        }
    }

    /** The web page did not say anything in time. */
    fun pageFailed() {
        failure = ReaderFailure.PAGE
    }

    /** The page's process is gone and a new web view has not helped. */
    fun pageLost() {
        failure = if (worked) ReaderFailure.GONE else ReaderFailure.PAGE
    }

    /** True once the reader page has started. */
    val pageStarted: Boolean get() = heard

    /** «Try Again» after [failure]: the book is downloaded again, in case the copy was bad. */
    fun retry() {
        if (failure == ReaderFailure.BOOK) (state as? LoadState.Ready)?.value?.file?.delete()
        failure = null
        // The place is asked for again, and the book opens there: another device may have read on.
        // What was not sent is kept by the store, and goes if nobody has.
        saver.forget()
        place = null
        newer = null
        reload()
    }

    override fun onCleared() = saver.flush()

    private companion object {
        const val SAVE_DELAY_MS = 2_000L
        const val MOVED = "moved"

        /** Downloads the reading file of [bookId] unless the whole of it is here already. */
        suspend fun openTextBook(client: AntresolClient, books: File, bookId: Long, server: ServerPlace): TextBook {
            val book = client.book(bookId)
            val file = book.files.firstOrNull { it.id == book.readFileId && it.format.uppercase() in TEXT_BOOK_FORMATS }
                ?: book.files.firstOrNull { it.format.uppercase() in TEXT_BOOK_FORMATS }
                ?: throw NothingToReadException()
            val target = File(serverBooks(books, client.baseUrl), "${file.id}.book")
            if (!withContext(Dispatchers.IO) { isCached(target, file.size) }) downloadBook(client, file.id, target)
            withContext(Dispatchers.IO) {
                target.setLastModified(System.currentTimeMillis())
                pruneBookCache(books, keep = target)
            }
            val at = server.opened(client.progress(bookId))
            val start = ReadingPosition(at.locator, at.fraction).takeIf { it.isCfi }
            return TextBook(bookId, book.card.title, file.id, file.format.uppercase(), target, start)
        }
    }
}
