package app.antresol.core.ways

import app.antresol.core.api.AntresolClient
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
     * (yet), a card no addon owns (a followed title), or an addon that answers it needs a choice first (the page has the
     * choice). [onFailure] gets why the member's place could not be taken (an addon's refusal comes in its own words);
     * [onStart] runs once the way is found, before anything is written.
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
                // The addon's own words: nothing starts.
                onFailure(e)
                return@launch
            }
            controller.start(WayCall(way, target), onPick = fallback)
        }
    }
}
