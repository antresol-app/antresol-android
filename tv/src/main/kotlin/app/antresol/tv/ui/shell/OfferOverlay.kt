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
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.unit.dp
import app.antresol.core.model.Offer
import app.antresol.tv.ui.components.OfferBanner
import app.antresol.tv.ui.components.ScreenPaddingH
import app.antresol.tv.ui.player.LocalFocusHeldOverPlayer

/**
 * The shell with «Продолжить на TV»'s banner over [content] (a box: its children align in it). The banner never takes the
 * focus by itself: it appears at the top and says «▲ Смотреть», and the focus stays where it was, so an OK meant for the
 * page never lands on «Смотреть».
 *
 * - Over the video player ([overPlayer]) Up (taken here, before the player, which would show its controls) brings its
 *   buttons with «Смотреть» focused. The player takes no focus meanwhile and takes it back when they go
 *   ([LocalFocusHeldOverPlayer]).
 * - Elsewhere an Up that has nowhere to go (from the nav, or from the top of a page without it) brings them.
 * - Under other full-screen media ([waits]: a live channel, a trailer, a comic) it waits.
 * - Back on the buttons is «Не сейчас» (the offer is declined). The focus leaving the banner (Down) puts it back to its hint.
 * - While «Смотреть» waits for the server ([busy]: a spinner in its place) the buttons stay, and Back, wherever the focus
 *   is, gives the wait up ([onAbandon]: the banner closes as «Не сейчас», nothing plays). It never reaches the page or
 *   the player, which would go away and then be pulled to the video.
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
    /** «Смотреть» is waiting for the server. */
    busy: Boolean = false,
    /** Back while [busy]. */
    onAbandon: () -> Unit = {},
    /** Off the player: what is above the banner (the nav). */
    topInset: Dp = 0.dp,
    onFocusedChange: (Boolean) -> Unit = {},
    content: @Composable BoxScope.() -> Unit,
) {
    // Another offer, or the player opened or closed: the hint again. Kept with the state itself, not reset by an effect
    // afterwards (an effect that runs late would undo an Up pressed meanwhile).
    var armed by remember(offer?.id, overPlayer) { mutableStateOf(false) }
    // The Up that brought the buttons is still held.
    var arming by remember { mutableStateOf(false) }
    val shown = offer != null && !waits
    val buttons = shown && (armed || busy)
    var focused by remember { mutableStateOf(false) }
    val focusedChange by rememberUpdatedState(onFocusedChange)
    val notNow by rememberUpdatedState(onNotNow)
    val abandon by rememberUpdatedState(onAbandon)
    val focusManager = LocalFocusManager.current
    LaunchedEffect(buttons) {
        if (!buttons && focused) {
            focused = false
            focusedChange(false)
        }
    }
    CompositionLocalProvider(LocalFocusHeldOverPlayer provides (overPlayer && shown && armed)) {
        Box(
            modifier
                .onPreviewKeyEvent { event ->
                    when {
                        // The wait for the server: Back is the banner's wherever the focus is (the press and its release).
                        event.key == Key.Back && shown && busy -> {
                            if (event.type == KeyEventType.KeyUp) abandon()
                            true
                        }
                        event.key != Key.DirectionUp || !shown -> false
                        // The rest of the press that brought the buttons (its release, repeats) is the banner's too.
                        arming -> {
                            if (event.type == KeyEventType.KeyUp) arming = false
                            true
                        }
                        overPlayer && !armed && event.type == KeyEventType.KeyDown -> {
                            armed = true
                            arming = true
                            true
                        }
                        else -> false
                    }
                }
                // Off the player: an Up the page and the nav did not take moves the focus as usual; with nowhere to go,
                // it reaches the banner.
                .onKeyEvent { event ->
                    if (event.key != Key.DirectionUp || event.type != KeyEventType.KeyDown || !shown || overPlayer || armed) {
                        return@onKeyEvent false
                    }
                    if (!focusManager.moveFocus(FocusDirection.Up)) {
                        armed = true
                        arming = true
                    }
                    true
                },
        ) {
            content()
            if (offer != null && shown) {
                OfferBanner(
                    offer = offer,
                    photoUrl = photoUrl,
                    showsButtons = buttons,
                    busy = busy,
                    onWatch = onWatch,
                    onNotNow = onNotNow,
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .padding(top = if (overPlayer) 32.dp else topInset + 8.dp, start = ScreenPaddingH, end = ScreenPaddingH)
                        .onFocusChanged { state ->
                            if (state.hasFocus && !focused) {
                                focused = true
                                focusedChange(true)
                            } else if (!state.hasFocus && focused) {
                                armed = false
                            }
                        }
                        // Back on the buttons is «Не сейчас»: never swallowed.
                        .onPreviewKeyEvent { event ->
                            if (event.key != Key.Back || !buttons) return@onPreviewKeyEvent false
                            if (event.type == KeyEventType.KeyUp) notNow()
                            true
                        },
                )
            }
        }
    }
}
