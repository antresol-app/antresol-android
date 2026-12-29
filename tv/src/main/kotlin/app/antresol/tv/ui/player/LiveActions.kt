package app.antresol.tv.ui.player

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
