package app.antresol.core.ways

import app.antresol.core.api.ApiException
import app.antresol.core.model.CatalogItem
import app.antresol.core.model.CatalogOpened
import app.antresol.core.model.CatalogOption
import app.antresol.core.model.CatalogOptions
import app.antresol.core.model.CatalogPage
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

private class FakeCatalogApi : CatalogApi {
    var options = CatalogOptions(
        genres = listOf(CatalogOption("g1", "Drama"), CatalogOption("g2", "Comedy")),
        sorts = listOf(CatalogOption("new", "New"), CatalogOption("rating", "By rating")),
        genreSorts = listOf(CatalogOption("rating", "By rating"), CatalogOption("year", "By year")),
    )
    var optionsFailure: Exception? = null

    /** By the cursor asked with (null: the first page). */
    var pages: (String?) -> CatalogPage = { CatalogPage() }

    /** `genre sort cursor`, "-" for none. */
    val asked = mutableListOf<String>()
    var optionAsks = 0

    /** Pages wait for this one, to look at the list while they are on the way. */
    var hold: CompletableDeferred<Unit>? = null

    override suspend fun options(addonId: String, kind: String): CatalogOptions {
        optionAsks++
        optionsFailure?.let { throw it }
        return options
    }

    override suspend fun items(addonId: String, kind: String, genre: String?, sort: String?, cursor: String?): CatalogPage {
        asked += "${genre ?: "-"} ${sort ?: "-"} ${cursor ?: "-"}"
        hold?.await()
        return pages(cursor)
    }

    override suspend fun open(addonId: String, kind: String, ref: String) = CatalogOpened()
}

private fun page(vararg refs: String, cursor: String? = null) = CatalogPage(refs.map { CatalogItem(it, "Title $it") }, cursor)

@OptIn(ExperimentalCoroutinesApi::class)
class CatalogPagerTest {
    private val api = FakeCatalogApi()

    private fun TestScope.pager(): CatalogPager = CatalogPager(api, "alpha", "movie", backgroundScope).also {
        it.reload()
        runCurrent()
    }

    private val CatalogPager.refs get() = state.value.items.map { it.ref }

    @Test
    fun readsTheOptionsAndTheFirstPageWithTheDefaultSort() = runTest {
        api.pages = { page("a", "b", cursor = "c1") }
        val p = pager()
        assertEquals(listOf("- new -"), api.asked)
        assertEquals(listOf("a", "b"), p.refs)
        assertFalse(p.state.value.loading)
        assertFalse(p.state.value.ended)
        assertEquals("new", p.state.value.sort)
    }

    @Test
    fun goesOnByTheCursorAndEndsWithoutOne() = runTest {
        api.pages = { if (it == null) page("a", cursor = "c1") else page("a", "b") }
        val p = pager()
        p.loadMore()
        runCurrent()
        assertEquals(listOf("a", "b"), p.refs)
        assertTrue(p.state.value.ended)
        p.loadMore()
        runCurrent()
        assertEquals(2, api.asked.size)
    }

    @Test
    fun anEmptyPageWithACursorMeansGoOn() = runTest {
        api.pages = {
            when (it) {
                null -> page(cursor = "c1")
                "c1" -> page(cursor = "c2")
                "c2" -> page("a", cursor = "c3")
                "c3" -> page("a", cursor = "c4")
                else -> page("b")
            }
        }
        val p = pager()
        assertEquals(listOf("a"), p.refs)
        p.loadMore()
        runCurrent()
        assertEquals(listOf("a", "b"), p.refs)
    }

    @Test
    fun endlessEmptyPagesEndTheList() = runTest {
        var n = 0
        api.pages = { page(cursor = "c${n++}") }
        val p = pager()
        assertTrue(p.state.value.ended)
        assertTrue(p.state.value.items.isEmpty())
        assertFalse(p.state.value.loading)
        assertEquals(1000, api.asked.size)
    }

    /** A narrow genre of a big catalogue: hundreds of pages with nothing in them before the next title. */
    @Test
    fun aLongRunOfEmptyPagesIsReadThrough() = runTest {
        var n = 0
        api.pages = {
            n++
            if (n < 400) page(cursor = "c$n") else page("a")
        }
        val p = pager()
        assertEquals(listOf("a"), p.refs)
        assertTrue(p.state.value.ended)
    }

    @Test
    fun aCursorThatComesBackEndsTheList() = runTest {
        api.pages = { if (it == null) page("a", cursor = "c1") else page(cursor = "c1") }
        val p = pager()
        p.loadMore()
        runCurrent()
        assertTrue(p.state.value.ended)
        assertEquals(listOf("a"), p.refs)
        assertEquals(3, api.asked.size)
    }

    @Test
    fun saysWhileMoreIsBeingRead() = runTest {
        api.pages = { if (it == null) page("a", cursor = "c1") else page("b") }
        val p = pager()
        assertFalse(p.state.value.loadingMore)
        val gate = CompletableDeferred<Unit>()
        api.hold = gate
        p.loadMore()
        runCurrent()
        assertTrue(p.state.value.loadingMore)
        gate.complete(Unit)
        runCurrent()
        assertFalse(p.state.value.loadingMore)
        assertEquals(listOf("a", "b"), p.refs)
    }

    @Test
    fun aDeadCursorStartsAgainFromTheFirstPageAndKeepsWhatIsShown() = runTest {
        var dead = true
        api.pages = {
            when {
                it == null && dead -> page("a", "b", cursor = "old")
                it == null -> page("new", "a", cursor = "fresh")
                it == "old" -> { dead = false; throw ApiException(400, "bad cursor") }
                else -> page("b", "c")
            }
        }
        val p = pager()
        p.loadMore()
        runCurrent()
        // nothing shown moves; what the first page has now is added below
        assertEquals(listOf("a", "b", "new"), p.refs)
        p.loadMore()
        runCurrent()
        assertEquals(listOf("a", "b", "new", "c"), p.refs)
    }

    @Test
    fun aCatalogueWhoseEveryCursorIsDeadDoesNotGoRound() = runTest {
        api.pages = { if (it == null) page("a", cursor = "x") else throw ApiException(400, "bad cursor") }
        val p = pager()
        p.loadMore()
        runCurrent()
        assertTrue(p.state.value.ended)
        assertEquals(listOf("a"), p.refs)
        assertEquals(listOf("- new -", "- new x", "- new -", "- new x"), api.asked)
    }

    @Test
    fun aFailedNextPageKeepsTheCardsAndIsAskedAgain() = runTest {
        var fails = true
        api.pages = {
            when {
                it == null -> page("a", cursor = "c1")
                fails -> throw IOException("down")
                else -> page("b")
            }
        }
        val p = pager()
        p.loadMore()
        runCurrent()
        assertEquals(listOf("a"), p.refs)
        assertNull(p.state.value.failure)
        fails = false
        p.loadMore()
        runCurrent()
        assertEquals(listOf("a", "b"), p.refs)
    }

    @Test
    fun aFailedFirstPageIsSaidAndReloadAsksAgain() = runTest {
        api.optionsFailure = ApiException(502, "no")
        val p = pager()
        assertNotNull(p.state.value.failure)
        assertFalse(p.state.value.loading)
        api.optionsFailure = null
        api.pages = { page("a") }
        p.reload()
        runCurrent()
        assertNull(p.state.value.failure)
        assertEquals(listOf("a"), p.refs)
        assertEquals(2, api.optionAsks)
    }

    @Test
    fun aGenreHasItsOwnSorts() = runTest {
        api.pages = { page("a") }
        val p = pager()
        p.chooseSort("rating")
        runCurrent()
        p.chooseGenre("g1")
        runCurrent()
        // the sort both lists have stays chosen
        assertEquals("g1 rating -", api.asked.last())
        p.chooseSort("year")
        runCurrent()
        p.chooseGenre(null)
        runCurrent()
        assertEquals("- new -", api.asked.last())
        assertEquals(1, api.optionAsks)
    }

    @Test
    fun aGenreWithoutSortsOfItsOwnSendsNone() = runTest {
        api.options = api.options.copy(genreSorts = emptyList())
        api.pages = { page("a") }
        val p = pager()
        p.chooseGenre("g2")
        runCurrent()
        assertEquals("g2 - -", api.asked.last())
        assertTrue(p.state.value.sorts.isEmpty())
    }
}
