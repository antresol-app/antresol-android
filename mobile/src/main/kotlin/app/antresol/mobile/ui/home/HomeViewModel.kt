package app.antresol.mobile.ui.home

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
 * The phone's Home. It also lists what is watched outside the library (`/api/home?addons=1&family=1`: an addon's
 * «Продолжить», the Family's online places, the online part of «Семья смотрит»); a Continue Watching card of those plays
 * through its addon ([playOnline]), which needs the session's ways ([waysSource]). The other shelves open such a card's
 * title page, as its long press does.
 */
class HomeViewModel(
    private val client: AntresolClient,
    pendingWrites: PendingWrites,
    private val waysSource: WaysSource? = null,
    /** The tallest picture the phone decodes, for a way that picks a quality by it (null: no limit). */
    maxHeight: suspend () -> Int? = { null },
    private val wayDefaults: WayDefaults = MemoryWayDefaults(),
) : LoadViewModel<HomeContent>(pendingWrites = pendingWrites, cachedBy = client, fetch = { HomeContent.from(client.home(online = true)) }) {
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
     * A tap on an online [card] (a title off the library an addon holds a place in): see [OnlineStarter.play]. A second
     * tap until the addon answered is the same one. [fallback] opens the title's page when nothing can start it from here, and when the start fails (the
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
