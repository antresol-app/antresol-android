package app.antresol.tv.ui.player

import androidx.compose.runtime.Composable
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember

/** A button of the live player's banner, in the order they stand in. */
internal enum class LiveAction { PlayPause, GoLive, Favorite, Previous, Audio, Subtitles, Quality, Channels }

/**
 * Where [chosen] stands among the buttons there are now. They come and go while the banner is up (a channel falls behind the
 * live edge, its audio tracks are found), and the choice stays on its button; when that very button is gone, it goes to the
 * one before it.
 */
internal fun List<LiveAction>.placeOf(chosen: LiveAction): Int =
    indexOf(chosen).takeIf { it >= 0 } ?: indexOfLast { it < chosen }.coerceAtLeast(0)

/** The button [step] places from [chosen] (Left, Right), stopping at the ends. */
internal fun List<LiveAction>.stepFrom(chosen: LiveAction, step: Int): LiveAction =
    this[(placeOf(chosen) + step).coerceIn(indices)]

/**
 * The button chosen among [actions]. When it is gone, the one highlighted in its place is the choice from then on: the first
 * one coming back (the channel falls behind the live edge again) does not take the highlight.
 */
@Composable
internal fun rememberChosenAction(actions: List<LiveAction>): MutableState<LiveAction> {
    val chosen = remember { mutableStateOf(LiveAction.PlayPause) }
    SideEffect { chosen.value = actions[actions.placeOf(chosen.value)] }
    return chosen
}
