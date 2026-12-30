package app.antresol.mobile.ui.search

import androidx.annotation.StringRes
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import app.antresol.core.model.AddonCard
import app.antresol.core.model.Card
import app.antresol.core.model.CardKey
import app.antresol.core.model.Kind
import app.antresol.core.model.KidCandidate
import app.antresol.core.model.KidRequest
import app.antresol.core.model.RequestStatus
import app.antresol.core.model.Track
import app.antresol.core.model.WayState
import app.antresol.core.requests.AskCards
import app.antresol.core.ways.CardLook
import app.antresol.core.ways.SearchCardsController
import app.antresol.core.ways.WayOutcome
import app.antresol.core.ways.cardLook
import app.antresol.mobile.R
import app.antresol.mobile.playback.PlaybackConnection
import app.antresol.mobile.ui.components.SearchCardView
import app.antresol.mobile.ui.detail.NoticeSnackbars
import app.antresol.mobile.ui.detail.WayStepSheet
import app.antresol.ui.LoadState
import app.antresol.mobile.ui.LocalBottomBarPadding
import app.antresol.mobile.ui.LocalMediaUrls
import app.antresol.mobile.ui.browse.GridSource
import app.antresol.mobile.ui.browse.OpenGrid
import app.antresol.mobile.ui.components.EmptyView
import app.antresol.mobile.ui.components.ErrorView
import app.antresol.mobile.ui.components.GlassTextField
import app.antresol.mobile.ui.components.LoadingView
import app.antresol.mobile.ui.components.MobileIcons
import app.antresol.mobile.ui.components.PageGutter
import app.antresol.mobile.ui.components.PageTitle
import app.antresol.mobile.ui.components.PrimaryPillButton
import app.antresol.mobile.ui.components.SectionTitle
import app.antresol.mobile.ui.components.SegmentedPills
import app.antresol.mobile.ui.components.Shelf
import app.antresol.mobile.ui.components.TabHeader
import app.antresol.mobile.ui.components.focusClickable
import app.antresol.mobile.ui.shell.NavTab
import app.antresol.ui.R as UiR
import app.antresol.ui.components.AntresolIcons
import app.antresol.ui.components.ArtworkImage
import app.antresol.ui.format.Durations
import app.antresol.ui.requests.RequestStatusPill
import app.antresol.ui.requests.TitleRequest
import app.antresol.ui.requests.requestKindLabel
import app.antresol.ui.requests.requestBadgeLabel
import app.antresol.ui.theme.Antresol
import app.antresol.ui.theme.AntresolColors
import app.antresol.ui.theme.AntresolGradients
import app.antresol.ui.theme.AntresolShapes
import app.antresol.ui.theme.AntresolSpacing
import app.antresol.ui.userMessage

/** The search field takes a pasted address as it is: nothing capitalises or corrects it. */
internal val SearchKeyboard = KeyboardOptions(
    capitalization = KeyboardCapitalization.None,
    autoCorrectEnabled = false,
    imeAction = ImeAction.Search,
)

/**
 * Search: field, kind filter pills, then results; with an empty query the colourful Browse tiles.
 * Opening the tab with an empty query focuses the field (keyboard up); scrolling hides the keyboard.
 * An addon's section may hold cards: their state is followed while the page is in front.
 */
@Composable
fun SearchScreen(
    viewModel: SearchViewModel,
    playback: PlaybackConnection,
    onOpen: (Card) -> Unit,
    onTab: (NavTab) -> Unit,
    onGrid: OpenGrid,
    onNowPlaying: () -> Unit,
) {
    val focus = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current
    val bottom = LocalBottomBarPadding.current
    val listState = rememberLazyListState()
    val fieldFocus = remember { FocusRequester() }
    val badge = askBadge()
    // Back from a title page: what the kid asked there shows on the results.
    LifecycleResumeEffect(viewModel) {
        viewModel.refreshAsks()
        onPauseOrDispose { }
    }
    LaunchedEffect(Unit) {
        if (viewModel.query.isEmpty()) {
            runCatching { fieldFocus.requestFocus() }
            keyboard?.show()
        }
    }
    LaunchedEffect(listState) {
        snapshotFlow { listState.isScrollInProgress }.collect { scrolling -> if (scrolling) focus.clearFocus() }
    }
    // The addons' sections follow the library's, as they arrive.
    val sections = (viewModel.results as? LoadState.Ready)?.let {
        it.value.sections(viewModel.filter) + viewModel.addonSections.sections(viewModel.filter)
    }.orEmpty()
    val cards = viewModel.cards
    val snackbar = followCards(cards, shown = sections.flatMap { it.actions })
    val cardStates = cards.states.collectAsState()
    val picker by cards.picker.collectAsState()
    Box(Modifier.fillMaxSize()) {
        LazyColumn(
            state = listState,
            modifier = Modifier
                .fillMaxSize()
                .background(AntresolColors.Background),
            contentPadding = PaddingValues(bottom = bottom.calculateBottomPadding() + AntresolSpacing.l),
        ) {
            item("top") { TabHeader() }
            item("title") { PageTitle(stringResource(UiR.string.nav_search)) }
            item("field") {
                GlassTextField(
                    value = viewModel.query,
                    onValueChange = viewModel::onQueryChange,
                    placeholder = stringResource(R.string.search_field_hint),
                    leadingIcon = AntresolIcons.Search,
                    trailingIcon = if (viewModel.query.isNotEmpty()) MobileIcons.Close else null,
                    trailingDescription = stringResource(R.string.search_clear),
                    onTrailingClick = { viewModel.onQueryChange("") },
                    keyboardOptions = SearchKeyboard,
                    keyboardActions = KeyboardActions(onSearch = { focus.clearFocus() }),
                    modifier = Modifier
                        .padding(horizontal = PageGutter, vertical = AntresolSpacing.s)
                        .focusRequester(fieldFocus)
                        .testTag("search-field"),
                )
            }
            item("filters") {
                SegmentedPills(
                    options = SearchFilter.entries,
                    selected = viewModel.filter,
                    label = { stringResource(it.label) },
                    onSelect = viewModel::selectFilter,
                    modifier = Modifier.padding(vertical = AntresolSpacing.s),
                )
            }
            when (val results = viewModel.results) {
                null -> item("browse") { BrowseTiles(onTab = onTab, onGrid = onGrid) }
                LoadState.Loading -> item("loading") { LoadingView() }
                is LoadState.Failed -> item("error") { ErrorView(results.error, onRetry = viewModel::retry) }
                is LoadState.Ready -> {
                    // A kid's titles to ask a parent for come last: «Find and Ask».
                    val asks = AskCards.of(viewModel.askCandidates, badge)
                    if (sections.isEmpty() && asks.isEmpty()) {
                        // An addon or the kid's catalogue may still be looking: that is not «no results» yet.
                        item("empty") {
                            when {
                                viewModel.addonsSearching || viewModel.asksSearching -> LoadingView()
                                viewModel.asksFailed -> EmptyView(stringResource(UiR.string.request_search_failed))
                                else -> EmptyView(stringResource(UiR.string.search_no_results, viewModel.query.trim()))
                            }
                        }
                    }
                    sections.forEach { section ->
                        if (section.songs.isNotEmpty()) {
                            item(section.id) {
                                SongResults(
                                    songs = section.songs,
                                    onPlay = { index ->
                                        if (playback.playTracks(section.songs, index) != null) onNowPlaying()
                                    },
                                    onOpen = onOpen,
                                )
                            }
                        } else if (section.cards.isNotEmpty()) {
                            item(section.id) {
                                Shelf(title = section.label ?: stringResource(section.titleRes()), cards = section.cards, onOpen = onOpen)
                            }
                        }
                        addonCards(
                            section = section,
                            states = cardStates,
                            onAction = { card ->
                                focus.clearFocus()
                                cards.start(card)
                            },
                            onCancel = { card ->
                                focus.clearFocus()
                                cards.cancel(card)
                            },
                            onOpen = { item ->
                                focus.clearFocus()
                                onOpen(item)
                            },
                        )
                    }
                    if (asks.isNotEmpty()) {
                        item("ask") {
                            Shelf(
                                title = stringResource(UiR.string.request_find_title),
                                cards = asks.map { it.card },
                                // A movie or series opens its title page, the rest a sheet to ask from.
                                onOpen = { card ->
                                    val candidate = AskCards.candidateOf(asks, card)
                                    if (candidate == null || candidate.isVideo) onOpen(card) else viewModel.openSheet(candidate)
                                },
                            )
                        }
                    }
                }
            }
        }
        SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter).padding(bottom))
    }
    picker?.let { WayStepSheet(it, onChoose = cards::choose, onBack = cards::back, onDismiss = cards::dismiss) }
    viewModel.sheetOf?.let { candidate -> AskSheet(candidate, viewModel.sheet, onDismiss = viewModel::closeSheet) }
}

/**
 * Tells [cards] which cards the page shows and whether it is in front (only then is their state asked), and shows
 * what came of a run or a cancel in the snackbars it returns.
 */
@Composable
private fun followCards(cards: SearchCardsController, shown: List<AddonCard>): SnackbarHostState {
    LaunchedEffect(cards, shown) { cards.show(shown) }
    LifecycleResumeEffect(cards) {
        cards.resume()
        onPauseOrDispose { cards.pause() }
    }
    val host = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val notices = remember(scope, host) { NoticeSnackbars(scope, host) }
    val resources = LocalContext.current.resources
    LaunchedEffect(cards, notices) {
        cards.outcomes.collect { outcome ->
            when (outcome) {
                is WayOutcome.Done -> notices.show(outcome.text)
                is WayOutcome.Failed -> notices.show(outcome.error.userMessage(resources))
                is WayOutcome.Play -> Unit // a card plays nothing
            }
        }
    }
    return host
}

/**
 * The cards of an addon's [section], one under another, after its shelf of titles; without a shelf the section's
 * heading stands above them (one heading for an addon either way).
 */
private fun LazyListScope.addonCards(
    section: SearchSection,
    states: State<Map<CardKey, WayState>>,
    onAction: (AddonCard) -> Unit,
    onCancel: (AddonCard) -> Unit,
    onOpen: (Card) -> Unit,
) {
    if (section.actions.isEmpty()) return
    val headed = section.cards.isEmpty()
    if (headed) item("${section.id}-heading") { SectionTitle(section.label.orEmpty(), Modifier.padding(top = AntresolSpacing.xl)) }
    // Keyed by place: a card's ref may be too long for a key the list saves.
    itemsIndexed(section.actions, key = { index, _ -> "${section.id}-card-$index" }) { index, found ->
        val look = cardLook(found.card, states.value[found.key])
        SearchCardView(
            card = found.card,
            imageUrl = LocalMediaUrls.current?.image(found.card.poster),
            look = look,
            onAction = { onAction(found) },
            onCancel = { onCancel(found) },
            onOpen = { if (look is CardLook.Open) onOpen(Card(id = look.itemId, kind = look.kind, title = found.card.title)) },
            modifier = Modifier.padding(top = if (headed && index == 0) AntresolSpacing.xs else AntresolSpacing.m),
        )
    }
}

/** The badge a title of the «Find and Ask» section carries: its request's state (none while it was not asked for). */
@Composable
private fun askBadge(): (KidRequest?) -> String? {
    val labels = listOf(
        RequestStatus.PENDING, RequestStatus.APPROVED, RequestStatus.IN_LIBRARY, RequestStatus.DECLINED,
    ).associateWith { stringResource(requestBadgeLabel(it)) }
    return { request -> request?.let { labels[it.status] } }
}

/**
 * The sheet of a result with no page of its own (an album, a book): what it is, and «Ask a Parent» or the state of
 * the request the kid made.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun AskSheet(candidate: KidCandidate, request: TitleRequest?, onDismiss: () -> Unit) {
    val made = request?.request
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = AntresolColors.BackgroundElevated,
        shape = AntresolShapes.bottomSheet,
    ) {
        Column(
            Modifier.fillMaxWidth().windowInsetsPadding(WindowInsets.navigationBars).verticalScroll(rememberScrollState()).padding(horizontal = AntresolSpacing.xl).padding(bottom = AntresolSpacing.xl).testTag("ask-sheet"),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(candidate.title, style = Antresol.typography.sectionTitle)
            val line = listOfNotNull(requestKindLabel(candidate.kind), candidate.subtitle.takeIf { it.isNotBlank() }, candidate.year.takeIf { it > 0 }?.toString()).joinToString(" · ")
            if (line.isNotBlank()) Text(line, style = Antresol.typography.caption)
            when {
                made != null -> RequestStatusPill(made)
                request?.canAsk == true -> PrimaryPillButton(
                    text = stringResource(if (request.busy) UiR.string.request_asking else UiR.string.request_ask),
                    icon = AntresolIcons.Send,
                    enabled = !request.busy,
                    onClick = { request.ask(candidate.ask()) },
                    modifier = Modifier.fillMaxWidth().testTag("request-ask"),
                )
                else -> request?.why?.let { Text(it, style = Antresol.typography.caption, modifier = Modifier.testTag("request-note")) }
            }
            if (request?.failed == true) Text(stringResource(UiR.string.request_ask_failed), style = Antresol.typography.caption.copy(color = AntresolColors.Red))
        }
    }
}

private val SearchFilter.label: Int
    @StringRes get() = when (this) {
        SearchFilter.All -> R.string.search_filter_all
        SearchFilter.Movies -> UiR.string.nav_movies
        SearchFilter.Shows -> UiR.string.nav_tv_shows
        SearchFilter.Music -> UiR.string.nav_music
        SearchFilter.Books -> UiR.string.nav_books
    }

@StringRes
private fun SearchSection.titleRes(): Int = when (id) {
    SECTION_MOVIES -> UiR.string.nav_movies
    SECTION_SHOWS -> UiR.string.nav_tv_shows
    SECTION_ARTISTS -> UiR.string.search_section_artists
    SECTION_ALBUMS -> UiR.string.search_section_albums
    SECTION_AUDIOBOOKS -> UiR.string.search_section_audiobooks
    SECTION_BOOKS -> UiR.string.search_section_books
    SECTION_COMICS -> R.string.books_comics
    else -> UiR.string.search_section_library
}

/** Songs as compact rows; a tap plays the found songs from that one, a long press opens its album. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun SongResults(songs: List<Track>, onPlay: (index: Int) -> Unit, onOpen: (Card) -> Unit) {
    val urls = LocalMediaUrls.current
    Column(Modifier.padding(top = AntresolSpacing.xl)) {
        SectionTitle(stringResource(UiR.string.search_section_songs))
        songs.forEachIndexed { index, song ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .focusClickable(
                        shape = AntresolShapes.control,
                        onLongClick = { onOpen(Card(id = song.albumId, kind = Kind.ALBUM, title = song.album, poster = song.cover)) },
                        onClick = { onPlay(index) },
                    )
                    .testTag("search-song-${song.id}")
                    .padding(horizontal = PageGutter, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(AntresolSpacing.m),
            ) {
                ArtworkImage(url = urls?.image(song.cover), title = "", shape = AntresolShapes.badge, modifier = Modifier.size(48.dp))
                Column(Modifier.weight(1f)) {
                    Text(song.title, style = Antresol.typography.title, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(
                        listOf(song.artist, song.album).filter { it.isNotBlank() }.joinToString(" · "),
                        style = Antresol.typography.caption,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Text(Durations.clock(song.durationMs), style = Antresol.typography.caption)
            }
        }
    }
}

private data class BrowseTile(
    @StringRes val label: Int,
    val icon: ImageVector,
    val colors: Pair<Color, Color>,
    val onClick: () -> Unit,
)

/** The design's colourful category tiles: tabs for the libraries, grids for audiobooks and comics. */
@Composable
private fun BrowseTiles(onTab: (NavTab) -> Unit, onGrid: OpenGrid) {
    val audiobooks = stringResource(R.string.books_audiobooks)
    val comics = stringResource(R.string.books_comics)
    val tiles = listOf(
        BrowseTile(UiR.string.nav_movies, MobileIcons.Film, AntresolGradients.tileMovies) { onTab(NavTab.Movies) },
        BrowseTile(UiR.string.nav_tv_shows, MobileIcons.Tv, AntresolGradients.tileSeries) { onTab(NavTab.Shows) },
        BrowseTile(UiR.string.nav_music, MobileIcons.Music, AntresolGradients.tileMusic) { onTab(NavTab.Music) },
        BrowseTile(UiR.string.nav_books, MobileIcons.Book, AntresolGradients.tileBooks) { onTab(NavTab.Books) },
        BrowseTile(R.string.books_audiobooks, MobileIcons.Headphones, AntresolGradients.tileAudiobooks) { onGrid(GridSource.Books(Kind.AUDIOBOOK), audiobooks) },
        BrowseTile(R.string.books_comics, MobileIcons.Book, AntresolGradients.tileComics) { onGrid(GridSource.Books(Kind.COMIC), comics) },
    )
    val columns = if (LocalConfiguration.current.screenWidthDp >= 600) 3 else 2
    Column(Modifier.padding(top = AntresolSpacing.m)) {
        SectionTitle(stringResource(UiR.string.search_browse))
        BoxWithConstraints(Modifier.padding(horizontal = PageGutter, vertical = AntresolSpacing.xs)) {
            val labels = tiles.map { stringResource(it.label) }
            val style = wholeWords(labels, Antresol.typography.sectionTitle, (maxWidth - AntresolSpacing.m * (columns - 1)) / columns - AntresolSpacing.l * 2)
            Column(verticalArrangement = Arrangement.spacedBy(AntresolSpacing.m)) {
                tiles.chunked(columns).forEach { row ->
                    // The tiles of a row are as high as the one with the longest label.
                    Row(Modifier.height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(AntresolSpacing.m)) {
                        row.forEach { tile -> BrowseTileView(tile, style, Modifier.weight(1f).fillMaxHeight()) }
                        repeat(columns - row.size) { Spacer(Modifier.weight(1f)) }
                    }
                }
            }
        }
        Text(
            stringResource(UiR.string.search_prompt),
            style = Antresol.typography.body.copy(color = AntresolColors.LabelSecondary),
            modifier = Modifier.padding(horizontal = PageGutter, vertical = AntresolSpacing.xxl),
        )
    }
}

/** [style], smaller where a word of [labels] is wider than [width] in it (a large font): a word is never broken in two. */
@Composable
private fun wholeWords(labels: List<String>, style: TextStyle, width: Dp): TextStyle {
    val measurer = rememberTextMeasurer()
    val room = with(LocalDensity.current) { width.toPx() }
    return remember(labels, style, room) {
        val words = labels.flatMap { it.split(' ') }
        // Step by step: a large font does not grow evenly, so half the size is not half the width.
        generateSequence(1f) { it - 0.05f }
            .takeWhile { it >= 0.5f }
            .map { style.copy(fontSize = style.fontSize * it, lineHeight = style.lineHeight * it) }
            .firstOrNull { smaller -> words.all { measurer.measure(it, smaller, maxLines = 1, softWrap = false).size.width <= room } }
            ?: style
    }
}

@Composable
private fun BrowseTileView(tile: BrowseTile, style: TextStyle, modifier: Modifier) {
    Column(
        modifier = modifier
            .heightIn(min = 112.dp)
            .clip(AntresolShapes.card)
            .background(AntresolGradients.cssLinearGradient(145f, tile.colors.first, tile.colors.second))
            .focusClickable(AntresolShapes.card, onClick = tile.onClick)
            .padding(AntresolSpacing.l),
        verticalArrangement = Arrangement.spacedBy(AntresolSpacing.s, Alignment.Bottom),
    ) {
        Text(stringResource(tile.label), style = style, color = AntresolColors.OnMedia, maxLines = 2)
        Icon(tile.icon, contentDescription = null, tint = AntresolColors.OnMedia, modifier = Modifier.size(20.dp).testTag("browse-icon"))
    }
}
