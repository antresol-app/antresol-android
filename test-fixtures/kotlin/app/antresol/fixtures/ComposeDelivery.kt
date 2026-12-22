package app.antresol.fixtures

import androidx.compose.ui.platform.AndroidUiDispatcher
import kotlinx.coroutines.CoroutineDispatcher
import kotlin.coroutines.ContinuationInterceptor
import kotlin.coroutines.EmptyCoroutineContext

/**
 * Gets the Compose runtime of this JVM going again after a test that ended with its work still in the main looper's queue.
 *
 * Compose keeps one dispatcher per process and posts to the main looper only when nothing is posted yet
 * (`scheduledTrampolineDispatch`, `scheduledFrameDispatch`); the delivery of state writes to the UI runs on it. Robolectric
 * empties the looper between tests, and a message that was dropped there leaves those flags set for good: a state write from a
 * server's late answer at the end of one test is enough. Every later UI test in the JVM that needs a state write delivered then
 * waits for idle until it times out after a minute (`AppNotIdleException`), and the others pass. An app's looper is never
 * emptied, so this is a matter of the tests alone.
 *
 * Called before each test by the test application of the module (Robolectric takes `Test<Application>` by its name). It reads
 * private fields of Compose: an upgrade that renames them fails every test here, by name, instead of bringing the hang back.
 */
fun restartComposeDelivery() {
    val dispatcher = AndroidUiDispatcher.Main[ContinuationInterceptor] as CoroutineDispatcher
    val type = AndroidUiDispatcher::class.java
    val lock = type.getDeclaredField("lock").apply { isAccessible = true }.get(dispatcher)!!
    synchronized(lock) {
        for (flag in listOf("scheduledTrampolineDispatch", "scheduledFrameDispatch")) {
            type.getDeclaredField(flag).apply { isAccessible = true }.setBoolean(dispatcher, false)
        }
    }
    // Posts anew; what the last test left in the dispatcher's own queue runs with it.
    dispatcher.dispatch(EmptyCoroutineContext, Runnable { })
}
