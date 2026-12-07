package app.antresol.ui.family

import app.antresol.core.api.AntresolClient
import app.antresol.core.family.OwnMarkReturn
import app.antresol.core.model.AddonPlace
import app.antresol.core.ways.WayTarget
import app.antresol.core.ways.WaysSource
import kotlinx.coroutines.CancellationException

/**
 * «Вернуться к своей отметке» and the addons, shared by the title pages of the phone and the TV: which addons play a title, the
 * own mark an addon keeps of a title off the library (`x/app/own`), and a library mark with the addons whose histories a Family
 * wrote too. Without [ways] (a kid, no addons) there are none. Cancellation is rethrown; any other failure is «none».
 */
class OwnMarkAddons(private val client: AntresolClient, private val ways: WaysSource?) {
    /** An addon's own mark of a title off the library, and where the profile is in it now (`current`). */
    data class Offered(val mark: OwnMarkReturn, val current: AddonPlace?)

    /** The addons with a way to watch [target], each once. */
    suspend fun addonsFor(target: WayTarget): List<String> {
        val source = ways ?: return emptyList()
        return try {
            source.get().watchWays(target).map { it.addonId }.distinct()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            emptyList()
        }
    }

    /**
     * The first addon that plays [target] (a title off the library) and keeps an own mark of it; null when none does. An addon
     * that keeps no marks (no route), or does not answer, offers none.
     */
    suspend fun offered(target: WayTarget): Offered? {
        for (addon in addonsFor(target)) {
            val answer = try {
                client.addonOwn(addon, target.kind, target.tmdbId)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                null
            }
            OwnMarkReturn.addon(answer, addon, target)?.let { return Offered(it, answer?.current) }
        }
        return null
    }

    /** A library mark [own] with the addons that play [target] too (their histories go back beside the library's). */
    suspend fun withAddons(own: OwnMarkReturn, target: WayTarget?): OwnMarkReturn {
        if (target == null || ways == null) return own
        return own.copy(target = target, addons = addonsFor(target))
    }
}
