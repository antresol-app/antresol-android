package app.antresol.tv.ui.browse

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.gestures.stopScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridItemInfo
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Text
import app.antresol.core.model.Card
import app.antresol.core.model.CatalogItem
import app.antresol.core.ways.AddonCatalog
import app.antresol.core.ways.WayPlayback
import app.antresol.tv.ui.components.CaptionRoom
import app.antresol.tv.ui.components.CardShape
import app.antresol.tv.ui.components.CardSizes
import app.antresol.tv.ui.components.ErrorView
import app.antresol.tv.ui.components.FocusMemory
import app.antresol.tv.ui.components.GlassNotice
import app.antresol.tv.ui.components.HeldSteps
import app.antresol.tv.ui.components.LoadingView
import app.antresol.tv.ui.components.MediaCard
import app.antresol.tv.ui.components.MenuPill
import app.antresol.tv.ui.components.MessageView
import app.antresol.tv.ui.components.OptionsPanel
import app.antresol.tv.ui.components.PillButton
import app.antresol.tv.ui.components.ScreenPaddingH
import app.antresol.tv.ui.components.SegmentedPills
import app.antresol.tv.ui.components.TopNavHeight
import app.antresol.tv.ui.components.TvIcons
import app.antresol.tv.ui.components.VerticalShelfScrolling
import app.antresol.tv.ui.components.rememberFocusMemory
import app.antresol.tv.ui.components.rememberHeldSteps
import app.antresol.tv.ui.components.remembersFocus
import app.antresol.tv.ui.components.remembersGroupFocus
import app.antresol.tv.ui.components.trapHorizontalFocus
import app.antresol.tv.ui.detail.WayStepPanel
import app.antresol.ui.LoadState
import app.antresol.ui.R
import app.antresol.ui.playback.MenuOption
import app.antresol.ui.theme.Antresol
import app.antresol.ui.theme.AntresolMotion
import app.antresol.ui.userMessage
import app.antresol.ui.ways.Attach
import app.antresol.ui.ways.pickerState
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Distance from the end of the loaded cards at which the next page is requested. */
private const val PREFETCH_DISTANCE = 18

/** The addons' catalogues beside a library grid, and what their titles open. */
class GridCatalog(
    val viewModel: CatalogViewModel,
    val onOpenTitle: (tmdbId: Long) -> Unit,
    val onPlayWay: (WayPlayback) -> Unit,
    val onPanelOpenChanged: (Boolean) -> Unit,
)

/** The menu a catalogue's pill opens. */
private enum class CatalogMenu { Genre, Sort }

private const val SWITCH_KEY = "header/switch"
private const val GENRE_KEY = "header/genre"
private const val CATALOG_SORT_KEY = "header/catalogSort"

/** How long a failed or finished open says so. */
private const val NOTICE_MS = 5_000L

/**
 * A library grid (Movies, Shows, albums, artists, playlists): page title, segmented sort pills,
 * an optional Shuffle pill (genre albums), and the cards in the source's shape.
 *
 * With [catalog], Movies and Shows have a switch beside the title (the library, or an addon's catalogue) when some addon
 * has one for them; a catalogue shows in the same grid with a genre pill and a sort pill.
 *
 * The grid scrolls in the area below the top navigation and never under it, so the navigation
 * stays up; the columns share the width the fixed card size leaves over, so the first and last
 * column sit on the page gutters alike.
 */
@Composable
fun CardGridScreen(
    title: String,
    viewModel: CardGridViewModel,
    onOpen: (Card) -> Unit,
    onScrolledToTop: (Boolean) -> Unit,
    canTakeFocus: () -> Boolean,
    onShuffle: (() -> Unit)? = null,
    catalog: GridCatalog? = null,
) {
    val focus = rememberFocusMemory()
    val gridState = rememberLazyGridState()
    // Nothing scrolls under the navigation, so it never needs to fade out.
    LaunchedEffect(Unit) { onScrolledToTop(true) }

    val source = viewModel.source
    val sortLabels = source.sorts.map { stringResource(it.label) }
    val cardWidth = when (source.shape) {
        CardShape.Poster -> CardSizes.posterWidth
        CardShape.Wide -> CardSizes.wideWidth
        CardShape.Square, CardShape.Round -> CardSizes.squareWidth
    }
    val state = viewModel.state
    val tabs = catalog?.viewModel
    val selected = tabs?.selected
    val pager = remember(tabs, selected?.addonId) { selected?.let { tabs.pager(it) } }
    val found = pager?.state?.collectAsState()?.value
    // A catalogue was chosen and the addons have not been asked yet: neither grid is this one's.
    val pending = tabs?.pending == true
    val firstKey = when {
        pending -> null
        selected != null -> found?.items?.firstOrNull()?.let { catalogKey(selected, it) }
        else -> (state as? LoadState.Ready)?.value?.cards?.firstOrNull()?.let { gridKey(it) }
    }
    // Restore focus once per arrival; later reloads (a new sort) leave focus on the sort pills.
    var arrived by remember { mutableStateOf(false) }
    LaunchedEffect(firstKey) {
        if (firstKey == null || arrived) return@LaunchedEffect
        arrived = true
        // Entered later from the nav (it had focus on arrival), the grid starts on its first card.
        focus.prefer(firstKey)
        focus.restore(firstKey, canTakeFocus)
    }

    // Back from deep in the grid returns to its top first, as on Home; from there it leaves.
    val scope = rememberCoroutineScope()
    // The header is the grid's row 0, so a card below the first row of cards is in row 2 or further down.
    val deep by remember(focus) {
        derivedStateOf {
            val focused = gridState.layoutInfo.visibleItemsInfo.firstOrNull { it.key == focus.focusedKey }
            gridState.firstVisibleItemIndex > 0 || (focused?.row ?: 0) > 1
        }
    }
    BackHandler(enabled = firstKey != null && deep && canTakeFocus()) {
        scope.launch {
            gridState.animateScrollToItem(0)
            // The first card, not the remembered one, which is the place just left.
            firstKey?.let { focus.requesters.tryRequestFocus(it) }
        }
    }

    var menu by remember { mutableStateOf<CatalogMenu?>(null) }
    val picker = tabs?.ways.pickerState()
    // Where focus goes back to when a menu or a step sheet closes.
    var returnKey by remember { mutableStateOf(SWITCH_KEY) }
    var notice by remember { mutableStateOf<String?>(null) }
    val resources = LocalContext.current.resources
    if (catalog != null) {
        catalog.viewModel.ways.Attach(null, resources, onPlay = catalog.onPlayWay, onText = { notice = it })
        val onOpenTitle by rememberUpdatedState(catalog.onOpenTitle)
        LaunchedEffect(catalog.viewModel) {
            catalog.viewModel.events.collect { event ->
                when (event) {
                    is CatalogEvent.Title -> onOpenTitle(event.tmdbId)
                    is CatalogEvent.Failed -> notice = event.error.userMessage(resources)
                }
            }
        }
        val panelOpen = menu != null || picker != null
        var hadPanel by remember { mutableStateOf(false) }
        LaunchedEffect(panelOpen) {
            catalog.onPanelOpenChanged(panelOpen)
            if (panelOpen) {
                hadPanel = true
            } else if (hadPanel) {
                hadPanel = false
                focus.giveBack(returnKey, SWITCH_KEY)
            }
        }
    }
    LaunchedEffect(notice) {
        if (notice != null) {
            delay(NOTICE_MS)
            notice = null
        }
    }
    // A short page leaves the screen unfilled and no card near the end to ask for the next one.
    LaunchedEffect(pager, found?.items) {
        if (found != null && !found.ended && found.items.size in 1 until PREFETCH_DISTANCE) pager.loadMore()
    }

    val cardKeys: List<String> = when {
        pending -> emptyList()
        selected != null -> remember(selected, found?.items) { found?.items.orEmpty().map { catalogKey(selected, it) } }
        else -> (state as? LoadState.Ready)?.value?.cards.let { cards -> remember(cards) { cards.orEmpty().map(::gridKey) } }
    }
    val rows = rememberGridRows(gridState, focus, cardKeys, aspect = (if (selected != null) CardShape.Poster else source.shape).aspect)

    Box(Modifier.fillMaxSize()) {
    VerticalShelfScrolling(leadingFraction = GridLeading) {
        LazyVerticalGrid(
            columns = GridCells.FixedSize(cardWidth),
            state = gridState,
            // Room above the first row for its focus lift and glow inside the clipped area.
            contentPadding = PaddingValues(start = ScreenPaddingH, end = ScreenPaddingH, top = 8.dp, bottom = 48.dp),
            horizontalArrangement = EvenColumns(18.dp),
            verticalArrangement = Arrangement.spacedBy(26.dp),
            modifier = Modifier
                .fillMaxSize()
                .padding(top = TopNavHeight)
                .clipToBounds()
                .trapHorizontalFocus()
                .onPreviewKeyEvent(rows::onKey)
                .focusGroup(),
        ) {
            item(key = "header", span = { GridItemSpan(maxLineSpan) }, contentType = "header") {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    val switch = tabs?.catalogs.orEmpty()
                    // The free width is after the title (or the switch beside it), so the pills sit flush right.
                    Text(
                        title,
                        style = Antresol.typography.pageTitle,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = if (switch.isEmpty()) Modifier.weight(1f) else Modifier,
                    )
                    if (switch.isNotEmpty()) {
                        SegmentedPills(
                            options = listOf(stringResource(R.string.catalog_library)) + switch.map { it.label },
                            selectedIndex = switch.indexOf(selected) + 1,
                            onSelect = { tabs?.select(switch.getOrNull(it - 1)) },
                            modifier = Modifier.padding(start = 16.dp).remembersGroupFocus(focus, SWITCH_KEY),
                        )
                        Spacer(Modifier.weight(1f))
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically) {
                        if (selected != null && found != null) {
                            if (found.options.genres.isNotEmpty()) {
                                val genre = found.options.genres.firstOrNull { it.id == found.genre }?.label ?: stringResource(R.string.catalog_all_genres)
                                val said = stringResource(R.string.catalog_genre) + ": " + genre
                                MenuPill(
                                    text = genre,
                                    onClick = {
                                        returnKey = GENRE_KEY
                                        menu = CatalogMenu.Genre
                                    },
                                    modifier = Modifier.remembersFocus(focus, GENRE_KEY).testTag("catalog-genre").semantics { contentDescription = said },
                                )
                            }
                            found.sorts.firstOrNull { it.id == found.sort }?.let { sort ->
                                val said = stringResource(R.string.catalog_show) + ": " + sort.label
                                MenuPill(
                                    text = sort.label,
                                    onClick = {
                                        returnKey = CATALOG_SORT_KEY
                                        menu = CatalogMenu.Sort
                                    },
                                    modifier = Modifier.remembersFocus(focus, CATALOG_SORT_KEY).testTag("catalog-sort").semantics { contentDescription = said },
                                )
                            }
                        } else if (onShuffle != null) {
                            PillButton(
                                stringResource(R.string.action_shuffle),
                                onClick = onShuffle,
                                icon = TvIcons.Shuffle,
                                modifier = Modifier.remembersFocus(focus, "header/shuffle"),
                            )
                        }
                        if (selected == null && sortLabels.size > 1) {
                            SegmentedPills(
                                options = sortLabels,
                                selectedIndex = viewModel.sortIndex,
                                onSelect = viewModel::select,
                                modifier = Modifier.remembersGroupFocus(focus, "header/sort"),
                            )
                        }
                    }
                }
            }
            if (selected != null && found != null) {
                when {
                    found.items.isNotEmpty() -> {
                        itemsIndexed(
                            found.items,
                            key = { _, item -> catalogKey(selected, item) },
                            contentType = { _, _ -> "card" },
                        ) { index, item ->
                            val key = catalogKey(selected, item)
                            MediaCard(
                                card = Card(kind = tabs.kind, title = item.title, year = item.year, poster = item.poster, badges = item.badges),
                                onClick = {
                                    returnKey = key
                                    notice = null
                                    tabs.open(selected, item)
                                },
                                shape = CardShape.Poster,
                                surfaceModifier = Modifier
                                    .remembersFocus(focus, key)
                                    .onFocusChanged {
                                        if (it.isFocused && index >= found.items.size - PREFETCH_DISTANCE) pager.loadMore()
                                    },
                            )
                        }
                        if (found.loadingMore) {
                            item(key = "catalog-more", span = { GridItemSpan(maxLineSpan) }) {
                                Box(Modifier.padding(vertical = 24.dp).testTag("catalog-more")) { LoadingView() }
                            }
                        }
                    }
                    found.loading -> item(span = { GridItemSpan(maxLineSpan) }) { Box(Modifier.padding(top = 120.dp)) { LoadingView() } }
                    found.failure != null -> item(span = { GridItemSpan(maxLineSpan) }) {
                        Box(Modifier.padding(top = 60.dp)) {
                            // It takes focus only on a page that has none yet: the switch or a pill keeps it.
                            ErrorView(found.failure!!, onRetry = pager::reload, takeFocus = focus.focusedKey == null && canTakeFocus())
                        }
                    }
                    else -> item(span = { GridItemSpan(maxLineSpan) }) {
                        Box(Modifier.padding(top = 120.dp)) { MessageView(stringResource(R.string.state_empty)) }
                    }
                }
            } else if (pending) {
                item(span = { GridItemSpan(maxLineSpan) }) { Box(Modifier.padding(top = 120.dp)) { LoadingView() } }
            } else when (state) {
                LoadState.Loading -> item(span = { GridItemSpan(maxLineSpan) }) { Box(Modifier.padding(top = 120.dp)) { LoadingView() } }
                is LoadState.Failed -> item(span = { GridItemSpan(maxLineSpan) }) {
                    Box(Modifier.padding(top = 60.dp)) { ErrorView(state.error, onRetry = viewModel::reload, takeFocus = canTakeFocus()) }
                }
                is LoadState.Ready ->
                    if (state.value.cards.isEmpty()) {
                        item(span = { GridItemSpan(maxLineSpan) }) {
                            Box(Modifier.padding(top = 120.dp)) { MessageView(stringResource(R.string.state_empty)) }
                        }
                    } else {
                        val cards = state.value.cards
                        itemsIndexed(cards, key = { _, card -> gridKey(card) }, contentType = { _, _ -> "card" }) { index, card ->
                            MediaCard(
                                card = card,
                                onClick = { onOpen(card) },
                                shape = source.shape,
                                surfaceModifier = Modifier
                                    .remembersFocus(focus, gridKey(card))
                                    .onFocusChanged {
                                        if (it.isFocused && index >= cards.size - PREFETCH_DISTANCE) viewModel.loadMore()
                                    },
                            )
                        }
                    }
            }
        }
    }
    val open = menu
    if (open != null && found != null && pager != null) {
        val options = when (open) {
            CatalogMenu.Genre -> listOf(MenuOption(stringResource(R.string.catalog_all_genres), found.genre == null) { pager.chooseGenre(null) }) +
                found.options.genres.map { genre -> MenuOption(genre.label, found.genre == genre.id) { pager.chooseGenre(genre.id) } }
            CatalogMenu.Sort -> found.sorts.map { sort -> MenuOption(sort.label, found.sort == sort.id) { pager.chooseSort(sort.id) } }
        }
        OptionsPanel(
            title = stringResource(if (open == CatalogMenu.Genre) R.string.catalog_genre else R.string.catalog_show),
            options = options,
            onDismiss = { menu = null },
        )
    }
    if (picker != null && tabs != null) WayStepPanel(picker, onChoose = tabs.ways::choose, onBack = tabs.ways::back)
    notice?.let { GlassNotice(it, Modifier.align(Alignment.BottomCenter).padding(bottom = 32.dp)) }
    }
}

/** The zone of the grid the focused card is kept in: this much of its height is left above it, and [CaptionRoom] below it. */
private const val GridLeading = 0.12f

@Composable
private fun rememberGridRows(grid: LazyGridState, focus: FocusMemory, keys: List<String>, aspect: Float): GridRows {
    val rows = remember(grid, focus) { GridRows(grid, focus) }
    rows.keys = keys
    rows.aspect = aspect
    rows.captionRoom = with(LocalDensity.current) { CaptionRoom.toPx() }
    rows.scope = rememberCoroutineScope()
    rows.steps = rememberHeldSteps(rows::move)
    return rows
}

/**
 * Up and Down in the grid: one row, the same column. Left to the focus search, Down from a card whose next row is not
 * composed yet composes only that row's first card and goes there, whatever the column. At the grid's first row a held Up
 * stops; a press of its own goes on to the header.
 */
private class GridRows(private val grid: LazyGridState, private val focus: FocusMemory) {
    /** The cards' keys in order; card 0 is the grid's item 1, after the header. */
    var keys: List<String> = emptyList()

    /** The width of the cards' artwork over its height, and the room under it, in pixels. */
    var aspect = AntresolMotion.POSTER_ASPECT
    var captionRoom = 0f
    lateinit var steps: HeldSteps
    lateinit var scope: CoroutineScope
    private var held = false

    // The card the last move went to: it may be off the screen for a moment when the TV falls behind.
    private var reached = -1

    // The focused card: from the row on screen, so that a key of another place (the header) is none.
    private fun focusedCard(): Int {
        val key = focus.focusedKey ?: return -1
        val item = grid.layoutInfo.visibleItemsInfo.firstOrNull { it.key == key }
            ?: return if (keys.getOrNull(reached) == key) reached else -1
        return if (keys.getOrNull(item.index - 1) == key) item.index - 1 else -1
    }

    private fun columns() = (grid.layoutInfo.visibleItemsInfo.maxOfOrNull { it.column } ?: 0) + 1

    fun onKey(event: KeyEvent): Boolean {
        if (event.type != KeyEventType.KeyDown) {
            if (held) rest()
            return false
        }
        val down = event.key == Key.DirectionDown
        if (!down && event.key != Key.DirectionUp) {
            steps.flush()
            held = false
            return false
        }
        val repeated = event.nativeKeyEvent.repeatCount > 0
        // The smooth scroll of the first press would go on under the rows put in place by the repeats.
        if (repeated && !held) scope.launch { grid.stopScroll() }
        held = repeated
        var card = focusedCard()
        if (card in 0 until columns()) {
            steps.flush()
            card = focusedCard()
        }
        if (card < 0) return false
        if (!down && card < columns()) return held
        steps.step(if (down) 1 else -1, atMostOne = repeated)
        return true
    }

    /** The held key is let go: whatever moved the grid meanwhile, the focused card ends whole in its zone. */
    private fun rest() {
        steps.flush()
        held = false
        scope.launch {
            grid.stopScroll()
            val card = focusedCard()
            val by = grid.layoutInfo.visibleItemsInfo.firstOrNull { it.index == card + 1 }?.let(::outOfZone) ?: return@launch
            if (card >= 0 && abs(by) > 1f) grid.animateScrollBy(by)
        }
    }

    private fun outOfZone(item: LazyGridItemInfo, moved: Int = 0): Float {
        val info = grid.layoutInfo
        val height = info.viewportSize.height
        val top = item.offset.y - info.viewportStartOffset + moved
        // The caption is under the focused artwork, in the room the zone leaves.
        val artwork = item.size.width / aspect
        val end = height - captionRoom
        val start = height * GridLeading
        return if (top < start) top - start else (top + minOf(artwork, end - start) - end).coerceAtLeast(0f)
    }

    /** Moves focus by [delta] rows; past the last row's end, to the last card. */
    fun move(delta: Int) {
        val from = focusedCard()
        if (from < 0) return
        val columns = columns()
        val lastRow = keys.lastIndex / columns
        val row = (from / columns + delta).coerceIn(0, lastRow)
        if (row == from / columns) return
        val target = (row * columns + from % columns).coerceAtMost(keys.lastIndex)
        scrollTo(from, target, row - from / columns)
        if (focus.requesters.requestFocus(keys[target])) reached = target
    }

    /**
     * Has [target] composed, scrolling no further than that: bringing the focused card into its zone does the rest,
     * smoothly. With the key [held] the card goes to its zone at once, for a scroll started anew by every repeat lags behind.
     */
    private fun scrollTo(from: Int, target: Int, rows: Int) {
        val index = target + 1
        val here = grid.layoutInfo.visibleItemsInfo.firstOrNull { it.index == from + 1 }
        if (held && here != null) {
            val by = outOfZone(here, moved = rows * (here.size.height + grid.layoutInfo.mainAxisItemSpacing))
            if (by != 0f) grid.dispatchRawDelta(by)
        }
        var tries = 0
        while (grid.layoutInfo.visibleItemsInfo.none { it.index == index } && tries++ < abs(rows) * 4 + 4) {
            val info = grid.layoutInfo
            val first = info.visibleItemsInfo.firstOrNull() ?: return
            val last = info.visibleItemsInfo.last()
            val by = if (index > last.index) {
                (last.offset.y + last.size.height + info.mainAxisItemSpacing - info.viewportEndOffset + 1).coerceAtLeast(1)
            } else {
                (first.offset.y - info.mainAxisItemSpacing - info.viewportStartOffset - 1).coerceAtMost(-1)
            }
            if (grid.dispatchRawDelta(by.toFloat()) == 0f) return
        }
    }
}

private fun gridKey(card: Card) = "grid/${card.kind}/${card.id}"

private fun catalogKey(catalog: AddonCatalog, item: CatalogItem) = "catalog/${catalog.addonId}/${item.ref}"

/**
 * Columns at least [spacing] apart that share what a whole number of fixed-size columns leaves
 * over, so the first column starts on the start gutter and the last one ends on the end gutter.
 */
private class EvenColumns(override val spacing: Dp) : Arrangement.Horizontal {
    override fun Density.arrange(totalSize: Int, sizes: IntArray, layoutDirection: LayoutDirection, outPositions: IntArray) {
        if (sizes.size < 2) {
            with(Arrangement.Start) { arrange(totalSize, sizes, layoutDirection, outPositions) }
            return
        }
        val gap = (totalSize - sizes.sum()).coerceAtLeast(0).toFloat() / (sizes.size - 1)
        var x = 0f
        for (i in sizes.indices) {
            val start = x.roundToInt()
            outPositions[i] = if (layoutDirection == LayoutDirection.Ltr) start else totalSize - start - sizes[i]
            x += sizes[i] + gap
        }
    }
}
