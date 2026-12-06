package app.antresol.tv.ui.home

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.viewModelScope
import app.antresol.core.api.AntresolClient
import app.antresol.core.family.takePlace
import app.antresol.core.model.AddonWay
import app.antresol.core.model.Card
import app.antresol.core.model.HomeContent
import app.antresol.core.playback.PendingWrites
import app.antresol.core.ways.MemoryWayDefaults
import app.antresol.core.ways.WayCall
import app.antresol.core.ways.WayDefaults
import app.antresol.core.ways.WayTarget
import app.antresol.core.ways.WaysController
import app.antresol.core.ways.WaysSource
import app.antresol.core.ways.waysApi
import app.antresol.ui.LoadViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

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
    fetch = { HomeContent.from(client.home(online = true).withoutBooks()) },
) {
    /** Runs the addons' ways of the online cards; its outcomes (a stream to play, a refusal) are collected by the screen. */
    val ways: WaysController? = waysSource?.let { WaysController(client.waysApi(), it, viewModelScope, maxHeight, defaults = wayDefaults) }

    /** A card is being started (its member's place taken, its way asked for): a second Select meanwhile is the same one. */
    private var starting: Job? = null

    /** Why the last [playOnline] started nothing (an addon's refusal comes in its own words); the screen shows it once. */
    var failure: Throwable? by mutableStateOf(null)
        private set

    /** The screen showed [failure]. */
    fun failureShown() {
        failure = null
    }

    /**
     * Select on an online [card] (a title off the library an addon holds a place in): the addon that sent it plays the
     * title on from its own record at once, for the title, not an episode. On the Family's card of a member their place
     * first becomes this profile's own (the addon copies it; theirs is never written). [fallback] opens the title's page
     * instead when nothing can start it from here: no addon way for it (yet), a card no addon owns, or an addon that
     * needs a choice first.
     */
    fun playOnline(card: Card, fallback: () -> Unit) {
        val online = card.onlineStart
        val controller = ways
        val source = waysSource
        if (online == null || controller == null || source == null) {
            fallback()
            return
        }
        if (starting?.isActive == true) return
        starting = viewModelScope.launch {
            val target = WayTarget(online.kind, online.tmdbId, inLibrary = false, title = card.title, poster = card.poster, backdrop = card.backdrop)
            val offered = try {
                source.get().watchWays(target).filter { it.addonId == online.addonId }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                emptyList()
            }
            val way = wayOf(offered, target)
            if (way == null) {
                fallback()
                return@launch
            }
            failure = null
            try {
                client.takePlace(online)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // The addon's own words: nothing starts.
                failure = e
                return@launch
            }
            controller.start(WayCall(way, target), onPick = fallback)
        }
    }

    /** The way remembered for the title when this addon has it, else the addon's first. */
    private fun wayOf(offered: List<AddonWay>, target: WayTarget): AddonWay? {
        val remembered = wayDefaults.get(target.kind, target.tmdbId)
        return offered.firstOrNull { it.key == remembered } ?: offered.firstOrNull()
    }
}
