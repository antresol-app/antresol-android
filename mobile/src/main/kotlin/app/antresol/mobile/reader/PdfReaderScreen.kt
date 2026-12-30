package app.antresol.mobile.reader

import android.graphics.Bitmap
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListLayoutInfo
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import app.antresol.mobile.R
import app.antresol.ui.LoadState
import app.antresol.mobile.ui.components.ErrorView
import app.antresol.mobile.ui.components.GlassIconButton
import app.antresol.mobile.ui.components.LoadingView
import app.antresol.mobile.ui.components.MobileIcons
import app.antresol.ui.theme.Antresol
import app.antresol.ui.theme.AntresolColors
import app.antresol.ui.theme.AntresolSpacing
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/**
 * PDF reader: pages in one vertical scroll, rendered on demand at screen width (those on a zoomed screen
 * again, for its zoom); pinch or double tap to zoom, tap for the title bar and page slider.
 */
@Composable
fun PdfReaderScreen(viewModel: PdfReaderViewModel, onBack: () -> Unit) {
    Box(Modifier.fillMaxSize().background(AntresolColors.Letterbox)) {
        when (val state = viewModel.state) {
            LoadState.Loading -> ReaderStateBox(onBack) { LoadingView() }
            is LoadState.Failed -> ReaderStateBox(onBack) {
                if (state.error is NothingToReadException) {
                    Text(stringResource(R.string.reader_unavailable), style = Antresol.typography.body)
                } else {
                    ErrorView(state.error, onRetry = viewModel::reload)
                }
            }
            is LoadState.Ready -> PdfPages(state.value, viewModel, onBack)
        }
    }
}

@Composable
private fun PdfPages(book: PdfBook, viewModel: PdfReaderViewModel, onBack: () -> Unit) {
    val document = book.document
    val count = document.pageCount
    // Not saved with the screen: after the process was killed the page is the server's, which may be another by then.
    val place = viewModel.place
    val list = remember(viewModel) { LazyListState(firstVisibleItemIndex = place.page ?: book.startPage) }
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) { place.stop() }
    LifecycleEventEffect(Lifecycle.Event.ON_START) { place.start() }
    val zoom = remember { ZoomState() }
    val scope = rememberCoroutineScope()
    var chrome by rememberSaveable { mutableStateOf(false) }
    ImmersiveMode(!chrome)
    LaunchedEffect(list) {
        // The pages laid out may start above the one asked for (the end of the book): that is where it opened, not a turn.
        snapshotFlow { list.layoutInfo.visibleItemsInfo.isNotEmpty() }.first { it }
        place.settled(list.firstVisibleItemIndex, count)
        snapshotFlow { list.firstVisibleItemIndex }.collect { place.onPage(it, count) }
    }
    LaunchedEffect(place.jump) {
        place.jump?.let {
            list.scrollToItem(it.page)
            place.settled(list.firstVisibleItemIndex, count)
        }
    }

    val controls = stringResource(R.string.reader_controls)
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val widthPx = with(LocalDensity.current) { maxWidth.coerceAtMost(900.dp).roundToPx() }
        // The pages in sight of a zoomed screen and the width they are drawn at, once it rests (the slider moves the list too).
        val detailed by produceState(PdfZoom(), list, zoom, widthPx) {
            snapshotFlow { listOf(zoom.scale, zoom.offset, list.firstVisibleItemIndex, list.firstVisibleItemScrollOffset) }.collectLatest {
                delay(ZOOM_SETTLE_MS)
                value = if (zoom.isZoomed) PdfZoom(pagesInSight(list.layoutInfo, zoom), pdfZoomWidth(widthPx, zoom.scale)) else PdfZoom()
            }
        }
        LazyColumn(
            state = list,
            contentPadding = PaddingValues(vertical = AntresolSpacing.s),
            verticalArrangement = Arrangement.spacedBy(AntresolSpacing.s),
            horizontalAlignment = Alignment.CenterHorizontally,
            userScrollEnabled = !zoom.isZoomed,
            modifier = Modifier
                .fillMaxSize()
                .zoomable(zoom) { _, _ -> chrome = !chrome }
                .testTag("pdf-pages"),
        ) {
            items(count) { index ->
                PdfPage(
                    document,
                    index,
                    if (index in detailed.pages) detailed.widthPx else widthPx,
                    stringResource(R.string.reader_page_of, index + 1, count),
                    Modifier.readerTapAction(controls) { chrome = !chrome },
                )
            }
        }
    }

    AnimatedVisibility(chrome, enter = fadeIn(), exit = fadeOut(), modifier = Modifier.fillMaxSize()) {
        Box(Modifier.fillMaxSize()) {
            Row(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .fillMaxWidth()
                    .background(Brush.verticalGradient(listOf(AntresolColors.ScrimEdge, Color.Transparent)))
                    .windowInsetsPadding(WindowInsets.safeDrawing)
                    .padding(horizontal = AntresolSpacing.l, vertical = AntresolSpacing.m),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(AntresolSpacing.m),
            ) {
                GlassIconButton(MobileIcons.ChevronLeft, stringResource(R.string.back), onBack)
                Text(book.title, style = Antresol.typography.title, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
            }
            Column(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .background(Brush.verticalGradient(listOf(Color.Transparent, AntresolColors.ScrimEdge)))
                    .windowInsetsPadding(WindowInsets.safeDrawing)
                    .padding(horizontal = AntresolSpacing.xl, vertical = AntresolSpacing.m),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(stringResource(R.string.reader_page_of, list.firstVisibleItemIndex + 1, count), style = Antresol.typography.caption)
                if (count > 1) PageSlider(list.firstVisibleItemIndex, count, rtl = false) { scope.launch { list.scrollToItem(it) } }
            }
        }
    }
}

/** The [pages] shown larger than the screen's width, drawn [widthPx] wide. */
private data class PdfZoom(val pages: Set<Int> = emptySet(), val widthPx: Int = 0)

/** How long a zoomed screen rests before its pages are drawn again. */
private const val ZOOM_SETTLE_MS = 150L

/** The pages of the list that a zoomed screen shows a part of: the others need no larger picture. */
private fun pagesInSight(layout: LazyListLayoutInfo, zoom: ZoomState): Set<Int> {
    val middle = layout.viewportSize.height / 2f
    fun onScreen(y: Float) = (y - middle) * zoom.scale + middle + zoom.offset.y
    return layout.visibleItemsInfo.filter { item ->
        val top = (item.offset - layout.viewportStartOffset).toFloat()
        onScreen(top) < layout.viewportSize.height && onScreen(top + item.size) > 0
    }.mapTo(mutableSetOf()) { it.index }
}

@Composable
private fun PdfPage(document: PdfDocument, index: Int, widthPx: Int, description: String, modifier: Modifier) {
    val bitmap by produceState<Bitmap?>(null, document, index, widthPx) { value = document.render(index, widthPx) }
    Box(
        Modifier
            .widthIn(max = 900.dp)
            .fillMaxWidth()
            .aspectRatio(document.aspectRatios[index].coerceIn(0.2f, 5f))
            .background(AntresolColors.Paper)
            .semantics { contentDescription = description }
            .then(modifier),
    ) {
        bitmap?.let {
            Image(it.asImageBitmap(), contentDescription = null, contentScale = ContentScale.FillWidth, modifier = Modifier.fillMaxSize())
        }
    }
}
