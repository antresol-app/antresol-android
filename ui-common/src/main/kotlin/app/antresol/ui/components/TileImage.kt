package app.antresol.ui.components

import android.graphics.BitmapShader
import android.graphics.Matrix
import android.util.LruCache
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.tween
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.Shader
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.drawscope.ContentDrawScope
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.toAndroidTileMode
import androidx.compose.ui.node.CompositionLocalConsumerModifierNode
import androidx.compose.ui.node.DrawModifierNode
import androidx.compose.ui.node.LayoutAwareModifierNode
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.node.currentValueOf
import androidx.compose.ui.node.invalidateDraw
import androidx.compose.ui.platform.InspectorInfo
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.IntSize
import androidx.core.graphics.drawable.toBitmap
import app.antresol.ui.image.AntresolImageLoader
import coil.imageLoader
import coil.memory.MemoryCache
import coil.request.ErrorResult
import coil.request.ImageRequest
import coil.request.SuccessResult
import coil.size.Precision
import coil.size.Scale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlin.math.max
import kotlin.math.min

/**
 * The picture of a tile in a long list, drawn by one modifier in [shape] behind the content: no `AsyncImage`, no clip and
 * no layer. In a poster grid `AsyncImage` was the dearest part of a new tile, and a slow TV composes a row of them for
 * every press: it keeps a painter with its states and jobs, composes the tile again when the picture comes, and looks the
 * request up on the main thread. Here a picture that is in the memory cache is drawn at once, and any other is looked up
 * and loaded off the main thread, then faded in by drawing alone.
 *
 * The request is the one `ArtworkImage` makes ([fitsBox], [transparent]: see [AntresolImageLoader]), so both share their
 * copies. [crop] fills the box, else the picture is drawn whole in the middle of it. [alpha] is read when drawing.
 * [onShown] and [onFailed] tell when a picture is drawn first and when it did not come.
 */
fun Modifier.tileImage(
    url: String?,
    shape: Shape,
    fitsBox: Boolean = true,
    transparent: Boolean = false,
    crop: Boolean = true,
    alpha: () -> Float = Opaque,
    onShown: () -> Unit = Nothing,
    onFailed: () -> Unit = Nothing,
): Modifier = if (url == null) this else this then TileImageElement(url, shape, fitsBox, transparent, crop, alpha, onShown, onFailed)

private val Opaque: () -> Float = { 1f }
private val Nothing: () -> Unit = {}

private data class TileImageElement(
    val url: String,
    val shape: Shape,
    val fitsBox: Boolean,
    val transparent: Boolean,
    val crop: Boolean,
    val alpha: () -> Float,
    val onShown: () -> Unit,
    val onFailed: () -> Unit,
) : ModifierNodeElement<TileImageNode>() {
    override fun create() = TileImageNode(this)
    override fun update(node: TileImageNode) = node.update(this)
    override fun InspectorInfo.inspectableProperties() {
        name = "tileImage"
        properties["url"] = url
    }
}

/** Where a tile's picture is in the memory cache: the loader alone knows the key (it asks for the server's smaller copy). */
private data class TileKey(val url: String, val size: IntSize, val fitsBox: Boolean, val transparent: Boolean, val crop: Boolean)

private val keys = LruCache<TileKey, MemoryCache.Key>(1000)

/** As long as Coil's own crossfade. */
private const val FADE_MS = 100

private class TileImageNode(private var element: TileImageElement) :
    Modifier.Node(), DrawModifierNode, LayoutAwareModifierNode, CompositionLocalConsumerModifierNode {
    private var size = IntSize.Zero
    private var loading: Job? = null
    private var picture: PictureBrush? by mutableStateOf(null)
    private var shown by mutableFloatStateOf(1f)

    fun update(new: TileImageElement) {
        val old = element
        element = new
        if (old.url != new.url || old.fitsBox != new.fitsBox || old.transparent != new.transparent || old.crop != new.crop) {
            picture = null
            load()
        }
        invalidateDraw()
    }

    override fun onRemeasured(size: IntSize) {
        if (size == this.size) return
        this.size = size
        load()
    }

    // A list keeps a tile that left the screen for another title: [update] sees to a new picture, the same one stays.
    override fun onAttach() {
        if (picture == null) load()
    }

    override fun onDetach() {
        loading?.cancel()
    }

    private fun load() {
        loading?.cancel()
        if (size.width <= 0 || size.height <= 0) return
        val now = element
        val key = TileKey(now.url, size, now.fitsBox, now.transparent, now.crop)
        val context = currentValueOf(LocalContext)
        val loader = context.imageLoader
        keys[key]?.let { loader.memoryCache?.get(it) }?.let {
            shown = 1f
            picture = PictureBrush(it.bitmap, now.crop)
            now.onShown()
            return
        }
        loading = coroutineScope.launch {
            val request = ImageRequest.Builder(context)
                .data(now.url)
                .size(size.width, size.height)
                .scale(if (now.crop) Scale.FILL else Scale.FIT)
                .precision(Precision.INEXACT)
                .interceptorDispatcher(Dispatchers.Default)
                .setParameter(AntresolImageLoader.FITS_BOX, now.fitsBox, memoryCacheKey = null)
                .setParameter(AntresolImageLoader.TRANSPARENT, now.transparent, memoryCacheKey = null)
                .build()
            when (val result = loader.execute(request)) {
                is SuccessResult -> {
                    result.memoryCacheKey?.let { keys.put(key, it) }
                    // Nothing to fade from while an older size of the same picture is shown.
                    val fades = picture == null && loader.defaults.transitionFactory !== coil.transition.Transition.Factory.NONE
                    shown = if (fades) 0f else 1f
                    picture = PictureBrush(result.drawable.toBitmap(), now.crop)
                    if (fades) animate(0f, 1f, animationSpec = tween(FADE_MS, easing = LinearEasing)) { value, _ -> shown = value }
                    now.onShown()
                }
                is ErrorResult -> now.onFailed()
            }
        }
    }

    override fun ContentDrawScope.draw() {
        picture?.let { drawPicture(it) }
        drawContent()
    }

    private fun DrawScope.drawPicture(picture: PictureBrush) {
        val alpha = shown * element.alpha()
        if (element.crop) {
            when (val outline = element.shape.createOutline(size, layoutDirection, this)) {
                is Outline.Rounded -> drawRoundRect(picture, cornerRadius = outline.roundRect.topLeftCornerRadius, alpha = alpha)
                else -> drawRoundRect(picture, cornerRadius = CornerRadius.Zero, alpha = alpha)
            }
        } else {
            drawRect(picture, topLeft = picture.topLeft(size), size = picture.whole(size), alpha = alpha)
        }
    }
}

/** [bitmap] scaled to the box: over all of it ([crop]) or whole, in the middle. */
private class PictureBrush(private val bitmap: android.graphics.Bitmap, private val crop: Boolean) : ShaderBrush() {
    private fun scale(box: Size): Float {
        val x = box.width / bitmap.width
        val y = box.height / bitmap.height
        return if (crop) max(x, y) else min(x, y)
    }

    fun whole(box: Size) = scale(box).let { Size(bitmap.width * it, bitmap.height * it) }

    fun topLeft(box: Size) = whole(box).let { androidx.compose.ui.geometry.Offset((box.width - it.width) / 2, (box.height - it.height) / 2) }

    /** [size] is the box's, also for a picture drawn whole: a brush gets the size of the drawing scope. */
    override fun createShader(size: Size): Shader = BitmapShader(bitmap, TileMode.Clamp.toAndroidTileMode(), TileMode.Clamp.toAndroidTileMode()).apply {
        val at = topLeft(size)
        setLocalMatrix(Matrix().apply { setScale(scale(size), scale(size)); postTranslate(at.x, at.y) })
    }
}
