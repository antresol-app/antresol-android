package app.antresol.mobile.reader

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerState
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import app.antresol.mobile.R
import app.antresol.ui.LoadState
import app.antresol.mobile.ui.LocalMediaUrls
import app.antresol.mobile.ui.components.ErrorView
import app.antresol.mobile.ui.components.GlassIconButton
import app.antresol.mobile.ui.components.GlassPillButton
import app.antresol.mobile.ui.components.LoadingView
import app.antresol.mobile.ui.components.MobileIcons
import app.antresol.mobile.ui.components.PrimaryPillButton
import app.antresol.ui.theme.Antresol
import app.antresol.ui.theme.AntresolColors
import app.antresol.ui.theme.AntresolSpacing
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import coil.compose.AsyncImage
import coil.compose.AsyncImagePainter
import coil.request.CachePolicy
import coil.request.ImageRequest
import coil.size.Precision
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/**
 * Comic/manga reader: one page per screen, swiped in the volume's reading direction (manga
 * right to left), pinch or double tap to zoom, tap the edges to turn pages and the middle for
 * the title bar and page slider. Reaching the last page shows the bar with the next volume.
 */
@Composable
fun ComicReaderScreen(viewModel: ComicReaderViewModel, onBack: () -> Unit, onOpenVolume: (Long) -> Unit) {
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
            is LoadState.Ready -> ComicPagesView(state.value, viewModel, onBack, onOpenVolume)
        }
    }
}

@Composable
private fun ComicPagesView(volume: ComicVolume, viewModel: ComicReaderViewModel, onBack: () -> Unit, onOpenVolume: (Long) -> Unit) {
    val urls = LocalMediaUrls.current
    val count = volume.pages.count
    val rtl = volume.pages.isRightToLeft
    // Not saved with the screen: after the process was killed the page is the server's, which may be another by then.
    val place = viewModel.place
    val pager = remember(viewModel) { PagerState(currentPage = place.page ?: volume.startPage) { count } }
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) { place.stop() }
    LifecycleEventEffect(Lifecycle.Event.ON_START) { place.start() }
    LaunchedEffect(place.jump) {
        place.jump?.let {
            pager.scrollToPage(it.page)
            place.settled(pager.currentPage, count)
        }
    }
    val scope = rememberCoroutineScope()
    val zoom = remember { mutableStateMapOf<Int, ZoomState>() }
    var chrome by rememberSaveable { mutableStateOf(false) }
    ImmersiveMode(!chrome)

    LaunchedEffect(pager.settledPage) {
        place.onPage(pager.settledPage, count)
        zoom.filterKeys { it != pager.settledPage }.values.forEach { it.reset() }
        // Turned to the end of the volume: bring up the bar with "Next Volume".
        if (pager.settledPage != volume.startPage && pager.settledPage == count - 1 && volume.nextId > 0) chrome = true
    }
    val controls = stringResource(R.string.reader_controls)
    val turn: (Int) -> Unit = { delta ->
        val target = (pager.currentPage + delta).coerceIn(0, count - 1)
        scope.launch { pager.animateScrollToPage(target) }
    }

    HorizontalPager(
        state = pager,
        reverseLayout = rtl,
        beyondViewportPageCount = 1,
        userScrollEnabled = zoom[pager.currentPage]?.isZoomed != true,
        key = { it },
        modifier = Modifier.fillMaxSize().testTag("comic-pager"),
    ) { index ->
        val state = zoom.getOrPut(index) { ZoomState() }
        var loading by remember { mutableStateOf(true) }
        var failed by remember { mutableStateOf(false) }
        // Bumped by "Try Again": a new request for the same page (not served from the failed one).
        var attempt by remember { mutableIntStateOf(0) }
        val context = LocalContext.current
        BoxWithConstraints(
            Modifier
                .fillMaxSize()
                .readerTapAction(controls) { chrome = !chrome }
                .zoomable(state) { tap, size ->
                    val third = size.width / 3f
                    // Edge taps turn the page that lies on that side.
                    val leftIsBack = !rtl
                    when {
                        tap.x < third -> turn(if (leftIsBack) -1 else 1)
                        tap.x > 2 * third -> turn(if (leftIsBack) 1 else -1)
                        else -> chrome = !chrome
                    }
                },
            contentAlignment = Alignment.Center,
        ) {
            val url = urls?.comicPage(volume.fileId, index)
            val request = remember(url, attempt) {
                ImageRequest.Builder(context).data(url).memoryCacheKey("$url#$attempt").build()
            }
            AsyncImage(
                model = request,
                contentDescription = stringResource(R.string.reader_page_of, index + 1, count),
                contentScale = ContentScale.Fit,
                onState = {
                    loading = it is AsyncImagePainter.State.Loading
                    failed = it is AsyncImagePainter.State.Error
                },
                modifier = Modifier.fillMaxSize(),
            )
            // The picture above is only as large as the screen: a zoomed page is read again in more detail and drawn over it.
            val detailed = if (state.isZoomed && index == pager.settledPage && !failed) {
                comicZoomSize(constraints.maxWidth, constraints.maxHeight, volume.pages.sizes.getOrNull(index), pdfMaxPagePixels(Runtime.getRuntime().maxMemory()))
            } else {
                null
            }
            if (detailed != null) {
                AsyncImage(
                    // Kept out of the memory cache: one such page is as large as all that is in it.
                    model = remember(url, attempt, detailed) {
                        ImageRequest.Builder(context).data(url).size(detailed.first, detailed.second).precision(Precision.INEXACT)
                            .memoryCachePolicy(CachePolicy.DISABLED).build()
                    },
                    contentDescription = null,
                    contentScale = ContentScale.Fit,
                    modifier = Modifier.fillMaxSize(),
                )
            }
            if (loading) CircularProgressIndicator(color = AntresolColors.LabelSecondary, strokeWidth = 2.dp, modifier = Modifier.size(28.dp))
            if (failed) {
                // Below the middle, so a tap in the middle still toggles the bar.
                Column(modifier = Modifier.padding(top = 180.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(AntresolSpacing.l)) {
                    Text(
                        stringResource(R.string.reader_page_failed, index + 1),
                        style = Antresol.typography.body.copy(color = AntresolColors.LabelSecondary),
                    )
                    GlassPillButton(
                        text = stringResource(app.antresol.ui.R.string.action_retry),
                        onClick = { attempt++ },
                        modifier = Modifier.testTag("reader-page-retry"),
                    )
                }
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
                Column(Modifier.weight(1f)) {
                    Text(volume.title, style = Antresol.typography.title, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    if (volume.subtitle.isNotBlank()) Text(volume.subtitle, style = Antresol.typography.caption, maxLines = 1)
                }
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
                if (pager.currentPage == count - 1 && volume.nextId > 0) {
                    PrimaryPillButton(
                        text = stringResource(R.string.reader_next_volume),
                        onClick = { onOpenVolume(volume.nextId) },
                        modifier = Modifier.padding(bottom = AntresolSpacing.s).testTag("reader-next-volume"),
                    )
                }
                Text(
                    stringResource(R.string.reader_page_of, pager.currentPage + 1, count),
                    style = Antresol.typography.caption,
                    modifier = Modifier.testTag("reader-page"),
                )
                if (count > 1) {
                    PageSlider(pager.currentPage, count, rtl) { scope.launch { pager.scrollToPage(it) } }
                }
            }
        }
    }
}

/**
 * The size a zoomed page is decoded at: the room it takes on a [viewWidth] by [viewHeight] screen, [ZoomState.DOUBLE_TAP_SCALE]
 * times over, at most [maxPixels]. Null when that shows nothing more: the page ([page]: width and height, as the server lists
 * them) is no larger than it already is on the screen. A page of an unknown size is asked for; it is never enlarged.
 */
internal fun comicZoomSize(viewWidth: Int, viewHeight: Int, page: List<Int>?, maxPixels: Int): Pair<Int, Int>? {
    val known = page != null && page.size >= 2 && page.all { it > 0 }
    val width = if (known) page!![0] else viewWidth
    val height = if (known) page!![1] else viewHeight
    val fit = minOf(viewWidth.toDouble() / width, viewHeight.toDouble() / height)
    val whole = if (known) 1 / fit else Double.MAX_VALUE
    val scale = minOf(ZoomState.DOUBLE_TAP_SCALE.toDouble(), whole, Math.sqrt(maxPixels / (fit * width * fit * height)))
    if (scale <= 1) return null
    return if (scale == whole) width to height else (fit * width * scale).roundToInt() to (fit * height * scale).roundToInt()
}

/** A page slider that runs in the reading direction (right to left for manga). */
@Composable
fun PageSlider(page: Int, count: Int, rtl: Boolean, onPage: (Int) -> Unit) {
    var dragging by remember { mutableStateOf<Float?>(null) }
    CompositionLocalProvider(LocalLayoutDirection provides if (rtl) LayoutDirection.Rtl else LayoutDirection.Ltr) {
        Slider(
            value = dragging ?: page.toFloat(),
            onValueChange = { dragging = it },
            onValueChangeFinished = {
                dragging?.let { onPage(it.roundToInt()) }
                dragging = null
            },
            valueRange = 0f..(count - 1).toFloat(),
            colors = SliderDefaults.colors(
                thumbColor = AntresolColors.Label,
                activeTrackColor = AntresolColors.Label,
                inactiveTrackColor = AntresolColors.SliderTrack,
            ),
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

@Composable
fun ReaderStateBox(onBack: () -> Unit, content: @Composable () -> Unit) {
    Box(Modifier.fillMaxSize().background(AntresolColors.Letterbox)) {
        Box(Modifier.windowInsetsPadding(WindowInsets.safeDrawing).padding(AntresolSpacing.l)) {
            GlassIconButton(MobileIcons.ChevronLeft, stringResource(R.string.back), onBack)
        }
        Box(Modifier.align(Alignment.Center).padding(AntresolSpacing.xxl)) { content() }
    }
}
