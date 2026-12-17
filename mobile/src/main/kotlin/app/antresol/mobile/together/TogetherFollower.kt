package app.antresol.mobile.together

import android.app.Activity
import android.app.Application
import android.os.Bundle
import app.antresol.core.events.EventStream
import app.antresol.core.events.Reconnect
import app.antresol.core.session.AuthState
import app.antresol.core.session.SessionManager
import app.antresol.core.together.TogetherApi
import app.antresol.core.together.togetherApi
import app.antresol.ui.together.TogetherInvites
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/**
 * Keeps [invites] up to date while the app is on screen: a signed-in profile on a server that has the voice service asks
 * for the invitations that stand and hears the server's events on a stream of its own token. The stream is closed when no
 * screen of the app is visible (nothing is lost: every connection asks again) and when the profile changes.
 */
class TogetherFollower(
    private val session: SessionManager,
    private val scope: CoroutineScope,
    val invites: TogetherInvites,
) {
    private var started = 0
    private var job: Job? = null

    /** Counts the app's visible activities: the first one starts following, the last one to go stops it. */
    fun attach(application: Application) {
        application.registerActivityLifecycleCallbacks(object : Application.ActivityLifecycleCallbacks {
            override fun onActivityStarted(activity: Activity) {
                if (started++ == 0) job = scope.launch { follow() }
            }

            override fun onActivityStopped(activity: Activity) {
                if (--started == 0) {
                    job?.cancel()
                    job = null
                }
            }

            override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) = Unit
            override fun onActivityResumed(activity: Activity) = Unit
            override fun onActivityPaused(activity: Activity) = Unit
            override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) = Unit
            override fun onActivityDestroyed(activity: Activity) = Unit
        })
    }

    private suspend fun follow() {
        session.state
            .map { state -> (state as? AuthState.SignedIn)?.session?.let { it.token to it.userId } }
            .distinctUntilChanged()
            .collectLatest { who ->
                val client = session.client
                if (who == null || client == null) {
                    invites.setApi(null, null)
                    return@collectLatest
                }
                val api = client.togetherApi()
                // A server without the voice service has nothing to follow: no stream is kept for it, nothing is asked, no
                // banner is held. The answer is asked again while the app stays on screen only if it could not come (offline).
                if (!awaitAvailable(api, RETRY_CONFIG_MS)) {
                    invites.setApi(null, null)
                    return@collectLatest
                }
                invites.setApi(api, who.first, who.second)
                coroutineScope {
                    launch { invites.check() }
                    // Streams that ended on a 401 since the last connection: the session decides about the profile; one that
                    // stays gets a new stream after the stream's usual wait (1, 2, 4 … 60 s).
                    val refused = AtomicInteger(0)
                    while (true) {
                        // Comes from the stream's own thread: the check runs on the main one, and the stream reads on.
                        EventStream.start(client, onConnected = {
                            refused.set(0)
                            launch { invites.check() }
                        }).collect(invites::onEvent)
                        delay(Reconnect.delay(refused.getAndIncrement(), null))
                    }
                }
            }
    }

    private companion object {
        const val RETRY_CONFIG_MS = 30_000L
    }
}

/**
 * Whether the server has the voice service ([TogetherApi.config]): a clear answer (a server without the feature says no, an older
 * one has no route) is final; a call that could not be made (offline, a failing server) is asked again after [retryMs].
 */
internal suspend fun awaitAvailable(api: TogetherApi, retryMs: Long): Boolean {
    while (true) {
        try {
            return api.config().available
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            delay(retryMs)
        }
    }
}
