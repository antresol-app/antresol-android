package app.antresol.tv.ui.browse

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.antresol.core.model.AddonWay
import app.antresol.core.model.CatalogItem
import app.antresol.core.model.WayRole
import app.antresol.core.ways.AddonCatalog
import app.antresol.core.ways.AddonWays
import app.antresol.core.ways.CatalogApi
import app.antresol.core.ways.CatalogPager
import app.antresol.core.ways.WayCall
import app.antresol.core.ways.WayTarget
import app.antresol.core.ways.WaysApi
import app.antresol.core.ways.WaysController
import app.antresol.core.ways.WaysSource
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.launch

/** What opening a title of a catalogue asks of the page. */
sealed interface CatalogEvent {
    /** The title's own page. */
    data class Title(val tmdbId: Long) : CatalogEvent

    data class Failed(val error: Throwable) : CatalogEvent
}

/**
 * The catalogues the addons have for one [kind] (`movie` or `series`) beside the library, and which of them a tab's grid
 * shows. The choice is [choices]' (the app's: until it closes).
 */
class CatalogViewModel(
    val kind: String,
    private val source: WaysSource,
    private val api: CatalogApi,
    waysApi: WaysApi,
    maxHeight: suspend () -> Int?,
    private val choices: MutableMap<String, String>,
) : ViewModel() {
    var catalogs: List<AddonCatalog> by mutableStateOf(emptyList())
        private set

    private var asked by mutableStateOf(false)
    private var chosen: String? by mutableStateOf(choices[kind])

    /** A catalogue was chosen before and the addons have not answered yet. */
    val pending: Boolean get() = !asked && chosen != null

    /** The catalogue shown; null: the library. */
    val selected: AddonCatalog? get() = catalogs.firstOrNull { it.addonId == chosen }

    /** The step sheet of a title that is no TMDB one, and what its run answers. */
    val ways = WaysController(waysApi, source, viewModelScope, maxHeight)

    private val pagers = HashMap<String, CatalogPager>()
    private val results = Channel<CatalogEvent>(Channel.UNLIMITED)
    val events = results.receiveAsFlow()

    private var openJob: Job? = null
    private var loadJob: Job? = null

    init {
        load()
    }

    /** Asks which addons have a catalogue (the session's answer, kept), and follows it while the tab is there. */
    fun load() {
        loadJob?.cancel()
        loadJob = viewModelScope.launch {
            show(source.get())
            source.changes.collect(::show)
        }
    }

    private fun show(all: AddonWays) {
        catalogs = all.catalogs.filter { kind in it.kinds }
        asked = true
    }

    /** [catalog] is what the grid shows now; null: the library. */
    fun select(catalog: AddonCatalog?) {
        cancelOpen()
        chosen = catalog?.addonId
        if (catalog == null) choices.remove(kind) else choices[kind] = catalog.addonId
    }

    /** The titles of [catalog], read on first use and kept while the tab is. */
    fun pager(catalog: AddonCatalog): CatalogPager =
        pagers.getOrPut(catalog.addonId) { CatalogPager(api, catalog.addonId, kind, viewModelScope).also { it.reload() } }

    /** A title picked: its page, or the step sheet of the way that can play it. */
    fun open(catalog: AddonCatalog, item: CatalogItem) {
        if (openJob?.isActive == true) return
        openJob = viewModelScope.launch {
            try {
                val opened = api.open(catalog.addonId, kind, item.ref)
                if (opened.tmdbId > 0) {
                    results.send(CatalogEvent.Title(opened.tmdbId))
                } else if (opened.way.isNotEmpty() && opened.ref.isNotEmpty()) {
                    val way = source.get().ways.firstOrNull { it.addonId == catalog.addonId && it.id == opened.way }
                        ?: AddonWay(id = opened.way, label = catalog.label, role = WayRole.WATCH, kinds = listOf(kind), addonId = catalog.addonId)
                    val target = WayTarget(kind, 0, inLibrary = false, title = item.title, poster = item.poster, ref = opened.ref)
                    ways.start(WayCall(way, target), choose = true)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                results.send(CatalogEvent.Failed(e))
            }
        }
    }

    /** The viewer went elsewhere: an answer still to come opens nothing. */
    fun cancelOpen() {
        openJob?.cancel()
    }
}
