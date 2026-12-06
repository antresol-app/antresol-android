package app.antresol.tv.ui.shell

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.unit.dp
import app.antresol.core.model.Offer
import app.antresol.tv.ui.components.OfferBanner
import app.antresol.tv.ui.player.LocalFocusHeldOverPlayer

/**
 * The shell with «Продолжить на TV»'s banner over [content] (a box: its children align in it).
 *
 * - Over the video player ([overPlayer]) the banner takes no focus: the video plays on and keeps the remote, the banner
 *   says «▲ Смотреть». Up (taken here, before the player, which would show its controls) brings its buttons with
 *   «Смотреть» focused; Back on them gives the remote back to the video and the banner stays. The player takes no focus
 *   meanwhile and takes it back when the buttons go ([LocalFocusHeldOverPlayer]).
 * - Under other full-screen media ([waits]: a live channel, a trailer, a comic) it waits.
 * - Elsewhere its buttons are there at once, «Смотреть» focused; Back there changes nothing (it waits for an answer).
 *
 * [onFocusedChange] says when the banner got the focus and when its buttons went (the page takes the focus back).
 */
@Composable
internal fun OfferOverlay(
    offer: Offer?,
    overPlayer: Boolean,
    waits: Boolean,
    photoUrl: String?,
    onWatch: () -> Unit,
    onNotNow: () -> Unit,
    modifier: Modifier = Modifier,
    onFocusedChange: (Boolean) -> Unit = {},
    content: @Composable BoxScope.() -> Unit,
) {
    var armed by remember { mutableStateOf(false) }
    // The Up that brought the buttons is still held.
    var arming by remember { mutableStateOf(false) }
    LaunchedEffect(offer?.id, overPlayer) { armed = false }
    val shown = offer != null && !waits
    val buttons = shown && (!overPlayer || armed)
    var focused by remember { mutableStateOf(false) }
    val focusedChange by rememberUpdatedState(onFocusedChange)
    LaunchedEffect(buttons) {
        if (!buttons && focused) {
            focused = false
            focusedChange(false)
        }
    }
    CompositionLocalProvider(LocalFocusHeldOverPlayer provides (overPlayer && buttons)) {
        Box(
            modifier.onPreviewKeyEvent { event ->
                when {
                    event.key != Key.DirectionUp || !shown || !overPlayer -> false
                    !armed && event.type == KeyEventType.KeyDown -> {
                        armed = true
                        arming = true
                        true
                    }
                    // The rest of that press (its release, repeats) is the banner's too, never the player's.
                    arming -> {
                        if (event.type == KeyEventType.KeyUp) arming = false
                        true
                    }
                    else -> false
                }
            },
        ) {
            content()
            if (offer != null && shown) {
                OfferBanner(
                    offer = offer,
                    photoUrl = photoUrl,
                    showsButtons = buttons,
                    onWatch = onWatch,
                    onNotNow = onNotNow,
                    modifier = Modifier
                        .align(if (overPlayer) Alignment.TopCenter else Alignment.BottomCenter)
                        .padding(horizontal = 48.dp, vertical = 32.dp)
                        .onFocusChanged { state ->
                            if (state.hasFocus && !focused) {
                                focused = true
                                focusedChange(true)
                            }
                        }
                        .onPreviewKeyEvent { event ->
                            if (event.key != Key.Back || !buttons) return@onPreviewKeyEvent false
                            if (event.type == KeyEventType.KeyUp && overPlayer) armed = false
                            true
                        },
                )
            }
        }
    }
}
