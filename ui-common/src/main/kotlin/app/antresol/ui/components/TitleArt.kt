package app.antresol.ui.components

import android.graphics.drawable.Drawable
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.Dp
import app.antresol.ui.image.AntresolImageLoader
import app.antresol.ui.theme.AntresolMotion
import coil.compose.AsyncImagePainter
import coil.compose.rememberAsyncImagePainter
import coil.request.ImageRequest
import coil.size.Scale

/**
 * The box a title's logo fits: at most [maxWidth] wide and [maxHeight] tall, the logo scaled (up or down) to the
 * largest size of its own shape inside it. Each app owns its sizes (`TitleLogoSizes`) and passes them in.
 */
@Immutable
data class TitleLogoBox(val maxWidth: Dp, val maxHeight: Dp)

/** Test tags of [TitleArt]. */
object TitleArtTags {
    /** The logo, once it is drawn (its content description is the title). */
    const val LOGO = "title-logo"
}

/**
 * A title as its logo image when it has one, else as text. [logoUrl] is the resolved `logo` of a card or an item
 * (`MediaUrls.image(logo)`), null or empty for none (the server sends one only when its text is in the viewer's
 * language or it has none): the title is then drawn by [fallback] alone, exactly as a page without logos does.
 *
 * With a logo the title stays [fallback] (the page's own text, with its own style and limits) until the logo has
 * loaded, and again if it cannot load: there is never an empty gap. The logo then fits [box] (`ContentScale.Fit`
 * on its own shape, no background: it is a transparent PNG asked for as the original, never as the server's smaller
 * JPEG copy), and the text fades into it while the place eases to the logo's size. A logo seen before takes its
 * place at once on a later visit (a hero page coming back into view), so nothing flashes or jumps.
 */
@Composable
fun TitleArt(
    title: String,
    logoUrl: String?,
    box: TitleLogoBox,
    fallback: @Composable () -> Unit,
) {
    if (logoUrl.isNullOrEmpty()) {
        fallback()
        return
    }
    val context = LocalContext.current
    val density = LocalDensity.current
    // The whole box is the size asked for (the logo is decoded at most that big); the layout never depends on it.
    val request = remember(logoUrl, context, density, box) {
        ImageRequest.Builder(context)
            .data(logoUrl)
            .size(with(density) { box.maxWidth.roundToPx() }, with(density) { box.maxHeight.roundToPx() })
            .scale(Scale.FIT)
            // The text fades into the logo (below), the logo does not also fade in from nothing.
            .crossfade(false)
            .setParameter(AntresolImageLoader.TRANSPARENT, true, memoryCacheKey = null)
            .build()
    }
    val painter = rememberAsyncImagePainter(model = request, contentScale = ContentScale.Fit)
    val aspect: Float? = when (val state = painter.state) {
        is AsyncImagePainter.State.Success -> state.result.drawable.aspect()
        // A load that failed: the title as text, whatever was seen before.
        is AsyncImagePainter.State.Error -> null
        else -> LogoAspects[logoUrl]
    }
    SideEffect { if (aspect != null) LogoAspects[logoUrl] = aspect }
    AnimatedContent(
        targetState = aspect,
        transitionSpec = {
            fadeIn(tween(AntresolMotion.MEDIUM_MS)) togetherWith fadeOut(tween(AntresolMotion.MEDIUM_MS)) using SizeTransform(clip = false)
        },
        label = "title-art",
    ) { shown ->
        if (shown == null) {
            fallback()
        } else {
            Image(
                painter = painter,
                contentDescription = title,
                contentScale = ContentScale.Fit,
                modifier = Modifier
                    .sizeIn(maxWidth = box.maxWidth, maxHeight = box.maxHeight)
                    .aspectRatio(shown)
                    .testTag(TitleArtTags.LOGO),
            )
        }
    }
}

/** The shape (width over height) of a loaded logo, null when the picture has none to speak of. */
private fun Drawable.aspect(): Float? =
    if (intrinsicWidth > 0 && intrinsicHeight > 0) intrinsicWidth.toFloat() / intrinsicHeight else null

/**
 * The shapes of the logos shown lately, by URL: a logo that was on screen is laid out in its own size from the first
 * frame of the next visit, though its picture still comes from the cache a frame later. Main thread only (composition).
 */
private object LogoAspects {
    private const val KEPT = 64
    private val shapes = object : LinkedHashMap<String, Float>(KEPT, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Float>?) = size > KEPT
    }

    operator fun get(url: String): Float? = shapes[url]

    operator fun set(url: String, aspect: Float) {
        shapes[url] = aspect
    }
}
