package app.antresol.core.ways

import app.antresol.core.model.SearchCard
import app.antresol.core.model.WayState

/** What the control row of a search card shows. */
sealed interface CardLook {
    /** The card's button, with [message] (why it did not work last time) above it. */
    data class Action(val message: String?) : CardLook

    /** The action is under way: a ring ([fraction], else turning), the server's words, and «Cancel» when offered. */
    data class Progress(val fraction: Float?, val text: String?, val cancellable: Boolean) : CardLook

    /** The library has it: open that item. */
    data class Open(val itemId: Long) : CardLook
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
    return if (itemId != null) CardLook.Open(itemId) else CardLook.Action(text)
}
