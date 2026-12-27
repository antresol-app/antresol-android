package app.antresol.core.ways

import app.antresol.core.api.AntresolClient
import app.antresol.core.api.ApiException
import app.antresol.core.model.CatalogItem
import app.antresol.core.model.CatalogOpened
import app.antresol.core.model.CatalogOption
import app.antresol.core.model.CatalogOptions
import app.antresol.core.model.CatalogPage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** The server calls of an addon's catalogue (`x/app/catalog`); [AntresolClient.catalogApi] is the real one. */
interface CatalogApi {
    suspend fun options(addonId: String, kind: String): CatalogOptions
    suspend fun items(addonId: String, kind: String, genre: String?, sort: String?, cursor: String?): CatalogPage
    suspend fun open(addonId: String, kind: String, ref: String): CatalogOpened
}

fun AntresolClient.catalogApi(): CatalogApi = object : CatalogApi {
    private val client = this@catalogApi

    override suspend fun options(addonId: String, kind: String) = client.catalogOptions(addonId, kind)
    override suspend fun items(addonId: String, kind: String, genre: String?, sort: String?, cursor: String?) =
        client.catalogItems(addonId, kind, genre, sort, cursor)

    override suspend fun open(addonId: String, kind: String, ref: String) = client.catalogOpen(addonId, kind, ref)
}

/** What the grid of a catalogue shows. */
data class CatalogState(
    val options: CatalogOptions = CatalogOptions(),
    /** The chosen genre's id; null: all. */
    val genre: String? = null,
    /** The chosen sort's id, one of [sorts]; null when there are none. */
    val sort: String? = null,
    val items: List<CatalogItem> = emptyList(),
    /** The first page is on its way. */
    val loading: Boolean = true,
    /** More is being read below [items]. */
    val loadingMore: Boolean = false,
    /** It did not come. */
    val failure: Throwable? = null,
    /** There is nothing after [items]. */
    val ended: Boolean = false,
) {
    /** The sorts that work with what is chosen: with a genre only [CatalogOptions.genreSorts]. */
    val sorts: List<CatalogOption> get() = if (genre == null) options.sorts else options.genreSorts
}

/**
 * The endless list of one addon's catalogue of one [kind]: its genres and sorts, the titles page by page. A page with
 * nothing new is passed over (a narrow genre may bring a long run of them), and a cursor the server no longer takes
 * (400) starts the walk again from the first page, keeping what is shown where it is.
 */
class CatalogPager(
    private val api: CatalogApi,
    private val addonId: String,
    private val kind: String,
    private val scope: CoroutineScope,
) {
    private val flow = MutableStateFlow(CatalogState())
    val state: StateFlow<CatalogState> = flow.asStateFlow()

    private var job: Job? = null
    private var cursor: String? = null
    private var hasOptions = false

    /** The first page again (and, not read yet, the genres and sorts). */
    fun reload() {
        job?.cancel()
        cursor = null
        flow.update { it.copy(items = emptyList(), loading = true, loadingMore = false, failure = null, ended = false) }
        job = scope.launch {
            try {
                if (!hasOptions) {
                    val options = api.options(addonId, kind).let { o ->
                        CatalogOptions(o.genres.named(), o.sorts.named(), o.genreSorts.named())
                    }
                    hasOptions = true
                    flow.update { it.copy(options = options).let { s -> s.copy(sort = s.sorts.firstOrNull()?.id) } }
                }
                read(emptyList())
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                flow.update { it.copy(loading = false, failure = e) }
            }
        }
    }

    /** [id] of a genre of the options; null: all. A sort that does not go with it gives way to the list's first. */
    fun chooseGenre(id: String?) {
        if (id == flow.value.genre) return
        flow.update { old ->
            val next = old.copy(genre = id)
            next.copy(sort = (next.sorts.firstOrNull { it.id == old.sort } ?: next.sorts.firstOrNull())?.id)
        }
        reload()
    }

    fun chooseSort(id: String) {
        if (id == flow.value.sort) return
        flow.update { it.copy(sort = id) }
        reload()
    }

    /** The viewer nears the end of what is there. */
    fun loadMore() {
        val s = flow.value
        if (s.loading || s.ended || s.failure != null || job?.isActive == true) return
        flow.update { it.copy(loadingMore = true) }
        job = scope.launch {
            try {
                read(s.items)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // What is there stays; the next card near the end asks again.
                flow.update { it.copy(loadingMore = false) }
            }
        }
    }

    /** Reads on from [cursor] until something new is there or the end is. */
    private suspend fun read(shown: List<CatalogItem>) {
        val known = shown.mapTo(HashSet()) { it.ref }
        val s = flow.value
        var restarted = false
        var fruitless = 0
        // The cursors this walk got: one that comes back would go round for ever.
        val walked = HashSet<String>()
        while (true) {
            val at = cursor
            val page = try {
                api.items(addonId, kind, s.genre, s.sort, at)
            } catch (e: ApiException) {
                if (e.status != BAD_CURSOR || at == null) throw e
                // Once: a catalogue whose every cursor is dead ends here rather than going round.
                if (restarted) {
                    end(shown)
                    return
                }
                restarted = true
                cursor = null
                walked.clear()
                continue
            }
            cursor = page.cursor?.takeIf { it.isNotEmpty() }
            val fresh = page.items.filter { it.ref.isNotEmpty() && known.add(it.ref) }
            if (fresh.isNotEmpty()) {
                flow.update { it.copy(items = shown + fresh, loading = false, loadingMore = false, ended = cursor == null) }
                return
            }
            val next = cursor
            if (next == null || !walked.add(next) || ++fruitless >= MAX_FRUITLESS_PAGES) {
                end(shown)
                return
            }
        }
    }

    private fun end(shown: List<CatalogItem>) {
        flow.update { it.copy(items = shown, loading = false, loadingMore = false, ended = true) }
    }

    private fun List<CatalogOption>.named() = filter { it.id.isNotEmpty() && it.label.isNotBlank() }.distinctBy { it.id }

    private companion object {
        const val BAD_CURSOR = 400

        /**
         * Pages with nothing new, one after another, after which there is nothing to wait for: more than a whole big
         * catalogue has, so it only stops a server that never ends.
         */
        const val MAX_FRUITLESS_PAGES = 1000
    }
}
