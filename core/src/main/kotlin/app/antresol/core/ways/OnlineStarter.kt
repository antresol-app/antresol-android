package app.antresol.core.ways

import app.antresol.core.api.AntresolClient
import app.antresol.core.api.isAppWide
import app.antresol.core.family.takePlace
import app.antresol.core.model.AddonWay
import app.antresol.core.model.Card
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/**
 * The way of [addonId] that plays a title: the one [remembered] for the title when that addon has it, else the addon's
 * first. Home's online cards and the title page's «Семья» lines choose by this one rule.
 */
fun List<AddonWay>.wayOfAddon(addonId: String, remembered: String?): AddonWay? =
    filter { it.addonId == addonId }.let { own -> own.firstOrNull { remembered != null && it.key == remembered } ?: own.firstOrNull() }

/**
 * Starts an online card of Home (a title off the library an addon holds a place in), on the phone and the TV alike: the
 * addon that sent it plays the title on from its own record at once (`quick`), for the title, not an episode. On the
 * Family's card of a member their place first becomes this profile's own (the addon copies it; theirs is never written).
 * The order is fixed: the way is looked up first (without one nothing is taken), then the place is taken, then the way runs.
 * A start that fails (the place cannot be taken, or the addon or the server answers the run with an error) opens the
 * title's page, where another source can be picked; its words are shown too. Not an error the whole app answers (the
 * session is gone, the profile is blocked from here, the server is out of reach: [isAppWide]): the page would meet the
 * same wall, so it stays on Home with the words and the app's own handling.
 */
class OnlineStarter(
    private val client: AntresolClient,
    private val source: WaysSource,
    private val controller: WaysController,
    private val defaults: WayDefaults,
    private val scope: CoroutineScope,
) {
    /** A card is being started (its way looked up, its member's place taken); the run then holds [WaysController.busy]. */
    private var starting: Job? = null

    /** A start is under way, from the first tap until the addon answered: another tap meanwhile is the same one. */
    val isStarting: Boolean get() = starting?.isActive == true || controller.busy.value != null

    /**
     * Starts [card]. [fallback] opens the title's page instead when nothing can start it from here: no addon way for it
     * (yet), a card no addon owns (a followed title), an addon that answers it needs a choice first (the page has the
     * choice), or a start that failed (not for an [isAppWide] error). [onFailure] gets why the member's place could not
     * be taken (an addon's refusal comes in its own words), before [fallback] opens the page over it; a run's failure
     * comes to [WaysController.outcomes] as always; [onStart] runs once the way is found, before anything is written.
     */
    fun play(card: Card, fallback: () -> Unit, onStart: () -> Unit = {}, onFailure: (Throwable) -> Unit) {
        val online = card.onlineStart
        if (online == null) {
            fallback()
            return
        }
        if (isStarting) return
        starting = scope.launch {
            val target = WayTarget(online.kind, online.tmdbId, inLibrary = false, title = card.title, poster = card.poster, backdrop = card.backdrop)
            val offered = try {
                source.get().watchWays(target)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                emptyList()
            }
            val way = offered.wayOfAddon(online.addonId, defaults.get(target.kind, target.tmdbId))
            if (way == null) {
                fallback()
                return@launch
            }
            onStart()
            try {
                client.takePlace(online)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // The addon's own words: nothing starts, and the page where another source can be picked opens.
                onFailure(e)
                if (!e.isAppWide) fallback()
                return@launch
            }
            // The run holds `busy` from here until it answers; one that fails opens the page (its words come as an outcome).
            controller.start(WayCall(way, target), onPick = fallback, onFailed = { if (!it.isAppWide) fallback() })
        }
    }
}
