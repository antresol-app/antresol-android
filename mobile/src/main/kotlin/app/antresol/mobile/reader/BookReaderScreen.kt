package app.antresol.mobile.reader

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.view.accessibility.AccessibilityManager
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsIgnoringVisibility
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import app.antresol.core.reading.ReaderMessage
import app.antresol.core.reading.TapZone
import app.antresol.mobile.R
import app.antresol.mobile.ui.components.ErrorView
import app.antresol.mobile.ui.components.GlassIconButton
import app.antresol.mobile.ui.components.GlassPillButton
import app.antresol.mobile.ui.components.LoadingView
import app.antresol.mobile.ui.components.MobileIcons
import app.antresol.ui.LoadState
import app.antresol.ui.theme.Antresol
import app.antresol.ui.theme.AntresolColors
import app.antresol.ui.theme.AntresolSpacing
import app.antresol.ui.theme.ReaderPageColors
import app.antresol.ui.components.AntresolIcons
import app.antresol.ui.R as UiR
import java.text.NumberFormat
import kotlin.math.ceil
import kotlinx.coroutines.delay

/** The panels hide this long after a page is there or after they were called up. */
private const val PANELS_MS = 3_000L

/** How long the reader page has to say that it started. */
private const val PAGE_START_MS = 20_000L

private enum class ReaderSheet { CONTENTS, SEARCH, APPEARANCE }

/**
 * EPUB, FB2, MOBI and AZW3 books on the server's reader page: the edges of the screen or a swipe turn the page, the
 * middle shows the title, the contents, the search, the settings and the position in the book.
 */
@Composable
fun BookReaderScreen(viewModel: BookReaderViewModel, onBack: () -> Unit) {
    when (val state = viewModel.state) {
        LoadState.Loading -> ReaderStateBox(onBack) { LoadingView() }
        is LoadState.Failed -> ReaderStateBox(onBack) {
            if (state.error is NothingToReadException) {
                Text(stringResource(R.string.reader_unavailable), style = Antresol.typography.body)
            } else {
                ErrorView(state.error, onRetry = viewModel::reload)
            }
        }
        is LoadState.Ready -> {
            val failure = viewModel.failure
            if (failure == null) {
                BookPages(state.value, viewModel, onBack)
            } else {
                BookFailed(failure, viewModel::retry, onBack)
            }
        }
    }
}

@Composable
private fun BookFailed(failure: ReaderFailure, onRetry: () -> Unit, onBack: () -> Unit) {
    ReaderStateBox(onBack) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(AntresolSpacing.xl)) {
            Text(
                stringResource(if (failure == ReaderFailure.PAGE) R.string.reader_webview_old else R.string.reader_unavailable),
                style = Antresol.typography.body.copy(color = AntresolColors.LabelSecondary),
                textAlign = TextAlign.Center,
            )
            GlassPillButton(text = stringResource(UiR.string.action_retry), onClick = onRetry)
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun BookPages(book: TextBook, viewModel: BookReaderViewModel, onBack: () -> Unit) {
    val context = LocalContext.current
    val dark = isSystemInDarkTheme()
    val language = if (LocalConfiguration.current.locales[0].language == "ru") "ru" else "en"
    val colors = ReaderPageColors.of(viewModel.prefs.rendered(dark).theme)
    val explored = rememberTouchExploration()
    val saveFailing by viewModel.saveFailing.collectAsState()
    var chrome by rememberSaveable { mutableStateOf(true) }
    var sheet by rememberSaveable { mutableStateOf<ReaderSheet?>(null) }
    var scrubbing by remember { mutableStateOf(false) }
    val shown = viewModel.shown
    // A screen reader cannot tap the page's middle, so for it the panels stay; so they do while the place is not saved.
    val panels = chrome || explored || !shown || saveFailing

    ImmersiveMode(!panels && sheet == null)
    LaunchedEffect(chrome, shown, sheet, scrubbing) {
        if (chrome && shown && sheet == null && !scrubbing) {
            delay(PANELS_MS)
            chrome = false
        }
    }
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) { viewModel.flush() }

    val onMessage by rememberUpdatedState<(ReaderMessage) -> Unit> { message ->
        viewModel.handle(message, dark, language)
        if (message is ReaderMessage.Tap) chrome = message.zone == TapZone.CENTER && !chrome
    }
    // A new web view for each life of the page's process.
    var life by remember { mutableIntStateOf(0) }
    LaunchedEffect(life) {
        delay(PAGE_START_MS)
        if (!viewModel.pageStarted) viewModel.pageFailed()
    }

    val insets = WindowInsets.systemBarsIgnoringVisibility.union(WindowInsets.displayCutout)
    var topBar by remember { mutableIntStateOf(0) }
    var bottomBar by remember { mutableIntStateOf(0) }
    val density = LocalDensity.current
    Box(Modifier.fillMaxSize().background(colors.background)) {
        // The page keeps one size while the panels come and go; under a screen reader they are not over it.
        val pageSpace = if (explored) {
            with(density) { Modifier.padding(PaddingValues(top = topBar.toDp(), bottom = bottomBar.toDp())).windowInsetsPadding(insets.only(WindowInsetsSides.Horizontal)) }
        } else {
            Modifier.windowInsetsPadding(insets)
        }
        key(life) {
            AndroidView(
                factory = { viewContext ->
                    val page = ReaderWebPage(
                        viewContext,
                        book.file,
                        book.fileId,
                        onMessage = { onMessage(it) },
                        onDrag = {
                            viewModel.userMoved()
                            chrome = false
                        },
                        onExternalLink = { openOutside(context, it) },
                        onGone = { if (life == 0) life++ else viewModel.pageFailed() },
                    )
                    viewModel.attach(page.evaluate)
                    page.view.tag = page
                    page.view
                },
                update = { it.setBackgroundColor(colors.background.toArgb()) },
                onRelease = { view ->
                    (view.tag as? ReaderWebPage)?.let {
                        viewModel.detach(it.evaluate)
                        it.destroy()
                    }
                },
                modifier = Modifier.fillMaxSize().then(pageSpace).testTag("book-page"),
            )
        }
        if (!shown) {
            val opening = stringResource(R.string.reader_opening)
            CircularProgressIndicator(
                color = colors.text,
                strokeWidth = AntresolSpacing.xs / 2,
                modifier = Modifier.align(Alignment.Center).size(AntresolSpacing.xxxl).semantics { contentDescription = opening },
            )
        }
        AnimatedVisibility(panels, enter = fadeIn(), exit = fadeOut(), modifier = Modifier.align(Alignment.TopCenter)) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .onSizeChanged { topBar = it.height }
                    .background(AntresolColors.BarGlass)
                    .windowInsetsPadding(insets.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal))
                    .padding(horizontal = AntresolSpacing.m, vertical = AntresolSpacing.s),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(AntresolSpacing.s),
            ) {
                GlassIconButton(MobileIcons.ChevronLeft, stringResource(R.string.back), onBack)
                Text(book.title, style = Antresol.typography.title, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                if (shown) {
                    if (viewModel.toc.isNotEmpty()) {
                        GlassIconButton(ReaderIcons.Contents, stringResource(R.string.reader_contents), { sheet = ReaderSheet.CONTENTS })
                    }
                    GlassIconButton(AntresolIcons.Search, stringResource(R.string.reader_search), { sheet = ReaderSheet.SEARCH })
                    GlassIconButton(ReaderIcons.TextSize, stringResource(R.string.reader_appearance), { sheet = ReaderSheet.APPEARANCE })
                }
            }
        }
        AnimatedVisibility(panels && shown, enter = fadeIn(), exit = fadeOut(), modifier = Modifier.align(Alignment.BottomCenter)) {
            PositionBar(
                viewModel,
                stepButtons = explored,
                saveFailing = saveFailing,
                onScrubbing = { scrubbing = it },
                modifier = Modifier
                    .onSizeChanged { bottomBar = it.height }
                    .background(AntresolColors.BarGlass)
                    .windowInsetsPadding(insets.only(WindowInsetsSides.Bottom + WindowInsetsSides.Horizontal)),
            )
        }
    }

    when (sheet) {
        ReaderSheet.CONTENTS -> ContentsSheet(viewModel.toc, viewModel.chapter, onPick = {
            viewModel.goTo(it)
            sheet = null
            chrome = false
        }, onDismiss = { sheet = null })
        ReaderSheet.SEARCH -> SearchSheet(viewModel.query, viewModel.hits, viewModel.searching, onSearch = viewModel::search, onPick = {
            viewModel.goTo(it.cfi)
            sheet = null
            chrome = false
        }, onDismiss = {
            viewModel.clearSearch()
            sheet = null
        })
        ReaderSheet.APPEARANCE -> AppearanceSheet(viewModel.prefs, dark, onChange = { viewModel.changePrefs(it, dark) }, onDismiss = { sheet = null })
        null -> Unit
    }
}

/** The chapter, the page and the scale of the whole book. */
@Composable
private fun PositionBar(viewModel: BookReaderViewModel, stepButtons: Boolean, saveFailing: Boolean, onScrubbing: (Boolean) -> Unit, modifier: Modifier) {
    var dragged by remember { mutableStateOf<Float?>(null) }
    val page = viewModel.page
    val pages = viewModel.pages
    // By page when the pages are known: the first page is then at the start of the scale.
    val at = if (page != null && pages != null && pages > 1) (page - 1f) / (pages - 1) else (viewModel.fraction ?: 0.0).toFloat()
    val counter = dragged.let { to ->
        when {
            pages != null && to != null -> stringResource(R.string.reader_page_of, ceil(to * pages).toInt().coerceIn(1, pages), pages)
            pages != null && page != null -> stringResource(R.string.reader_page_of, page, pages)
            else -> NumberFormat.getPercentInstance(LocalConfiguration.current.locales[0]).format((to ?: at).toDouble())
        }
    }
    val position = stringResource(R.string.reader_position)
    Column(modifier.fillMaxWidth().padding(horizontal = AntresolSpacing.l, vertical = AntresolSpacing.s)) {
        Row(horizontalArrangement = Arrangement.spacedBy(AntresolSpacing.m)) {
            Text(viewModel.chapter, style = Antresol.typography.caption, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
            Text(counter, style = Antresol.typography.caption, maxLines = 1)
        }
        if (saveFailing) Text(stringResource(R.string.reader_not_saved), style = Antresol.typography.caption.copy(color = AntresolColors.Orange))
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(AntresolSpacing.s)) {
            if (stepButtons) GlassIconButton(MobileIcons.ChevronLeft, stringResource(R.string.reader_previous_page), { viewModel.turn(forward = false) })
            Slider(
                value = dragged ?: at,
                onValueChange = {
                    dragged = it
                    onScrubbing(true)
                },
                onValueChangeFinished = {
                    dragged?.let { viewModel.seek(it.toDouble()) }
                    dragged = null
                    onScrubbing(false)
                },
                colors = SliderDefaults.colors(
                    thumbColor = AntresolColors.Label,
                    activeTrackColor = AntresolColors.Label,
                    inactiveTrackColor = AntresolColors.SliderTrack,
                ),
                modifier = Modifier.weight(1f).semantics {
                    contentDescription = position
                    stateDescription = counter
                },
            )
            if (stepButtons) GlassIconButton(ReaderIcons.ChevronRight, stringResource(R.string.reader_next_page), { viewModel.turn(forward = true) })
        }
    }
}

/** True while a screen reader explores by touch. */
@Composable
private fun rememberTouchExploration(): Boolean {
    val context = LocalContext.current
    val manager = remember(context) { context.getSystemService(Context.ACCESSIBILITY_SERVICE) as AccessibilityManager }
    var on by remember { mutableStateOf(manager.isTouchExplorationEnabled) }
    DisposableEffect(manager) {
        val listener = AccessibilityManager.TouchExplorationStateChangeListener { on = it }
        manager.addTouchExplorationStateChangeListener(listener)
        onDispose { manager.removeTouchExplorationStateChangeListener(listener) }
    }
    return on
}

/** A link of the book, in the phone's browser or mail app; nothing happens when there is none. */
private fun openOutside(context: Context, url: String) {
    runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
}
