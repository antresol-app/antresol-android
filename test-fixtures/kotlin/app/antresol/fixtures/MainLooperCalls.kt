package app.antresol.fixtures

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import org.robolectric.shadows.ShadowLooper

/**
 * Calls a suspending function of the app from a Robolectric test body and returns its result, with the main looper running
 * while it waits.
 *
 * A test body runs on the app's main thread, so a `runBlocking` there stops the main looper until it returns. An app coroutine
 * started on `Dispatchers.Main` (an activity's `lifecycleScope`, the application's scope) can then go on only after the looper
 * is free again, and when it holds what the blocked call waits for (the `SessionManager`'s mutex, kept across a DataStore
 * write that resumes on the main thread), neither ever goes on: the test never returns, no timeout, no line in the log (CI
 * sat on `:tv:testDebugUnitTest` for the six hours of the job's limit). Here the call is a coroutine on the main dispatcher
 * itself, and the thread waits by running the looper, as the UI tests' own `waitUntil` loops do.
 *
 * Use it for every call into a session that an activity or the root composable is using at the same time; a `runBlocking`
 * is fine before any UI exists (in a `@Before`) and for objects no main-thread coroutine uses.
 *
 * @param timeoutMs how long the call may take (real time) before the test fails, instead of waiting for ever.
 */
fun <T> runOnMainLooper(timeoutMs: Long = 30_000, block: suspend () -> T): T {
    val scope = CoroutineScope(Dispatchers.Main.immediate)
    val call = scope.async { block() }
    val deadline = System.nanoTime() + timeoutMs * 1_000_000
    while (!call.isCompleted) {
        ShadowLooper.idleMainLooper()
        if (call.isCompleted) break
        if (System.nanoTime() > deadline) {
            scope.cancel()
            throw AssertionError("the call did not finish within $timeoutMs ms with the main looper running")
        }
        Thread.sleep(2)
    }
    // Completed: awaiting it returns at once (or throws what the call threw).
    return runBlocking { call.await() }
}
