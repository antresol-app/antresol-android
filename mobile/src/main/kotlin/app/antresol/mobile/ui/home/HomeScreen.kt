package app.antresol.mobile.ui.home

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import app.antresol.core.model.Card
import app.antresol.core.model.HomeContent
import app.antresol.core.model.Shelf
import app.antresol.core.model.ShelfId
import app.antresol.core.ways.WayPlayback
import app.antresol.mobile.ui.detail.NoticeSnackbars
import app.antresol.ui.LoadState
import app.antresol.ui.userMessage
import app.antresol.ui.ways.Attach
import app.antresol.mobile.ui.LocalBottomBarPadding
import app.antresol.mobile.ui.components.CardStyle
import app.antresol.mobile.ui.components.EmptyView
import app.antresol.mobile.ui.components.ErrorView
import app.antresol.mobile.ui.components.LoadingView
import app.antresol.mobile.ui.components.PageSideInsets
import app.antresol.mobile.ui.components.RefreshBox
import app.antresol.mobile.ui.components.Shelf
import app.antresol.mobile.ui.components.TabHeader
import app.antresol.mobile.ui.components.fullBleed
import app.antresol.mobile.ui.components.pageListPadding
import app.antresol.ui.R
import app.antresol.ui.theme.AntresolColors

/**
 * Home: the hero (with the tab header floating over it) and every non-empty `/api/home` shelf.
 * Continue Watching uses wide 16:9 tiles. Comes back fresh after playback (refresh on resume). A title watched outside the
 * library (an addon's place, a Family member's) is a Continue card too: a tap plays it through its addon, a long press opens
 * its title page; in the other shelves it opens that page.
 */
@Composable
fun HomeScreen(
    viewModel: HomeViewModel,
    onOpen: (Card) -> Unit,
    /** A Continue Watching tile: carry on playing or reading (a long press opens its page). */
    onContinue: (Card) -> Unit,
    onPlay: (Card) -> Unit,
    onSeeAll: (Shelf) -> Unit,
    /** «On Air Now», after the first shelf (as on the web); draws nothing without channels. */
    onAir: @Composable () -> Unit = {},
    /** A pull to refresh started: what else the session caches is read again too. */
    onPullRefresh: () -> Unit = {},
    /** Plays what an addon's way answered with, for a title off the library started from Continue Watching. */
    onPlayWay: (WayPlayback) -> Unit = {},
) {
    LifecycleResumeEffect(viewModel) {
        viewModel.refresh()
        onPauseOrDispose { }
    }
    val bottom = LocalBottomBarPadding.current
    // Why an online card started nothing: the addon's own words, or the way's failure.
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val notices = remember(scope, snackbar) { NoticeSnackbars(scope, snackbar) }
    val resources = LocalContext.current.resources
    viewModel.ways.Attach(null, resources, onPlay = onPlayWay, onText = notices::show)
    viewModel.failure?.let { error ->
        LaunchedEffect(error) {
            viewModel.failureShown()
            notices.show(error.userMessage(resources))
        }
    }
    // A title off the library plays through its addon; when nothing can start it from here, its page opens.
    val continueCard: (Card) -> Unit = { card -> if (card.opensTitlePage) viewModel.playOnline(card) { onOpen(card) } else onContinue(card) }
    Box(Modifier.fillMaxSize()) {
        RefreshBox(viewModel.refreshing, onRefresh = { onPullRefresh(); viewModel.pullToRefresh() }, Modifier.fillMaxSize().background(AntresolColors.Background)) {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = pageListPadding(bottom.calculateBottomPadding() + 16.dp),
            ) {
                when (val state = viewModel.state) {
                    LoadState.Loading -> {
                        item("top") { TabHeader() }
                        item("loading") { LoadingView() }
                    }
                    is LoadState.Failed -> {
                        item("top") { TabHeader() }
                        item("error") { ErrorView(state.error, onRetry = viewModel::reload) }
                    }
                    is LoadState.Ready -> {
                        val content = state.value
                        item("top") {
                            if (content.hero.isEmpty()) {
                                TabHeader()
                            } else {
                                // The hero's backdrop goes edge to edge; what lies over it keeps clear of the cutout.
                                val sides = PageSideInsets
                                Box(Modifier.fullBleed(sides)) {
                                    Hero(content.hero, content.heroSource, onPlay = onPlay, onDetails = onOpen)
                                    TabHeader(Modifier.align(Alignment.TopCenter).windowInsetsPadding(sides))
                                }
                            }
                        }
                        if (content.isEmpty) item("empty") { EmptyView(stringResource(R.string.home_empty)) }
                        if (content.shelves.isEmpty()) item("on-air") { onAir() }
                        content.shelves.forEachIndexed { index, shelf ->
                            item(shelf.id, contentType = "shelf") {
                                val continuing = shelf.id == ShelfId.CONTINUE
                                Shelf(
                                    title = shelf.title,
                                    cards = shelf.cards,
                                    onOpen = if (continuing) continueCard else onOpen,
                                    onLongPress = if (continuing) onOpen else null,
                                    style = if (continuing) CardStyle.Wide else null,
                                    onSeeAll = { onSeeAll(shelf) },
                                )
                            }
                            if (index == 0) item("on-air") { onAir() }
                        }
                    }
                }
            }
        }
        SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter).padding(bottom))
    }
}
