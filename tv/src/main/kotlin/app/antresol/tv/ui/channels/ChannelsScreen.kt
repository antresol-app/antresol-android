package app.antresol.tv.ui.channels

import app.antresol.tv.ui.components.PageTop
import app.antresol.ui.channels.ChannelLogo
import app.antresol.ui.channels.channelNumberWidth
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.BringIntoViewSpec
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.Icon
import androidx.tv.material3.LocalContentColor
import androidx.tv.material3.Surface
import androidx.tv.material3.Text
import app.antresol.core.channels.ChannelFilter
import app.antresol.core.channels.Channels
import app.antresol.core.model.Channel
import app.antresol.tv.R as TvR
import app.antresol.tv.ui.LocalMediaUrls
import app.antresol.tv.ui.components.ErrorView
import app.antresol.tv.ui.components.LoadingView
import app.antresol.tv.ui.components.OptionsPanel
import app.antresol.tv.ui.components.ScreenPaddingH
import app.antresol.tv.ui.components.SegmentedPills
import app.antresol.tv.ui.components.TileFocus
import app.antresol.tv.ui.components.TileLook
import app.antresol.tv.ui.components.TileSurface
import app.antresol.tv.ui.components.rememberHeldSteps
import app.antresol.tv.ui.components.tryRequestFocus
import app.antresol.ui.R
import app.antresol.ui.channels.ChannelsView
import app.antresol.ui.channels.ChannelsViewModel
import app.antresol.ui.channels.LiveBadge
import app.antresol.ui.channels.categoryKindTitle
import app.antresol.ui.channels.channelFilterTitle
import app.antresol.ui.channels.ProgrammeStill
import app.antresol.ui.channels.programClock
import app.antresol.ui.channels.programmeArt
import app.antresol.ui.channels.rememberNowMs
import app.antresol.ui.components.AntresolIcons
import app.antresol.ui.playback.MenuOption
import app.antresol.ui.theme.Antresol
import app.antresol.ui.theme.AntresolColors
import app.antresol.ui.theme.AntresolMotion
import app.antresol.ui.theme.AntresolShapes
import app.antresol.ui.theme.AntresolTextSizes
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** The channel list's share of the page's width; the card of the focused channel's programme takes the rest. */
private const val ListShare = 0.46f

/** The list's rows: as tall as the panel allows for the channels there are (a still at the end when they are this tall), never lower than a compact row. */
private val CompactRowHeight = 62.dp
private val TallRowHeight = 104.dp
private val RowWithStillHeight = 84.dp

/** A row's channel number: the section-title size with tabular figures. */
private val ChannelNumberStyle: TextStyle
    @Composable get() = Antresol.typography.sectionTitle.copy(fontFeatureSettings = "tnum")

/**
 * The «ТВ» tab on the television, like Android TV Live Channels / TiviMate: the title with the view
 * switch «Каналы | Телегид» and the category button next to it; then ONE numbered channel list on a
 * panel (the left ~46%, the full height under the header) beside a card of the focused channel's
 * programme (its still across the card, time and progress, overview, what is next, the keys), or the
 * programme guide grid. A few channels make tall rows with the programme's still; many make compact
 * rows. Focus starts on the profile's last channel; OK tunes in; holding OK offers the favourite. The
 * player zaps inside the list it was opened from.
 *
 * Categories: a big list (an external playlist has dozens of groups) cannot be a row of pills, so
 * the category button («Все каналы · 842 ⌄») opens a list on the left (All, Favourites, then each
 * category with its channel count), which Left from the first column of the list or the guide opens
 * too. Choosing one narrows the list and the guide to it and hands focus to the channels.
 */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun ChannelsScreen(
    viewModel: ChannelsViewModel,
    onWatch: (Channel, ChannelFilter) -> Unit,
    onScrolledToTop: (Boolean) -> Unit,
    canTakeFocus: () -> Boolean,
    onPanelOpenChanged: (Boolean) -> Unit = {},
    isKid: Boolean = false,
) {
    LifecycleEventEffect(Lifecycle.Event.ON_START) {
        viewModel.opened()
        viewModel.startRefreshing()
    }
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) { viewModel.stopRefreshing() }
    val nowMs = rememberNowMs()
    val scope = rememberCoroutineScope()
    val loaded = viewModel.channels
    val error = viewModel.error
    val filter = viewModel.filter
    var menuFor by remember { mutableStateOf<Channel?>(null) }
    // Held OK opens the menu when it is released: a panel can't take focus while the key is down.
    var pendingMenu by remember { mutableStateOf<Channel?>(null) }
    var guidePanel by remember { mutableStateOf(false) }
    var categoriesOpen by remember { mutableStateOf(false) }
    var menuSelected by remember { mutableStateOf(0) }
    // A panel covers the page: the shell hides its navigation meanwhile.
    LaunchedEffect(menuFor != null || guidePanel || categoriesOpen) { onPanelOpenChanged(menuFor != null || guidePanel || categoriesOpen) }

    val watch: (Channel) -> Unit = { onWatch(it, filter) }

    Box(
        Modifier
            .fillMaxSize()
            .onPreviewKeyEvent { event ->
                val pending = pendingMenu
                val open = menuFor
                when {
                    pending != null && event.type == KeyEventType.KeyUp && event.key in OkKeys -> {
                        pendingMenu = null
                        menuSelected = 1
                        menuFor = pending
                        true
                    }
                    open != null -> handlePanelKey(event, 2, menuSelected, onSelect = { menuSelected = it }) { index ->
                        menuFor = null
                        if (index == 0) watch(open) else viewModel.toggleFavorite(open)
                    }
                    else -> false
                }
            },
    ) {
        // Switching «Каналы | Телегид» rebuilds the page under the pills: focus follows to the new ones.
        val viewFocus = remember { FocusRequester() }
        var refocusView by remember { mutableStateOf(false) }
        // The view just picked takes focus itself (its focused pill went away with the old view).
        val takeFocus: () -> Boolean = { refocusView || canTakeFocus() }
        LaunchedEffect(viewModel.view) {
            if (refocusView) {
                kotlinx.coroutines.delay(600)
                refocusView = false
            }
        }
        val categoryFocus = remember { FocusRequester() }
        // Back from the category list with nothing chosen returns to the button when it was opened from it;
        // a choice hands focus to the channels instead (the list takes it when its category changes).
        var categoriesFromButton by remember { mutableStateOf(false) }
        var filterWhenOpened by remember { mutableStateOf<ChannelFilter>(ChannelFilter.All) }
        // Counts the closings of the category list that leave the filter as it was: the list or the guide takes focus back.
        var refocus by remember { mutableIntStateOf(0) }
        // Left from the list or the guide.
        val openCategories = {
            categoriesFromButton = false
            filterWhenOpened = viewModel.filter
            categoriesOpen = true
        }
        val header: @Composable () -> Unit = {
            Header(
                viewModel,
                viewFocus,
                categoryFocus,
                onViewPicked = { refocusView = true },
                onCategories = {
                    categoriesFromButton = true
                    filterWhenOpened = viewModel.filter
                    categoriesOpen = true
                },
            )
        }
        when {
            error != null || loaded == null || loaded.isEmpty() ||
                (viewModel.shown.isEmpty() && filter == ChannelFilter.Favorites) -> Column(Modifier.fillMaxSize().padding(top = PageTop)) {
                LaunchedEffect(Unit) { onScrolledToTop(true) }
                header()
                when {
                    error != null -> ErrorView(error, onRetry = viewModel::reload, modifier = Modifier.padding(top = 40.dp), takeFocus = canTakeFocus())
                    loaded == null -> LoadingView(Modifier.padding(top = 80.dp))
                    // How channels come to be is told only to who may make them; a kid is told what will appear here.
                    loaded.isEmpty() -> Empty(
                        stringResource(R.string.tv_empty),
                        when {
                            viewModel.canCreate -> stringResource(R.string.tv_empty_hint)
                            isKid -> stringResource(R.string.tv_empty_kid)
                            else -> null
                        },
                    )
                    else -> Empty(stringResource(R.string.tv_favorites_empty), stringResource(R.string.tv_favorites_empty_hint))
                }
            }
            viewModel.view == ChannelsView.Guide -> {
                // The guide keeps its header and ruler under the navigation: never "scrolled".
                LaunchedEffect(Unit) { onScrolledToTop(true) }
                GuideScreen(viewModel, nowMs, takeFocus, header, onPanel = { guidePanel = it }, onWatch = watch, onCategories = openCategories, refocus = refocus)
            }
            else -> ChannelList(viewModel, nowMs, takeFocus, header, onScrolledToTop, onWatch = watch, onMenu = { pendingMenu = it }, onCategories = openCategories, refocus = refocus)
        }
        if (categoriesOpen) {
            CategoriesPanel(viewModel, onDismiss = {
                categoriesOpen = false
                if (viewModel.filter == filterWhenOpened) {
                    if (categoriesFromButton) scope.launch { categoryFocus.tryRequestFocus() } else refocus++
                }
                categoriesFromButton = false
            })
        }
        menuFor?.let { channel ->
            val favorite = viewModel.channels?.firstOrNull { it.id == channel.id }?.favorite ?: channel.favorite
            KeyPanel(
                title = stringResource(R.string.tv_channel_number, channel.number, channel.name),
                actions = listOf(
                    PanelAction(stringResource(R.string.tv_watch_now), AntresolIcons.Play),
                    PanelAction(
                        stringResource(if (favorite) R.string.tv_favorite_remove else R.string.tv_favorite_add),
                        if (favorite) AntresolIcons.StarFilled else AntresolIcons.Star,
                    ),
                ),
                selected = menuSelected,
            )
            androidx.activity.compose.BackHandler { menuFor = null }
        }
    }
}

/** «ТВ», «Каналы | Телегид» and the category button next to it, on one line. */
@Composable
private fun Header(
    viewModel: ChannelsViewModel,
    viewFocus: FocusRequester,
    categoryFocus: FocusRequester,
    onViewPicked: () -> Unit,
    onCategories: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = ScreenPaddingH)
            .padding(bottom = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(stringResource(R.string.nav_tv), style = Antresol.typography.pageTitle)
        if (!viewModel.channels.isNullOrEmpty()) {
            Spacer(Modifier.width(24.dp))
            val viewLabel = stringResource(R.string.tv_view)
            SegmentedPills(
                options = listOf(stringResource(R.string.tv_view_channels), stringResource(R.string.tv_view_guide)),
                selectedIndex = viewModel.view.ordinal,
                onSelect = {
                    if (ChannelsView.entries[it] != viewModel.view) {
                        onViewPicked()
                        viewModel.showView(ChannelsView.entries[it])
                    }
                },
                modifier = Modifier
                    .semantics { contentDescription = viewLabel }
                    .focusRequester(viewFocus),
            )
            Spacer(Modifier.width(16.dp))
            CategoryButton(
                label = channelFilterTitle(viewModel.filter, viewModel.serverCategories.orEmpty()),
                count = viewModel.shown.size,
                onClick = onCategories,
                modifier = Modifier.focusRequester(categoryFocus),
            )
        }
    }
}

/**
 * The current category and how many channels it has, with a chevron: OK opens the category list.
 * A button, not a row of pills, because there can be any number of categories.
 */
@Composable
private fun CategoryButton(label: String, count: Int, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val description = stringResource(R.string.tv_filter) + ": " + label + ", " + count
    Surface(
        onClick = onClick,
        modifier = modifier
            .height(40.dp)
            .widthIn(max = 460.dp)
            .semantics { contentDescription = description },
        shape = ClickableSurfaceDefaults.shape(AntresolShapes.pill),
        colors = ClickableSurfaceDefaults.colors(
            containerColor = AntresolColors.Glass,
            contentColor = AntresolColors.Label,
            focusedContainerColor = AntresolColors.Label,
            focusedContentColor = AntresolColors.LabelInverse,
            pressedContainerColor = AntresolColors.LabelSecondary,
            pressedContentColor = AntresolColors.LabelInverse,
        ),
        scale = ClickableSurfaceDefaults.scale(focusedScale = AntresolMotion.FOCUS_SCALE),
    ) {
        Row(
            modifier = Modifier.padding(start = 18.dp, end = 14.dp).height(40.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Icon(AntresolIcons.List, contentDescription = null, tint = LocalContentColor.current, modifier = Modifier.size(18.dp))
            Text(label, style = Antresol.typography.button, color = LocalContentColor.current, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
            Text(count.toString(), style = Antresol.typography.caption.copy(fontFeatureSettings = "tnum"), color = LocalContentColor.current.copy(alpha = 0.6f), maxLines = 1)
            Icon(AntresolIcons.ChevronDown, contentDescription = null, tint = LocalContentColor.current, modifier = Modifier.size(16.dp))
        }
    }
}

/**
 * The category list on the left: «Все каналы», «Избранное», then the categories as the server
 * orders them (its AI topics, the sources, the playlists' groups) each with its channel count; with
 * more than one kind they have headings. The current one is checked and has focus.
 */
@Composable
private fun CategoriesPanel(viewModel: ChannelsViewModel, onDismiss: () -> Unit) {
    val current = viewModel.filter
    val options = viewModel.filterOptions
    val headings = options.mapNotNull { it.kind }.distinct().size > 1
    var kindShown: String? = null
    OptionsPanel(
        title = stringResource(TvR.string.tv_categories),
        options = options.map { option ->
            val section = option.kind?.takeIf { headings && it != kindShown }?.let { categoryKindTitle(it) }
            if (option.kind != null) kindShown = option.kind
            val label = when (val filter = option.filter) {
                is ChannelFilter.Category -> option.label?.takeIf { it.isNotBlank() } ?: channelFilterTitle(filter)
                else -> channelFilterTitle(filter)
            }
            MenuOption(label, option.filter == current, badge = option.count.toString(), section = section) { viewModel.select(option.filter) }
        },
        onDismiss = onDismiss,
        width = 420.dp,
        fromStart = true,
    )
}

/**
 * The header, then the channel list on a panel (left) and the card of the focused channel's programme
 * (right), both the page's full height under the header. The header stays where it is: only the list
 * scrolls, inside its panel.
 */
@OptIn(ExperimentalComposeUiApi::class, ExperimentalFoundationApi::class)
@Composable
private fun ChannelList(
    viewModel: ChannelsViewModel,
    nowMs: Long,
    canTakeFocus: () -> Boolean,
    header: @Composable () -> Unit,
    onScrolledToTop: (Boolean) -> Unit,
    onWatch: (Channel) -> Unit,
    onMenu: (Channel) -> Unit,
    onCategories: () -> Unit,
    refocus: Int,
) {
    // The header never scrolls away (the list scrolls in its panel): the navigation stays.
    LaunchedEffect(Unit) { onScrolledToTop(true) }
    val shown = viewModel.shown
    val numberWidth = channelNumberWidth(remember(shown) { shown.map { it.number } }, ChannelNumberStyle)
    val last = viewModel.lastChannel
    var focusedId by rememberSaveable(viewModel.filter.key) { mutableStateOf(last?.id ?: shown.firstOrNull()?.id) }
    // Where focus starts: the last channel (a TV turns on where it was left), else the first.
    val startIndex = shown.indexOfFirst { it.id == last?.id }.coerceAtLeast(0)
    val listState = rememberLazyListState(initialFirstVisibleItemIndex = startIndex)
    val startFocus = remember(viewModel.filter.key) { FocusRequester() }
    // The first time focus comes into the list (from the navigation), it lands on the last channel.
    var entered by rememberSaveable(viewModel.filter.key) { mutableStateOf(false) }
    LaunchedEffect(viewModel.filter.key, shown.isNotEmpty()) {
        if (shown.isEmpty()) return@LaunchedEffect
        // The start channel is at the middle of the list (below), also after another category, so its row exists to take focus.
        if (canTakeFocus()) entered = startFocus.tryRequestFocus()
    }
    // Asked for when needed, never while this composes: a move must not recompose the page and every row of the list.
    val focusedAt = { shown.indexOfFirst { it.id == focusedId }.coerceAtLeast(0) }
    val scope = rememberCoroutineScope()
    // Up/Down walk the list one channel at a time (scrolled first, so the row is there to focus).
    val rowFocus = remember { mutableMapOf<Long, FocusRequester>() }
    fun rowRequester(id: Long) = rowFocus.getOrPut(id) { FocusRequester() }
    // The category list was closed without a choice: back to the channel that had focus.
    LaunchedEffect(refocus) {
        if (refocus > 0) shown.getOrNull(focusedAt())?.let { rowRequester(it.id).tryRequestFocus(8) }
    }
    var focusedIndex by remember { mutableStateOf(-1) }
    // The scroll offset that puts a row at the middle of the list; at its ends the list stops at its edge.
    var middle by remember { mutableIntStateOf(0) }
    // The row the list was last scrolled for.
    val placed = remember { intArrayOf(-1) }
    val steps = rememberHeldSteps { delta ->
        if (focusedIndex < 0 || shown.isEmpty()) return@rememberHeldSteps
        val target = (focusedIndex + delta).coerceIn(shown.indices)
        if (target == focusedIndex) return@rememberHeldSteps
        // A row on screen takes focus as it is and asks for its place itself (its onFocusChanged): the list is laid out
        // once, with the frame, not here as well.
        if (listState.layoutInfo.visibleItemsInfo.any { it.index == target }) {
            try {
                rowRequester(shown[target].id).requestFocus()
                return@rememberHeldSteps
            } catch (_: IllegalStateException) {
                // Not attached after all.
            }
        }
        placed[0] = target
        // Scrolled first and measured at once, then focused, all before the next key: with or without a frame in between.
        scope.launch(start = CoroutineStart.UNDISPATCHED) {
            listState.scrollToItem(target, middle)
            val row = rowRequester(shown[target].id)
            try {
                row.requestFocus()
            } catch (_: IllegalStateException) {
                row.tryRequestFocus(6) // Not attached yet.
            }
        }
    }
    // The last key was a repeat of a held one.
    val held = remember { booleanArrayOf(false) }
    fun up(repeated: Boolean): Boolean {
        if (focusedIndex < 0) return false
        if (focusedIndex == 0) steps.flush()
        // Up from the first channel: the header, by a press of its own. A held key stops here.
        if (focusedIndex == 0) return repeated
        steps.step(-1)
        return true
    }
    Column(Modifier.fillMaxSize().padding(top = PageTop)) {
        header()
        Row(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .padding(horizontal = ScreenPaddingH)
                .padding(bottom = 28.dp),
            horizontalArrangement = Arrangement.spacedBy(24.dp),
        ) {
            // Few channels: the rows grow to fill the panel (to TallRowHeight, with the programme's still); many: compact rows.
            BoxWithConstraints(
                Modifier
                    .weight(ListShare)
                    .fillMaxHeight()
                    .testTag("tv/channel-list")
                    .clip(AntresolShapes.sheet)
                    .background(AntresolColors.BackgroundRaised),
            ) {
                val rowHeight = ((maxHeight - PanelPadding * 2) / shown.size.coerceAtLeast(1)).coerceIn(CompactRowHeight, TallRowHeight)
                // The focused channel stands at the middle and the list moves under it, however it got the focus or
                // its place (opening, coming back, another category, a new star).
                val offset = with(LocalDensity.current) { PanelPadding.roundToPx() - (maxHeight.roundToPx() - rowHeight.roundToPx()) / 2 }
                DisposableEffect(viewModel.filter.key, shown, offset) {
                    middle = offset
                    placed[0] = focusedAt()
                    listState.requestScrollToItem(placed[0], offset)
                    onDispose {}
                }
                // Focus does not scroll the list: it would pull the row off the middle.
                CompositionLocalProvider(LocalBringIntoViewSpec provides StayPut) {
                    LazyColumn(
                        state = listState,
                        contentPadding = PaddingValues(PanelPadding),
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                        modifier = Modifier
                            .fillMaxSize()
                            // Down from the header enters the list on the channel that has the card (if its row is composed).
                            .focusProperties {
                                enter = {
                                    val row = focusedAt()
                                    if (row in shown.indices && listState.layoutInfo.visibleItemsInfo.any { it.index == row }) rowRequester(shown[row].id) else FocusRequester.Default
                                }
                            }
                            .focusGroup()
                            .onPreviewKeyEvent { event ->
                                if (event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                                val repeated = event.nativeKeyEvent.repeatCount > 0
                                held[0] = repeated
                                if (event.key != Key.DirectionDown && event.key != Key.DirectionUp) steps.flush()
                                when (event.key) {
                                    Key.DirectionDown -> (focusedIndex >= 0).also { if (it) steps.step(1) }
                                    Key.DirectionUp -> up(repeated)
                                    // The list is one column: Left from a channel opens the categories (as in TiviMate).
                                    Key.DirectionLeft -> (focusedIndex >= 0).also { if (it) onCategories() }
                                    else -> false
                                }
                            },
                    ) {
                        itemsIndexed(shown, key = { _, channel -> channel.id }) { index, channel ->
                            TvChannelRow(
                                channel = channel,
                                numberWidth = numberWidth,
                                nowMs = nowMs,
                                last = channel.id == last?.id,
                                height = rowHeight,
                                still = rowHeight >= RowWithStillHeight,
                                onClick = { onWatch(channel) },
                                onLongClick = { onMenu(channel) },
                                modifier = Modifier
                                    .then(if (index == startIndex) Modifier.focusRequester(startFocus) else Modifier)
                                    .focusRequester(rowRequester(channel.id))
                                    .onFocusChanged { state ->
                                        if (!state.isFocused) {
                                            if (focusedIndex == index) focusedIndex = -1
                                            return@onFocusChanged
                                        }
                                        focusedIndex = index
                                        focusedId = channel.id
                                        if (placed[0] != index) {
                                            placed[0] = index
                                            listState.requestScrollToItem(index, middle)
                                        }
                                        if (!entered) {
                                            entered = true
                                            if (index != startIndex) scope.launch { startFocus.tryRequestFocus() }
                                        }
                                    },
                            )
                        }
                    }
                }
            }
            FocusedCard({ shown.getOrNull(focusedAt()) }, shown, { held[0] }, nowMs, Modifier.weight(1f - ListShare).fillMaxHeight())
        }
    }
}

/**
 * The card of the channel [focused] says. While a key is [held] it keeps the channel it has and follows once focus rests:
 * the card is the page's heaviest part, and nobody reads it in passing.
 */
@Composable
private fun FocusedCard(focused: () -> Channel?, shown: List<Channel>, held: () -> Boolean, nowMs: Long, modifier: Modifier) {
    val now = focused() ?: return
    var restedId by remember { mutableStateOf(now.id) }
    LaunchedEffect(now.id) {
        if (held()) delay(CARD_REST_MS)
        restedId = now.id
    }
    ProgrammeCard(if (restedId == now.id) now else shown.firstOrNull { it.id == restedId } ?: now, nowMs, modifier)
}

/** A list that places its focused row itself. */
@OptIn(ExperimentalFoundationApi::class)
private val StayPut = object : BringIntoViewSpec {
    override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float) = 0f
}

/** The panel's inner margin: the first and last row keep this far from its edge. */
private val PanelPadding = 12.dp

private val OkKeys = setOf(Key.DirectionCenter, Key.Enter, Key.NumPadEnter)

/**
 * One row of the TV list, [height] tall: number, logo (or initials), name with the star, the programme
 * and its progress, and (when the row is tall, [still]) the programme's still at its end.
 */
@Composable
private fun TvChannelRow(
    channel: Channel,
    numberWidth: Dp,
    nowMs: Long,
    last: Boolean,
    height: Dp,
    still: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val urls = LocalMediaUrls.current
    val program = Channels.showing(channel, nowMs)
    val description = listOfNotNull(
        stringResource(R.string.tv_channel_number, channel.number, channel.name),
        stringResource(R.string.tv_favorite).takeIf { channel.favorite },
        program?.let(Channels::programLine),
        stringResource(R.string.tv_last_channel).takeIf { last },
    ).joinToString(". ")
    val focus = remember { TileFocus() }
    val ink = { if (focus.focused || focus.pressed) AntresolColors.LabelInverse else AntresolColors.Label }
    TileSurface(
        onClick = onClick,
        onLongClick = onLongClick,
        focus = focus,
        look = RowLook,
        modifier = modifier
            .fillMaxWidth()
            .height(height)
            .semantics { contentDescription = description },
    ) {
        Row(
            modifier = Modifier.fillMaxSize().padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            BasicText(
                channel.number.toString(),
                style = ChannelNumberStyle.copy(textAlign = TextAlign.End),
                color = {
                    when {
                        focus.focused -> ink()
                        last -> AntresolColors.Accent
                        else -> AntresolColors.LabelSecondary
                    }
                },
                maxLines = 1,
                softWrap = false,
                // As wide as the list's widest number (four digits fit).
                modifier = Modifier.width(numberWidth),
            )
            // As the web's /tv rows: the logo, else the guide icon, else the channel's initials.
            ChannelLogo(urls?.image(channel.logoUrl), height = 26.dp, reserve = true, altUrl = urls?.image(channel.logoAlt), name = channel.name)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                if (channel.favorite) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                        BasicText(channel.name, style = Antresol.typography.title, color = ink, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                        FavoriteMark(tint = if (focus.focused) ink() else AntresolColors.Orange)
                    }
                } else {
                    BasicText(channel.name, style = Antresol.typography.title, color = ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                BasicText(
                    program?.let(Channels::programLine) ?: stringResource(R.string.tv_nothing),
                    style = Antresol.typography.caption,
                    color = { ink().copy(alpha = 0.75f) },
                    maxLines = if (still) 2 else 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (program != null) {
                    // Times and «Далее» are on the card at the right; the row stays a TV list row.
                    LiveProgressBar(Channels.progress(program, nowMs), Modifier.padding(top = 4.dp)) { ink().copy(alpha = 0.8f) }
                }
            }
            // The programme's picture only when it has one: no empty grey box.
            if (still) {
                programmeArt(program)?.let { art ->
                    ProgrammeStill(
                        url = urls?.image(art),
                        shape = AntresolShapes.badge,
                        modifier = Modifier.height(64.dp).aspectRatio(AntresolMotion.BACKDROP_ASPECT),
                    )
                }
            }
        }
    }
}

/** As `listRowColors`, for a [TileSurface]. */
private val RowLook = TileLook(
    shape = AntresolShapes.control,
    fill = Color.Transparent,
    focusedFill = AntresolColors.Label,
    pressedFill = AntresolColors.LabelSecondary,
    focusedScale = AntresolMotion.PANEL_FOCUS_SCALE,
)

/** How long focus rests on a channel of a list run through with a held key before the card shows it. */
private const val CARD_REST_MS = 150L

/** How long focus rests on a channel before its programme picture is loaded. */
private const val STILL_REST_MS = 200L

/**
 * The focused channel's programme as a card: its still across the whole card, «N · name» and LIVE on
 * top, and over a scrim on the lower part the facts, title, episode, time and progress, overview,
 * what is next and the key hints.
 */
@Composable
private fun ProgrammeCard(channel: Channel, nowMs: Long, modifier: Modifier = Modifier) {
    val urls = LocalMediaUrls.current
    val context = LocalContext.current
    val program = Channels.showing(channel, nowMs)
    val next = channel.next?.takeIf { it != program }
    Box(modifier.testTag("tv/channel-card").clip(AntresolShapes.sheet).background(AntresolColors.BackgroundElevated)) {
        // Holding Down passes a channel a moment each: the picture (which the server may have to make) is asked for
        // only once focus rests.
        val art = urls?.image(programmeArt(program))
        var rested by remember { mutableStateOf<String?>(null) }
        LaunchedEffect(art) {
            delay(STILL_REST_MS)
            rested = art
        }
        ProgrammeStill(art.takeIf { it == rested }, Modifier.fillMaxSize(), shape = RectangleShape)
        // Clear over the picture's upper part, dark under the text.
        Box(
            Modifier.fillMaxSize().background(
                Brush.verticalGradient(
                    0f to Color.Transparent,
                    0.3f to AntresolColors.Background.copy(alpha = 0.05f),
                    0.62f to AntresolColors.Background.copy(alpha = 0.82f),
                    1f to AntresolColors.Background.copy(alpha = 0.97f),
                ),
            ),
        )
        Row(
            Modifier
                .align(Alignment.TopStart)
                .padding(16.dp)
                .clip(AntresolShapes.pill)
                .background(AntresolColors.Background.copy(alpha = 0.55f))
                .padding(horizontal = 12.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            // A long name ends in «…»: the mark of the broadcast beside it is always whole.
            Row(Modifier.weight(1f, fill = false), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ChannelLogo(urls?.image(channel.logoUrl), height = 22.dp, altUrl = urls?.image(channel.logoAlt), name = channel.name)
                Text(
                    stringResource(R.string.tv_channel_number, channel.number, channel.name),
                    style = Antresol.typography.caption.copy(fontFeatureSettings = "tnum", color = AntresolColors.Label),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                if (channel.favorite) FavoriteMark()
            }
            if (program != null && Channels.isOnAir(program, nowMs)) LiveBadge()
        }
        Column(
            Modifier.align(Alignment.BottomStart).padding(horizontal = 22.dp, vertical = 20.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            if (program != null) {
                programFacts(program).takeIf { it.isNotEmpty() }?.let { Text(it.uppercase(), style = Antresol.typography.eyebrow) }
                Text(program.title, style = Antresol.typography.pageTitle.copy(fontSize = AntresolTextSizes.tvChannelHeadline), maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (program.subtitle.isNotBlank()) {
                    Text(program.subtitle, style = Antresol.typography.sectionTitle, color = AntresolColors.LabelSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                ProgramTime(program, nowMs, Modifier.padding(top = 2.dp))
                if (program.overview.isNotBlank()) {
                    Text(program.overview, style = Antresol.typography.body, color = AntresolColors.LabelSecondary, maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
            } else {
                Text(stringResource(R.string.tv_nothing), style = Antresol.typography.sectionTitle)
            }
            if (next != null) {
                Text(
                    stringResource(R.string.tv_next_short, programClock(context, next.start), Channels.programLine(next)),
                    style = Antresol.typography.caption,
                    color = AntresolColors.LabelTertiary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(20.dp), modifier = Modifier.padding(top = 4.dp)) {
                KeyHint("OK", stringResource(R.string.tv_watch_now))
                KeyHint("OK ⋯", stringResource(if (channel.favorite) R.string.tv_favorite_remove else R.string.tv_favorite_add))
            }
        }
    }
}

@Composable
private fun Empty(title: String, hint: String?) {
    Column(
        modifier = Modifier.fillMaxWidth().padding(top = 80.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text(title, style = Antresol.typography.sectionTitle, textAlign = TextAlign.Center)
        if (hint != null) Text(hint, style = Antresol.typography.body, color = AntresolColors.LabelSecondary, textAlign = TextAlign.Center, modifier = Modifier.widthIn(max = 520.dp))
    }
}

