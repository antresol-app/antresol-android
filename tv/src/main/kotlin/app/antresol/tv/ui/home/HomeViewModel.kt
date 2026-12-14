package app.antresol.tv.ui.home

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.viewModelScope
import app.antresol.core.api.AntresolClient
import app.antresol.core.model.Card
import app.antresol.core.model.HomeContent
import app.antresol.core.playback.PendingWrites
import app.antresol.core.ways.MemoryWayDefaults
import app.antresol.core.ways.OnlineStarter
import app.antresol.core.ways.WayDefaults
import app.antresol.core.ways.WaysController
import app.antresol.core.ways.WaysSource
import app.antresol.core.ways.waysApi
import app.antresol.ui.LoadViewModel

/**
 * Loads Home. It refreshes in place whenever the screen comes back (from the player, a detail
 * page) and when a final progress write lands, so Continue Watching reflects what was just played;
 * failures keep the shown content.
 *
 * Home also lists what is watched outside the library (an addon's «Продолжить», and the Family's online places): those
 * cards play through their addon ([playOnline]), which needs the session's ways ([waysSource]).
 */
class HomeViewModel(
    private val client: AntresolClient,
    pendingWrites: PendingWrites,
    private val waysSource: WaysSource? = null,
    /** The tallest picture this TV shows, for a way that picks a quality by it (null: no limit). */
    maxHeight: suspend () -> Int? = { null },
    private val wayDefaults: WayDefaults = MemoryWayDefaults(),
) : LoadViewModel<HomeContent>(
    staleAfterMs = 0,
    pendingWrites = pendingWrites,
    cachedBy = client,
    fetch = { HomeContent.from(client.home(online = true).withoutBooks()) },
) {
    /** Runs the addons' ways of the online cards; its outcomes (a stream to play, a refusal) are collected by the screen. */
    val ways: WaysController? = waysSource?.let { WaysController(client.waysApi(), it, viewModelScope, maxHeight, defaults = wayDefaults) }

    /** Starts the online cards ([playOnline]); null without the session's ways. */
    private val starter: OnlineStarter? = ways?.let { c -> waysSource?.let { OnlineStarter(client, it, c, wayDefaults, viewModelScope) } }

    /** Why the last [playOnline] could not take the member's place (an addon's refusal comes in its own words); the screen shows it once. */
    var failure: Throwable? by mutableStateOf(null)
        private set

    /** The screen showed [failure]. */
    fun failureShown() {
        failure = null
    }

    /**
     * A Select on an online [card] (a title off the library an addon holds a place in): see [OnlineStarter.play]. A second
     * Select until the addon answered is the same one. [fallback] opens the title's page when nothing can start it from here, and when the start fails (the
     * words of the failure show too; not for an error the whole app answers).
     */
    fun playOnline(card: Card, fallback: () -> Unit) {
        val starter = starter
        if (starter == null || card.onlineStart == null) {
            fallback()
            return
        }
        starter.play(card, fallback, onStart = { failure = null }, onFailure = { failure = it })
    }
}
