package app.antresol.tv.ui.components

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.withFrameNanos
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.launch

/**
 * Up and Down of a long list, at most one move a frame. The first press after a frame moves at once; presses that come
 * before the next frame add up and move together on it, so on a slow TV a held key skips rows instead of making the main
 * thread lay the list out twice for one picture. None is lost, except where the list asks for it ([step]'s `atMostOne`).
 */
class HeldSteps internal constructor(private val scope: CoroutineScope, private val move: (Int) -> Unit) {
    private var waiting = 0
    private var moved = false

    /** With [atMostOne] a step is dropped while another waits: for lists whose rows are too heavy to pass many in a frame. */
    fun step(delta: Int, atMostOne: Boolean = false) {
        if (atMostOne && waiting != 0) return
        waiting += delta
        if (moved) return
        moved = true
        flush()
        scope.launch(start = CoroutineStart.UNDISPATCHED) {
            try {
                do {
                    withFrameNanos { }
                    val more = waiting != 0
                    flush()
                } while (more)
            } finally {
                moved = false
            }
        }
    }

    /** Makes the moves still waiting now: another key acts on the row they lead to. */
    fun flush() {
        val delta = waiting
        waiting = 0
        if (delta != 0) move(delta)
    }
}

/** [move] is asked for the rows to go, down positive. */
@Composable
fun rememberHeldSteps(move: (Int) -> Unit): HeldSteps {
    val scope = rememberCoroutineScope()
    val current by rememberUpdatedState(move)
    return remember(scope) { HeldSteps(scope) { current(it) } }
}
