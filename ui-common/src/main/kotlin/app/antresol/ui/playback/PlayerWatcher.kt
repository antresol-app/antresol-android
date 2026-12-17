package app.antresol.ui.playback

/**
 * What the viewer does in a [VideoPlayerViewModel], told to a watch-together session so it can share it: the buttons, the
 * seek bar, the skips, the notification's and the picture-in-picture window's controls, a headset's. What the player does
 * by itself (it loads a stream, the app goes to the background, the session's own commands) is not told.
 */
interface PlayerWatcher {
    /** The viewer started or paused the video. */
    fun onPlayWhenReady(play: Boolean)

    /** The viewer moved to [toMs] on the whole file. */
    fun onSeek(toMs: Long)

    /**
     * The viewer went on to another title (the next episode, or its countdown ended): [itemId]. True when the session takes
     * it from here: the player stays where it is until the session sends it there (once the server took the move: a profile
     * of the session who may not watch that title makes it refuse, and then nobody moves).
     */
    fun onNextItem(itemId: Long): Boolean
}
