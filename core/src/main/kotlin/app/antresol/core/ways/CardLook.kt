package app.antresol.core.ways

import app.antresol.core.model.Kind
import app.antresol.core.model.SearchCard
import app.antresol.core.model.WayState

/** What the control row of a search card shows. */
sealed interface CardLook {
    /** The card's button, with [message] (why it did not work last time) above it. */
    data class Action(val message: String?) : CardLook

    /** The action is under way: a ring ([fraction], else turning), the server's words, and «Cancel» when offered. */
    data class Progress(val fraction: Float?, val text: String?, val cancellable: Boolean) : CardLook

    /** The library has it: open that item, on the page of its [kind] (a [Kind]). */
    data class Open(val itemId: Long, val kind: String = Kind.MOVIE) : CardLook
}

/**
 * The look of [card] by [state], the newest `state` answer for its way (null: none yet, so the card's own state
 * counts): working first, else the library item, else the button.
 */
fun cardLook(card: SearchCard, state: WayState?): CardLook {
    val now = state ?: card.state
    val text = now?.text?.takeIf { it.isNotBlank() }
    if (now?.active == true) return CardLook.Progress(now.fraction?.toFloat(), text, now.cancel)
    val itemId = now?.libraryItemId?.takeIf { it > 0 } ?: card.libraryItemId?.takeIf { it > 0 }
    return if (itemId != null) CardLook.Open(itemId, libraryPage(card.libraryKind)) else CardLook.Action(text)
}

/** The page a card's library item opens on by its `libraryKind`: a book, an audiobook, an album, else a movie's. */
fun libraryPage(libraryKind: String?): String = when (libraryKind) {
    Kind.BOOK, Kind.AUDIOBOOK, Kind.ALBUM -> libraryKind
    else -> Kind.MOVIE
}
