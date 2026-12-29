package app.antresol.core.family

import app.antresol.core.api.AntresolClient
import app.antresol.core.model.AddonOwnAnswer
import app.antresol.core.model.AddonPlace
import app.antresol.core.model.OwnMark
import app.antresol.core.model.Progress
import app.antresol.core.ways.WayTarget
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope

// «Семья» watching on its own profile writes into its members' progress. A member then has two places in a title: the
// Family's (where the progress is now; `viaFamily` names whose watching it is) and its own mark from before («Вернуться к
// своей отметке»: `POST /api/progress/{id}/own`). An addon that keeps its own history keeps its own mark too (`x/app/own`).
// The words are the apps'; this says what a place is made of and what plays after going back.

/** Where an own mark is, in what the words are made of: «С1, Э2 0:43», «0:43» for a movie, «С1, Э2 просмотрено». */
data class OwnPlace(
    /** Season and episode; null for a movie. */
    val code: Pair<Int, Int>?,
    val positionMs: Long,
    val played: Boolean,
) {
    /** The place in words: the episode ([code] names it), then the clock or [watched]. */
    fun text(code: (season: Int, episode: Int) -> String, clock: (Long) -> String, watched: String): String =
        listOfNotNull(this.code?.let { code(it.first, it.second) }, if (played) watched else clock(positionMs)).joinToString(" ")
}

val OwnMark.place: OwnPlace get() = OwnPlace(episode?.let { (season ?: 0) to it }, positionMs, played)

val AddonPlace.place: OwnPlace get() = OwnPlace(if (episode > 0) season to episode else null, positionMs, false)

/** What plays after going back to the own mark. */
sealed interface OwnMarkStart {
    /** The library item of the mark, from its place (a finished movie: from the start). */
    data class Item(val id: Long, val positionMs: Long) : OwnMarkStart

    /** The series, from where it resumes now (the own episode was finished: the next one). */
    data class Series(val id: Long) : OwnMarkStart

    /** The addon's way, run at once («Сразу» goes on from the own place). */
    data class Way(val addonId: String) : OwnMarkStart
}

/**
 * «Вернуться к своей отметке»: the marks to put back and what plays after. [libraryItemId] is the library item whose rows go back
 * (a series': the whole series) with its [library] mark; [seriesId] the series a library mark is in (a finished own episode
 * plays it on). [addons] are asked to put their own history back beside the library's (a library title the addons also play);
 * [addonId] with [addonMark] is the addon's mark offered on its own (a title off the library). [target] names the title to
 * the addons, [family] the Family whose place the profile is at now (when known).
 */
data class OwnMarkReturn(
    val libraryItemId: Long? = null,
    val library: OwnMark? = null,
    val seriesId: Long? = null,
    val addons: List<String> = emptyList(),
    val addonId: String? = null,
    val addonMark: AddonPlace? = null,
    val target: WayTarget? = null,
    val family: String? = null,
) {
    /** The place the button names: the library's mark, else the addon's. */
    val place: OwnPlace get() = library?.place ?: addonMark?.place ?: OwnPlace(null, 0, false)

    /** What plays once the marks are back. */
    val start: OwnMarkStart?
        get() {
            library?.let { own ->
                if (!own.played) return OwnMarkStart.Item(own.itemId, own.positionMs)
                seriesId?.let { return OwnMarkStart.Series(it) }
                return OwnMarkStart.Item(own.itemId, 0)
            }
            return addonId?.let { OwnMarkStart.Way(it) }
        }

    companion object {
        /** The library's mark of [itemId] (the movie, the episode, or the series [seriesId]); null when there is none. */
        fun library(progress: Progress?, itemId: Long, seriesId: Long? = null): OwnMarkReturn? {
            val own = progress?.own ?: return null
            return OwnMarkReturn(libraryItemId = itemId, library = own, seriesId = seriesId, family = progress.viaFamily?.name)
        }

        /** An addon's mark of [target] (`x/app/own`); null when there is none. Offered by `own`, whatever `viaFamily` says. */
        fun addon(answer: AddonOwnAnswer?, addonId: String, target: WayTarget): OwnMarkReturn? {
            val own = answer?.own ?: return null
            return OwnMarkReturn(addonId = addonId, addonMark = own, target = target, family = answer.viaFamily)
        }
    }
}

/**
 * Puts the marks of [back] back: the library's (one `POST /api/progress/{id}/own`) and then those of its [OwnMarkReturn.addons]
 * (whose refusals change nothing: they had no mark); or the addon's alone, whose refusal (409 «Своего места здесь нет») is
 * the error. Answers what plays now.
 */
suspend fun AntresolClient.returnToOwnMark(back: OwnMarkReturn): OwnMarkStart {
    val start = back.start ?: throw IllegalStateException("no own mark")
    val itemId = back.libraryItemId
    if (itemId != null && back.library != null) {
        restoreOwnMark(itemId)
        val target = back.target
        if (target != null && back.addons.isNotEmpty()) {
            coroutineScope {
                back.addons.map { addon ->
                    async {
                        try {
                            restoreAddonOwn(addon, target.kind, target.tmdbId)
                        } catch (e: CancellationException) {
                            throw e
                        } catch (_: Exception) {
                            // no mark in that addon (409), or it does not answer: nothing to put back there
                        }
                    }
                }.awaitAll()
            }
        }
    } else {
        val addon = back.addonId
        val target = back.target
        if (addon != null && target != null) restoreAddonOwn(addon, target.kind, target.tmdbId)
    }
    return start
}
