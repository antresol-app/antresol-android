package app.antresol.tv.ui.components

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner

/**
 * Remembers which element of a screen had focus (by a stable string key) so that focus comes back
 * to it after navigating away and back. Survives the back stack through [rememberSaveable].
 */
@Stable
class FocusMemory(initialKey: String?) {
    var focusedKey: String? by mutableStateOf(initialKey)
        private set

    /** Drops a place the viewer never chose: the system rested focus on it while the page had no button yet. */
    fun forget() {
        focusedKey = null
    }

    /** Kept while the element is on screen: only [focusedKey] has to outlive it. */
    internal val requesters = FocusRequesters<String>()

    fun requester(key: String): FocusRequester = requesters[key]

    /**
     * The page is on its way out: the memory keeps what it was left with. A panel that goes away with the click that
     * navigates has Android hand its focus to the page's first button, which is not where the viewer was.
     */
    var leaving = false

    fun onFocused(key: String) {
        if (!leaving) focusedKey = key
    }

    /** Makes [key] the element to come back to when nothing was focused on this screen yet. */
    fun prefer(key: String) {
        if (focusedKey == null) focusedKey = key
    }

    /**
     * Focuses the remembered element, or [fallbackKey] when there is none or it is gone. [allowed]
     * is asked before every attempt (a page that started leaving must not take focus).
     */
    suspend fun restore(fallbackKey: String, allowed: () -> Boolean = { true }): Boolean {
        val key = focusedKey
        if (key != null && key != fallbackKey && requesters.tryRequestFocus(key, allowed = allowed)) return true
        return requesters.tryRequestFocus(fallbackKey, allowed = allowed)
    }

    /**
     * Focuses [key] itself, the element that opened what has just closed, unless the page is [leaving]. With the panel
     * gone and nothing focused, Android hands the window's focus to the first button, which would then be the remembered
     * one: [restore] would go back to it, and a row asked to take focus would send it on to another card (its focus
     * restorer reads the memory). So [key] is remembered again right before each request. Falls back to [fallbackKey]
     * when [key] is gone.
     */
    suspend fun giveBack(key: String, fallbackKey: String): Boolean =
        requesters.tryRequestFocus(key, allowed = { remember(key) }) || requesters.tryRequestFocus(fallbackKey, allowed = { remember(fallbackKey) })

    /**
     * [giveBack] at once, for an element that is on screen under what is about to close. Had the panel gone first, the
     * first button would get the focus for a moment, and the page would go on scrolling towards it.
     */
    fun giveBackNow(key: String) {
        if (remember(key)) requesters.requestFocus(key)
    }

    private fun remember(key: String): Boolean {
        if (leaving) return false
        focusedKey = key
        return true
    }

    /** Focuses the remembered element right now, if there is one and it is composed. */
    fun focusRemembered(): Boolean {
        val key = focusedKey ?: return false
        return requesters.requestFocus(key)
    }

    companion object {
        val Saver: Saver<FocusMemory, String> = Saver(
            save = { it.focusedKey ?: "" },
            restore = { FocusMemory(it.ifEmpty { null }) },
        )
    }
}

/**
 * The focus memories of the page being composed. The shell provides one set per page and, when
 * the user enters the page from the navigation, focuses the element the page remembers.
 */
val LocalFocusMemories = staticCompositionLocalOf<MutableSet<FocusMemory>?> { null }

@Composable
fun rememberFocusMemory(): FocusMemory {
    val memory = rememberSaveable(saver = FocusMemory.Saver) { FocusMemory(null) }
    val pageMemories = LocalFocusMemories.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    // The entry a page navigates away from is paused at once, before anything of it is taken down.
    DisposableEffect(memory, lifecycle) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_PAUSE -> memory.leaving = true
                Lifecycle.Event.ON_RESUME -> memory.leaving = false
                else -> Unit
            }
        }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
    }
    DisposableEffect(memory, pageMemories) {
        pageMemories?.add(memory)
        onDispose { pageMemories?.remove(memory) }
    }
    return memory
}

/** Registers this focusable under [key] in [memory]. Put it before the focusable modifier. */
fun Modifier.remembersFocus(memory: FocusMemory, key: String): Modifier =
    focusRequester(memory.requesters, key).onFocusChanged { if (it.isFocused) memory.onFocused(key) }

/** Like [remembersFocus] for a focus group (sort pills): remembered while any child has focus. */
fun Modifier.remembersGroupFocus(memory: FocusMemory, key: String): Modifier =
    focusRequester(memory.requesters, key).onFocusChanged { if (it.hasFocus) memory.onFocused(key) }
