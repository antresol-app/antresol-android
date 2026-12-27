package app.antresol.tv.ui.components

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import app.antresol.core.ways.WayInstead
import app.antresol.ui.components.AntresolIcons
import app.antresol.ui.ways.OfferTexts
import app.antresol.ui.ways.rememberInsteadMain

/**
 * «Play online» beside a slow start: a quiet pill, the main one when there is still no picture, and then focused (with
 * [takesFocus]) unless the viewer has moved the focus since it came ([moves]: the arrow presses counted so far). [onGone]
 * runs when it leaves with the focus on it.
 */
@Composable
fun InsteadButton(
    instead: WayInstead,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    takesFocus: Boolean = true,
    moves: () -> Int = { 0 },
    onGone: () -> Unit = {},
) {
    val main = rememberInsteadMain(instead.since)
    val focus = remember { FocusRequester() }
    val movesAtStart = remember(instead.since) { moves() }
    var focused by remember { mutableStateOf(false) }
    val gone by rememberUpdatedState(onGone)
    DisposableEffect(Unit) { onDispose { if (focused) gone() } }
    LaunchedEffect(main) { if (main && takesFocus && moves() == movesAtStart) focus.tryRequestFocus() }
    PillButton(
        text = OfferTexts.playOnline(LocalContext.current.resources, instead.offer),
        onClick = onClick,
        icon = AntresolIcons.Play,
        style = if (main) PillStyle.Primary else PillStyle.Glass,
        modifier = modifier
            .focusRequester(focus)
            .onFocusChanged { focused = it.isFocused }
            .testTag(if (main) "play-instead-main" else "play-instead"),
    )
}
