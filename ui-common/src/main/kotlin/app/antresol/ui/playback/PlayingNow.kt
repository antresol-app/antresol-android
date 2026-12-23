package app.antresol.ui.playback

import androidx.lifecycle.SavedStateHandle
import app.antresol.core.ways.WayCall
import app.antresol.core.ways.WayCallText

/**
 * What a player is at, kept in its screen's saved state: a library item, or the run of an addon's way. The launch names only
 * what the player began with (before the next episode, a family jump, another source), and its start (the beginning, a sent
 * place, the minute a watch-together session was at) is used up by then: a player made again after its process was killed
 * goes on with [read] instead, from the progress the server has.
 */
internal class PlayingNow(private val saved: SavedStateHandle) {
    sealed interface Subject {
        data class Item(val id: Long) : Subject
        data class Way(val call: WayCall) : Subject
    }

    /** What the player before was at; null for the first one. */
    fun read(): Subject? =
        saved.get<String>(WAY)?.let(WayCallText::read)?.let(Subject::Way) ?: saved.get<Long>(ITEM)?.let(Subject::Item)

    fun keep(itemId: Long) {
        saved.remove<String>(WAY)
        saved[ITEM] = itemId
    }

    /** null: a stream whose run is not known, which cannot be made again. */
    fun keep(call: WayCall?) {
        saved.remove<Long>(ITEM)
        if (call == null) saved.remove<String>(WAY) else saved[WAY] = WayCallText.write(call)
    }

    // Not the names of the launch's own arguments: a saved state holds those too.
    private companion object {
        const val ITEM = "playingNow.item"
        const val WAY = "playingNow.way"
    }
}
