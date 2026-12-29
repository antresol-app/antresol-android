package app.antresol.core.ways

import app.antresol.core.api.AntresolClient
import app.antresol.core.api.ApiException
import app.antresol.core.model.AddonSearch
import app.antresol.core.model.AddonWay
import app.antresol.core.model.SearchCard
import app.antresol.core.model.WayRole
import app.antresol.core.model.WayScope
import app.antresol.core.model.WayTitle
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.scan
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.Serializable
import java.io.IOException
import java.util.concurrent.atomic.AtomicBoolean

/** A movie or series the ways act on: its TMDB id, and whether the library has it. */
@Serializable
data class WayTarget(
    val kind: String,
    val tmdbId: Long,
    val inLibrary: Boolean,
    /** What the player shows while it opens. */
    val title: String = "",
    val poster: String = "",
    val backdrop: String = "",
    /** A catalogue title that is no TMDB one ([tmdbId] 0): the addon's own word for it, which its way's steps start from. */
    val ref: String? = null,
)

/** An addon's catalogue: its name, and the kinds (`movie`, `series`) it has. */
data class AddonCatalog(val addonId: String, val label: String, val kinds: List<String>)

/** One section of an addon's search: the titles it found, and the cards for a page that shows them. */
data class AddonSection(val addonId: String, val label: String, val titles: List<WayTitle>, val cards: List<SearchCard> = emptyList())

/**
 * What the profile's addons offer the apps, in the order of the addons' ids (as the web orders
 * them) and, inside an addon, the order it gave. Empty ([NONE]) without addons, for a kid profile,
 * and for addons that do not speak the protocol.
 */
class AddonWays(val ways: List<AddonWay>, val searches: List<AddonSearch>, val catalogs: List<AddonCatalog> = emptyList()) {
    val isEmpty: Boolean get() = ways.isEmpty() && searches.isEmpty() && catalogs.isEmpty()

    /**
     * The ways to offer for [target], or for one of its episodes ([episode]; then only the ways
     * that run for an episode): the kind and scope must fit, and a role the app does not know is
     * left out. An episode counts as in the library by [episodeInLibrary].
     */
    fun forTarget(target: WayTarget, episode: Boolean = false, episodeInLibrary: Boolean = target.inLibrary): List<AddonWay> {
        val inLibrary = if (episode) episodeInLibrary else target.inLibrary
        return ways.filter { way ->
            target.kind in way.kinds &&
                (way.role == WayRole.WATCH || way.role == WayRole.KEEP) &&
                (!episode || way.episodes) &&
                when (way.scope) {
                    WayScope.ANY -> true
                    WayScope.OUTSIDE -> !inLibrary
                    WayScope.INSIDE -> inLibrary
                    else -> false
                }
        }
    }

    fun watchWays(target: WayTarget): List<AddonWay> = forTarget(target).filter { !it.isKeep }

    fun keepWays(target: WayTarget): List<AddonWay> = forTarget(target).filter { it.isKeep }

    /**
     * Runs every addon's search for [query]; emits the sections found so far, after each addon answers. Cards are
     * kept only [withCards]: a page that cannot show them gets no section for them either. [kind] narrows what each
     * addon looks for (null: whatever it finds).
     */
    fun search(api: WaysApi, query: String, withCards: Boolean = false, kind: String? = null): Flow<List<AddonSection>> = channelFlow {
        for (search in searches) {
            launch {
                val found = try {
                    api.search(search.addonId, query, kind)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    return@launch
                }
                val titles = found.titles.filter { it.tmdbId > 0 && it.kind.isNotBlank() }.distinctBy { it.kind to it.tmdbId }
                val cards = if (withCards) found.cards else emptyList()
                if (titles.isNotEmpty() || cards.isNotEmpty()) send(AddonSection(search.addonId, search.label, titles, cards))
            }
        }
    }.scan(emptyList()) { sections, next -> (sections + next).sortedBy { section -> searches.indexOfFirst { it.addonId == section.addonId } } }

    /** Whether both offer the same. */
    internal fun sameAs(other: AddonWays): Boolean = ways == other.ways && searches == other.searches && catalogs == other.catalogs

    companion object {
        /** The server's answer for an addon that is not up (yet), as against an addon that is broken (500). */
        private val ADDON_NOT_UP = 502..504

        val NONE = AddonWays(emptyList(), emptyList())

        /**
         * Asks the server which addons the profile has and what each offers. Any answer other than
         * a good one (403 for a kid, 404 for an addon without a part for the apps, an addon's own error,
         * an unreadable answer) leaves that addon out; [Discovery.complete] is false when the network or the
         * server failed or an addon is not up yet (502, 503), so the caller asks again next time instead of
         * keeping a gap.
         */
        suspend fun discover(api: WaysApi): Discovery {
            val complete = AtomicBoolean(true)
            val ids = try {
                api.addons()
            } catch (e: CancellationException) {
                throw e
            } catch (e: ApiException) {
                return Discovery(NONE, complete = e.status < 500)
            } catch (e: IOException) {
                return Discovery(NONE, complete = false)
            } catch (e: Exception) {
                return Discovery(NONE, complete = true)
            }
            val infos = coroutineScope {
                ids.distinct().sorted().map { id ->
                    id to async {
                        try {
                            api.info(id)
                        } catch (e: CancellationException) {
                            throw e
                        } catch (e: ApiException) {
                            if (e.status in ADDON_NOT_UP) complete.set(false)
                            null
                        } catch (e: IOException) {
                            complete.set(false)
                            null
                        } catch (e: Exception) {
                            null
                        }
                    }
                }.map { (id, info) -> id to info.await() }
            }
            val ways = ArrayList<AddonWay>()
            val searches = ArrayList<AddonSearch>()
            val catalogs = ArrayList<AddonCatalog>()
            for ((id, info) in infos) {
                if (info == null) continue
                info.ways.filter { it.id.isNotBlank() }.mapTo(ways) { it.copy(addonId = id) }
                info.search?.label?.takeIf { it.isNotBlank() }?.let { searches += AddonSearch(id, it) }
                info.catalog?.takeIf { it.label.isNotBlank() && it.kinds.isNotEmpty() }?.let { catalogs += AddonCatalog(id, it.label, it.kinds) }
            }
            return Discovery(AddonWays(ways, searches, catalogs), complete.get())
        }
    }

    /** What [discover] found; [complete] is false when a failing network or server may have hidden an addon. */
    data class Discovery(val ways: AddonWays, val complete: Boolean)
}

/** Where the screens get the [AddonWays] of the session. */
interface WaysSource {
    suspend fun get(): AddonWays

    /** The next [get] asks the server again. */
    fun invalidate()

    /** What the addons offer from now on, each time it became something else while a page is open. */
    val changes: Flow<AddonWays> get() = emptyFlow()
}

/**
 * The [AddonWays] of the signed-in profile, asked for once and kept for the session: another
 * profile or server (a different token or address) asks again, and so does [invalidate] (the
 * home screen's pull to refresh, a way the server no longer knows). [refresh] asks without
 * forgetting (an addon started or stopped).
 */
class WaysCatalog(private val client: () -> AntresolClient?) : WaysSource {
    private val mutex = Mutex()

    /** Whose ways were asked for last. */
    @Volatile private var key: String? = null

    /** The last complete answer for [key]. */
    @Volatile private var cached: AddonWays? = null

    /** The last answer was not complete: the next [get] asks again, and [cached] stands until a complete one. */
    @Volatile private var stale = false

    /** The ways of the current session; [AddonWays.NONE] when nobody is signed in. */
    override suspend fun get(): AddonWays {
        val current = client() ?: return AddonWays.NONE
        val owner = keyOf(current)
        return mutex.withLock {
            if (key == owner && !stale) cached?.let { return@withLock it }
            val found = AddonWays.discover(current.waysApi())
            if (key != owner) {
                key = owner
                cached = found.ways.takeIf { found.complete }
                stale = !found.complete
            } else {
                keep(found)
            }
            cached ?: found.ways
        }
    }

    /** The next [get] asks the server again. */
    override fun invalidate() {
        key = null
        cached = null
    }

    private val changed = MutableSharedFlow<AddonWays>(extraBufferCapacity = 1, onBufferOverflow = BufferOverflow.DROP_OLDEST)
    override val changes: Flow<AddonWays> = changed

    /**
     * Asks the server again and tells [changes] when the answer is another one. What is known stays until then; when the
     * server or an addon does not answer, the next [get] asks once more. Nothing asked for yet: the first [get] asks anyway.
     */
    suspend fun refresh() {
        val current = client() ?: return
        val owner = keyOf(current)
        if (key != owner) return
        val found = AddonWays.discover(current.waysApi())
        mutex.withLock { if (key == owner) keep(found) }
    }

    /** Takes a later answer for the same [key]; the open pages hear of a complete one that is not what they have. */
    private fun keep(found: AddonWays.Discovery) {
        stale = !found.complete
        if (!found.complete) return
        val known = cached
        if (known != null && known.sameAs(found.ways)) return
        cached = found.ways
        changed.tryEmit(found.ways)
    }

    private fun keyOf(client: AntresolClient) = "${client.baseUrl}\u0000${client.token}"
}
