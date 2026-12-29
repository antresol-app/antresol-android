package app.antresol.tv.ui.home

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import app.antresol.core.model.Card
import app.antresol.core.model.HomeContent
import app.antresol.core.model.ShelfId
import app.antresol.core.ways.WayPlayback
import app.antresol.ui.userMessage
import app.antresol.ui.ways.Attach
import app.antresol.ui.LoadState
import app.antresol.tv.ui.components.CardShape
import app.antresol.tv.ui.components.ErrorView
import app.antresol.tv.ui.components.LoadingView
import app.antresol.tv.ui.components.MessageView
import app.antresol.tv.ui.components.ScreenPaddingH
import app.antresol.tv.ui.components.ShelfRow
import app.antresol.tv.ui.components.VerticalShelfScrolling
import app.antresol.tv.ui.components.cardFocusKey
import app.antresol.tv.ui.components.canvasHeight
import app.antresol.tv.ui.components.defaultShape
import app.antresol.tv.ui.components.rememberFocusMemory
import app.antresol.ui.update.UpdateBanner
import app.antresol.tv.ui.components.remembersFocus
import app.antresol.ui.R
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private const val PLAY_KEY = "hero/play"
private const val DETAILS_KEY = "hero/details"
private const val HERO_ROTATE_MS = 10_000L

/**
 * Home: the immersive hero (Play focused on arrival) over the `/api/home` shelves, Continue
 * Watching as wide cards. Focus returns to the last focused element when coming back.
 *
 * [canTakeFocus] is false while the top navigation has focus, so switching tabs does not pull
 * focus out of the navigation.
 */
@Composable
fun HomeScreen(
    viewModel: HomeViewModel,
    onOpen: (Card) -> Unit,
    onPlay: (Card) -> Unit,
    onScrolledToTop: (Boolean) -> Unit,
    canTakeFocus: () -> Boolean,
    seeAll: (shelfId: String) -> (() -> Unit)? = { null },
    /** Plays what an addon's way answered with, for a title off the library started from Continue Watching. */
    onPlayWay: (WayPlayback) -> Unit = {},
    /** Says why nothing started (an addon's own words, or the way's failure). */
    onNotice: (String) -> Unit = {},
    /** «Доступно обновление» (the latest release the server knows): a card under the hero while it is not hidden. */
    update: UpdateBanner = UpdateBanner.Hidden,
    onUpdate: () -> Unit = {},
    onUpdateLater: () -> Unit = {},
    /** A kid's profile: an empty Home does not say the library is empty, only what will be here. */
    isKid: Boolean = false,
) {
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { viewModel.refresh() }
    val resources = LocalContext.current.resources
    viewModel.ways.Attach(null, resources, onPlay = onPlayWay, onText = onNotice)
    viewModel.failure?.let { error ->
        LaunchedEffect(error) {
            onNotice(error.userMessage(resources))
            viewModel.failureShown()
        }
    }
    // Home as it was last time, the server not answering now: said once («Нет связи с сервером»).
    viewModel.offline?.let { error ->
        LaunchedEffect(error) {
            onNotice(error.userMessage(resources))
            viewModel.offlineShown()
        }
    }
    // A title off the library plays through its addon; when nothing can start it from here, its page opens.
    val play: (Card) -> Unit = { card -> if (card.opensTitlePage) viewModel.playOnline(card) { onOpen(card) } else onPlay(card) }
    when (val state = viewModel.state) {
        LoadState.Loading -> LoadingView()
        is LoadState.Failed -> ErrorView(state.error, onRetry = viewModel::reload, takeFocus = canTakeFocus())
        is LoadState.Ready ->
            if (state.value.isEmpty) {
                LaunchedEffect(Unit) { onScrolledToTop(true) }
                MessageView(stringResource(if (isKid) R.string.home_empty_kid else R.string.home_empty))
            } else {
                HomeContentView(
                    state.value, onOpen, onPlay, play, onScrolledToTop, canTakeFocus, seeAll,
                    UpdateActions(update, onUpdate, onUpdateLater),
                )
            }
    }
}

@Composable
private fun HomeContentView(
    content: HomeContent,
    onOpen: (Card) -> Unit,
    onPlay: (Card) -> Unit,
    onPlayContinue: (Card) -> Unit,
    onScrolledToTop: (Boolean) -> Unit,
    canTakeFocus: () -> Boolean,
    seeAll: (shelfId: String) -> (() -> Unit)?,
    update: UpdateActions,
) {
    val focus = rememberFocusMemory()
    val listState = rememberLazyListState()
    val scope = rememberCoroutineScope()
    val heroHeight = canvasHeight() * 0.72f
    var heroIndex by rememberSaveable { mutableIntStateOf(0) }
    val heroCard = content.hero.getOrNull(heroIndex % content.hero.size.coerceAtLeast(1))
    var heroFocused by remember { mutableStateOf(false) }
    val homeKey = when {
        heroCard != null -> PLAY_KEY
        else -> content.shelves.first().let { cardFocusKey(it.id, it.cards.first()) }
    }

    val atTop by remember { derivedStateOf { listState.firstVisibleItemIndex == 0 && listState.firstVisibleItemScrollOffset < 80 } }
    LaunchedEffect(atTop) { onScrolledToTop(atTop) }

    // The background dims as the shelves scroll over it.
    val backgroundAlpha by remember {
        derivedStateOf {
            if (listState.firstVisibleItemIndex > 0) {
                0.3f
            } else {
                val heroPx = listState.layoutInfo.visibleItemsInfo.firstOrNull()?.size?.coerceAtLeast(1) ?: 1
                1f - 0.7f * (listState.firstVisibleItemScrollOffset.toFloat() / heroPx).coerceIn(0f, 1f)
            }
        }
    }

    // Arrival (first launch or back from a detail page): focus Play or the remembered card.
    LaunchedEffect(Unit) {
        focus.restore(homeKey, canTakeFocus)
    }

    // A refresh can remove the focused card (a finished Continue Watching item): move focus to its
    // neighbour in the same shelf, or to Play.
    var previous by remember { mutableStateOf(content) }
    LaunchedEffect(content) {
        val before = previous
        previous = content
        val key = focus.focusedKey ?: return@LaunchedEffect
        if (before === content || key == PLAY_KEY || key == DETAILS_KEY || content.hasCardKey(key)) return@LaunchedEffect
        if (!canTakeFocus()) return@LaunchedEffect
        focus.restore(content.neighbourKey(before, key) ?: homeKey, canTakeFocus)
    }

    // Rotate through the hero cards while the user rests on the hero buttons, until the remote is touched: from then on
    // the card under «Play» changes only when the user steps to another.
    var heroHeld by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(heroFocused, heroHeld, heroIndex, content.hero.size) {
        if (heroFocused && !heroHeld && content.hero.size > 1) {
            delay(HERO_ROTATE_MS)
            heroIndex = (heroIndex + 1) % content.hero.size
        }
    }

    // Back from deep in the shelves returns to the top first, then leaves the app.
    // Derived: the focused key changes with every D-pad move, this only when focus leaves or returns to the top.
    val backEnabled by remember(focus, homeKey) { derivedStateOf { focus.focusedKey != null && focus.focusedKey != homeKey } }
    BackHandler(enabled = backEnabled) {
        scope.launch {
            listState.animateScrollToItem(0)
            focus.requesters.tryRequestFocus(homeKey)
        }
    }

    // A focused update pill that goes away («Позже») gives the focus back to the hero.
    LaunchedEffect(update.state) {
        val key = focus.focusedKey ?: return@LaunchedEffect
        if (key.startsWith("update/") && key !in UpdateCardTags.buttons(update.state)) focus.restore(homeKey, canTakeFocus)
    }

    Box(
        Modifier.fillMaxSize().onPreviewKeyEvent {
            if (it.type == KeyEventType.KeyDown) heroHeld = true
            false
        },
    ) {
        HeroBackground(heroCard, Modifier.graphicsLayer { alpha = backgroundAlpha })
        VerticalShelfScrolling {
            LazyColumn(
                state = listState,
                contentPadding = PaddingValues(bottom = 56.dp),
                verticalArrangement = Arrangement.spacedBy(30.dp),
                modifier = Modifier.fillMaxSize(),
            ) {
                if (heroCard != null) {
                    item(key = "hero", contentType = "hero") {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(heroHeight)
                                .padding(start = ScreenPaddingH, end = ScreenPaddingH, bottom = 4.dp),
                            contentAlignment = Alignment.BottomStart,
                        ) {
                            HeroInfo(
                                card = heroCard,
                                heroSource = content.heroSource,
                                count = content.hero.size,
                                index = heroIndex % content.hero.size,
                                playButton = {
                                    HeroPlayButton(heroCard, onClick = { onPlay(heroCard) }, modifier = Modifier.remembersFocus(focus, PLAY_KEY))
                                },
                                detailsButton = {
                                    HeroDetailsButton(onClick = { onOpen(heroCard) }, modifier = Modifier.remembersFocus(focus, DETAILS_KEY))
                                },
                                onStep = { step -> heroIndex = Math.floorMod(heroIndex + step, content.hero.size) },
                                modifier = Modifier.onFocusChanged {
                                    heroFocused = it.hasFocus
                                    // The hero is taller than the focus zone; show all of it again.
                                    if (it.hasFocus && (listState.firstVisibleItemIndex != 0 || listState.firstVisibleItemScrollOffset != 0)) {
                                        scope.launch { listState.animateScrollToItem(0) }
                                    }
                                },
                            )
                        }
                    }
                } else {
                    item(key = "top") { Spacer(Modifier.height(88.dp)) }
                }
                if (update.state != UpdateBanner.Hidden) {
                    item(key = "update", contentType = "update") {
                        UpdateCard(
                            state = update.state,
                            onUpdate = update.onUpdate,
                            onLater = update.onLater,
                            modifier = Modifier.padding(horizontal = ScreenPaddingH),
                            buttonModifier = { key -> Modifier.remembersFocus(focus, key) },
                        )
                    }
                }
                items(content.shelves, key = { it.id }, contentType = { "shelf" }) { shelf ->
                    ShelfRow(
                        shelfId = shelf.id,
                        title = shelf.title,
                        cards = shelf.cards,
                        // Continue Watching resumes right away; other shelves open the detail page.
                        onOpen = if (shelf.id == ShelfId.CONTINUE) onPlayContinue else onOpen,
                        focus = focus,
                        shapeOf = if (shelf.id == ShelfId.CONTINUE) { _ -> CardShape.Wide } else { card -> card.defaultShape() },
                        // A long press on a Continue card opens its page (Play from Beginning, the series).
                        onLongPress = if (shelf.id == ShelfId.CONTINUE) onOpen else null,
                        onSeeAll = seeAll(shelf.id),
                    )
                }
            }
        }
    }
}

/** The update card's state and actions on the TV's Home. */
@androidx.compose.runtime.Immutable
private class UpdateActions(val state: UpdateBanner, val onUpdate: () -> Unit, val onLater: () -> Unit)

private fun HomeContent.hasCardKey(key: String): Boolean =
    shelves.any { shelf -> shelf.cards.any { cardFocusKey(shelf.id, it) == key } }

/** The card now at the position [key] had in [before]'s shelf (or that shelf's last card). */
private fun HomeContent.neighbourKey(before: HomeContent, key: String): String? {
    val oldShelf = before.shelves.firstOrNull { shelf -> shelf.cards.any { cardFocusKey(shelf.id, it) == key } } ?: return null
    val index = oldShelf.cards.indexOfFirst { cardFocusKey(oldShelf.id, it) == key }
    val shelf = shelves.firstOrNull { it.id == oldShelf.id }?.takeIf { it.cards.isNotEmpty() } ?: return null
    return cardFocusKey(shelf.id, shelf.cards[index.coerceAtMost(shelf.cards.lastIndex)])
}
