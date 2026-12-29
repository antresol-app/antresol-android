package app.antresol.mobile.ui.home

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import app.antresol.core.model.Card
import app.antresol.core.model.Shelf
import app.antresol.core.model.ShelfId
import app.antresol.core.ways.WayPlayback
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
    /** «Доступно обновление» (Play's in-app updates or the server's release), under the header; null while there is none. */
    updateBanner: (@Composable () -> Unit)? = null,
    /** Says why an online card started nothing, or what it left behind: the shell shows it over whichever page is open then (a failed start opens the title's page). */
    onNotice: (String) -> Unit,
    /** A kid's profile: an empty Home does not say the library is empty, only what will be here. */
    isKid: Boolean = false,
) {
    LifecycleResumeEffect(viewModel) {
        viewModel.refresh()
        onPauseOrDispose { }
    }
    val bottom = LocalBottomBarPadding.current
    // Why an online card started nothing: the addon's own words, or the way's failure.
    val resources = LocalContext.current.resources
    viewModel.ways.Attach(null, resources, onPlay = onPlayWay, onText = onNotice)
    viewModel.failure?.let { error ->
        LaunchedEffect(error) {
            viewModel.failureShown()
            onNotice(error.userMessage(resources))
        }
    }
    // Home as it was last time, the server not answering now: said once («Нет связи с сервером»).
    viewModel.offline?.let { error ->
        LaunchedEffect(error) {
            viewModel.offlineShown()
            onNotice(error.userMessage(resources))
        }
    }
    // A title off the library plays through its addon; when nothing can start it from here (or the start fails), its page opens.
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
                        updateBanner?.let { banner -> item("update") { banner() } }
                        item("loading") { LoadingView() }
                    }
                    is LoadState.Failed -> {
                        item("top") { TabHeader() }
                        updateBanner?.let { banner -> item("update") { banner() } }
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
                        updateBanner?.let { banner -> item("update") { banner() } }
                        if (content.isEmpty) item("empty") { EmptyView(stringResource(if (isKid) R.string.home_empty_kid else R.string.home_empty)) }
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
    }
}
