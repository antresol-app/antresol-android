package app.antresol.core.api

import kotlin.coroutines.AbstractCoroutineContextElement
import kotlin.coroutines.CoroutineContext

/**
 * In a coroutine with this element ([AntresolClient.cached]) a call is answered from the cache only and never reaches
 * the network: a call that is not kept throws [NotCachedException], a write too.
 */
internal class CacheOnly : AbstractCoroutineContextElement(Key) {
    // A separate key: an object that is its own key passes itself to its constructor while it is still null.
    companion object Key : CoroutineContext.Key<CacheOnly>
}

/** The answer a call asks for is not in the cache (see [AntresolClient.cached]). */
class NotCachedException : java.io.IOException("Not in the cache")
