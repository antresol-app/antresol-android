package app.antresol.mobile.reader

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.SavedStateHandle
import app.antresol.core.api.attempt
import app.antresol.core.model.Progress
import app.antresol.core.playback.PendingWrites
import app.antresol.core.reading.ComicProgress
import app.antresol.core.reading.PageProgressSaver
import app.antresol.core.reading.ServerPlace
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/** The reader's screen is to show [page] (0-based): another device read on. A new one each time. */
class PageJump(val page: Int)

/** Saved state: the reader has moved, so «from the beginning» is done with. */
private const val MOVED = "moved"

/**
 * The place of a reader that turns whole pages (comics, PDF books): the page on screen, saved a moment after it changes,
 * and never over a newer place of another device ([ServerPlace]). Opening a book is not reading it: the page it opens at
 * is not written.
 */
class PagedPlace(
    private val server: ServerPlace,
    private val saved: SavedStateHandle,
    private val scope: CoroutineScope,
    private val appScope: CoroutineScope,
    private val pendingWrites: PendingWrites,
    delayMs: Long,
) {
    private val saver = PageProgressSaver(scope, appScope, pendingWrites, delayMs, server::write)

    /** The page on screen; null before the screen has one. It outlives the screen, not the process. */
    var page: Int? = null
        private set

    /** Where the screen has to go, until it says it is there ([settled]). */
    var jump: PageJump? by mutableStateOf(null)
        private set

    private var count = 0
    private var away = false

    init {
        server.onNewer = ::takeNewer
        // The page on screen is not to be written over the mark.
        server.onMarked = {
            saver.forget()
            page?.let { saver.opened(it, count, onServer = true) }
        }
    }

    /** The screen is on page [index] of [total] without the reader having turned there: it opened, or was brought there. */
    fun settled(index: Int, total: Int) {
        val opening = page == null
        // A screen made again on the same page: what is still to be written stays so.
        if (jump == null && index == page) return
        jump = null
        page = index
        count = total
        // A volume of one page is read by opening it.
        if (total > 1) saver.opened(index, total, onServer = true) else saver.onPage(index, total)
        if (opening) sendUnsent()
    }

    /** The screen shows page [index] (0-based) of [total]. */
    fun onPage(index: Int, total: Int) {
        if (page == null) return settled(index, total)
        // On its way to another device's place: what it passes is not read.
        if (jump != null || index == page) return
        page = index
        count = total
        saved[MOVED] = true
        server.keep(ComicProgress.update(index, total))
        saver.onPage(index, total)
    }

    /** The app goes to the background. */
    fun stop() {
        away = true
        saver.close()
    }

    /** The app is back with the reader open: where another device has read on meanwhile, the reader goes. */
    fun start() {
        if (!away) return
        away = false
        scope.launch {
            server.check()
            sendUnsent()
        }
    }

    /** The reader closes, see [PageProgressSaver.close]. */
    fun close(then: (suspend () -> Unit)? = null) = saver.close(then)

    private fun sendUnsent() {
        if (server.unsent != null) pendingWrites.track(appScope.launch { attempt { server.sendUnsent() } })
    }

    private fun takeNewer(progress: Progress) {
        saver.forget()
        saved[MOVED] = true
        val shown = page ?: return
        val at = ComicProgress.pageOf(progress.locator)?.coerceIn(0, (count - 1).coerceAtLeast(0)) ?: shown
        // The server holds it: nothing to write until the reader turns on from here.
        saver.opened(at, count, onServer = true)
        if (at != shown) {
            page = at
            jump = PageJump(at)
        }
    }

    companion object {
        /** True while «from the beginning» still holds: a reader made again after its process was killed goes on instead. */
        fun fromStart(asked: Boolean, saved: SavedStateHandle): Boolean = asked && saved.get<Boolean>(MOVED) != true
    }
}
