package app.antresol.core.session

import app.antresol.core.api.AntresolClient
import app.antresol.core.api.ApiException
import app.antresol.core.api.HostKind
import app.antresol.core.api.MediaUrls
import app.antresol.core.cache.JsonCache
import app.antresol.core.model.DeviceInfo
import app.antresol.core.model.Health
import app.antresol.core.model.Me
import app.antresol.core.model.HistoryRef
import app.antresol.core.model.Profile
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import java.io.IOException
import java.net.UnknownHostException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

/** Where the app is in the connect → pick profile → signed in flow. */
sealed interface AuthState {
    /** Reading the stored session on launch. */
    data object Starting : AuthState

    /** No server configured yet: show the server address screen. */
    data object NoServer : AuthState

    /**
     * Connected to a server, no profile signed in: show the profile picker.
     *
     * [switchingFrom] is set when «Switch Profile» opened the picker over a live session: that
     * session stays signed in (stored, its token on the client) until another profile signs in, and
     * [SessionManager.cancelSwitch] (Back, or picking it again) returns to it.
     */
    data class ChooseProfile(
        val serverUrl: String,
        val serverId: String,
        val notice: AuthNotice? = null,
        val switchingFrom: SignedIn? = null,
    ) : AuthState

    /** Signed in. [user] is null until `/api/me` answered (offline launch keeps the stored session). */
    data class SignedIn(val session: StoredSession, val user: Me?) : AuthState
}

/** Why the app went back to the profile picker on its own. */
enum class AuthNotice { SessionExpired }

/** A server address that answered `/api/health` as Antresol and is set up ([SessionManager.check]). */
data class CheckedServer(val baseUrl: String, val health: Health)

/** The address was valid and reachable, but the server has no admin yet (finish setup in a browser). */
class ServerNeedsSetupException : IOException("The server is not set up yet")

/** Something answered at the address, but not with Antresol's `/api/health`. */
class NotAntresolServerException(cause: Throwable? = null) : IOException("Not an Antresol server", cause)

/** How long the `https://` try of a bare public host may take before the plain `http://` address is used. */
private const val HTTPS_PROBE_SECONDS = 8L

/**
 * Owns the [AntresolClient] and the sign-in state shared by the TV and phone apps.
 *
 * - [restore] on launch: re-uses the stored token (validated with `/api/me`), else the profile picker.
 * - [connect] validates a server address with `/api/health` (and `/api/setup`).
 * - [signIn] / [resume] exchange a profile for a device token, persisted through [store].
 * - A 401 on an authenticated call only asks `/api/me` with that token; the session ends (token
 *   dropped, back to [AuthState.ChooseProfile]) only when `/api/me` answers 401 too.
 *
 * [deviceInfo] builds the `device` block for a device id (name such as "Android TV (Model)").
 *
 * [tv]: the TV app, which follows the server's «Вход на ТВ» ([TvSignInMode]): [gate] says when a switch needs a
 * confirmation, and the TV remembers per server whether its last active profile was a kid's and which mode the server
 * named last ([SessionState.lastKid], [SessionState.lastMode]). The phone passes false: a password profile is asked
 * at every switch into it, and its token is revoked when the phone leaves it, as before.
 *
 * [dataSaver]: whether «Экономия трафика» is on for this device, read by the client at every request that carries a
 * video quality ([AntresolClient.dataSaverOn]).
 *
 * [cache]: the main screens' answers, kept per profile on a server ([cacheOwner]): the client keeps an answer for the
 * profile whose token asked it. A profile signed out or forgotten on this device (its token revoked or expired) loses
 * its answers; a profile switched away from keeps them for the switch back (nobody else reads them).
 */
class SessionManager(
    private val store: SessionStore,
    private val deviceInfo: (deviceId: String) -> DeviceInfo,
    private val language: () -> String,
    private val scope: CoroutineScope,
    private val httpClient: OkHttpClient = AntresolClient.defaultHttpClient(),
    private val tv: Boolean = false,
    private val dataSaver: () -> Boolean = { false },
    val cache: JsonCache? = null,
) {
    /** The profile of each token this manager put on the client: the owner its answers are kept for. */
    private val owners = ConcurrentHashMap<String, String>()

    private fun own(session: StoredSession) {
        owners[session.token] = cacheOwner(session)
    }

    /** Forgets what [session]'s profile kept (signed out, forgotten); never fails. */
    private suspend fun forgetCached(session: StoredSession) {
        owners.remove(session.token)
        try {
            cache?.removeOwner(cacheOwner(session))
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            // The folder is in the app's cache: the system may have removed it already.
        }
    }

    private val _state = MutableStateFlow<AuthState>(AuthState.Starting)
    val state: StateFlow<AuthState> = _state.asStateFlow()

    private val mutex = Mutex()

    /**
     * Runs before [signOut] revokes the token, so the app can stop playback and send its last
     * progress write while the token still works.
     */
    var beforeSignOut: suspend () -> Unit = {}

    /** The client for the current server, or null before a server is configured. */
    @Volatile
    var client: AntresolClient? = null
        private set

    /** The client of a signed-in session. Only call from signed-in screens. */
    fun requireClient(): AntresolClient = checkNotNull(client) { "No server configured" }

    /** Loads the stored session and decides the first screen. */
    suspend fun restore() {
        screenMode = null
        val saved = store.load()
        val serverUrl = saved.serverUrl
        val serverId = saved.serverId
        if (serverUrl == null || serverId == null) {
            _state.value = AuthState.NoServer
            return
        }
        val client = clientFor(serverUrl)
        val active = saved.active
        if (active == null) {
            client.token = null
            _state.value = AuthState.ChooseProfile(serverUrl, serverId)
            return
        }
        own(active)
        client.token = active.token
        _state.value = AuthState.SignedIn(active, null)
        reportPlatformInBackground(active)
        refreshUser()
    }

    /**
     * Validates [address] (bare host, host:port or URL) with `/api/health` and makes it the current
     * server. Throws [IllegalArgumentException] for a malformed address, [NotAntresolServerException],
     * [ServerNeedsSetupException], or [IOException] when the server cannot be reached.
     */
    suspend fun connect(address: String): Health {
        val checked = check(address)
        use(checked)
        return checked.health
    }

    /**
     * The checks of [connect] without switching servers: normalises [address] (bare host gets
     * `http://` and port 8420), asks `/api/health` and `/api/setup`. A bare host outside the local
     * network is tried over `https://` first and falls back to the `http://` form when it does not
     * answer there (the password should not cross the Internet in clear text if it need not). Same
     * exceptions as [connect].
     */
    suspend fun check(address: String): CheckedServer {
        val baseUrl = MediaUrls.normalizeBaseUrl(address)
        HostKind.httpsFirst(address)?.let { secure ->
            try {
                return checkAt(secure, httpClient.newBuilder().callTimeout(HTTPS_PROBE_SECONDS, TimeUnit.SECONDS).build())
            } catch (e: CancellationException) {
                throw e
            } catch (e: ServerNeedsSetupException) {
                throw e // it is an Antresol server: say so, do not look for another
            } catch (e: UnknownHostException) {
                throw e // the name does not resolve: http would wait for DNS once more for nothing
            } catch (e: Exception) {
                // Nothing (or nothing of ours) over https: the plain address below.
            }
        }
        return checkAt(baseUrl, httpClient)
    }

    private suspend fun checkAt(baseUrl: String, client: OkHttpClient): CheckedServer {
        val probe = AntresolClient(baseUrl, client, language)
        val health = try {
            probe.health()
        } catch (e: ApiException) {
            throw NotAntresolServerException(e)
        }
        if (!health.ok || health.serverId.isBlank()) throw NotAntresolServerException()
        if (probe.setup().needsSetup) throw ServerNeedsSetupException()
        return CheckedServer(baseUrl, health)
    }

    /** Makes a [check]ed server the current one, exactly like a typed address: the profile picker follows. */
    suspend fun use(server: CheckedServer) = mutex.withLock {
        screenMode = null
        store.update { it.connected(server.baseUrl, server.health.serverId) }
        clientFor(server.baseUrl).token = null
        _state.value = AuthState.ChooseProfile(server.baseUrl, server.health.serverId)
    }

    /** An unauthenticated client for [baseUrl] on this manager's HTTP client (the TV's pairing start before [use]). */
    fun anonymousClient(baseUrl: String): AntresolClient = AntresolClient(baseUrl, httpClient, language)

    /** The last server address used, to pre-fill the address field after "Change Server". */
    suspend fun lastServerUrl(): String? = store.load().let { it.serverUrl ?: it.saved.lastOrNull()?.serverUrl }

    /** Checks of a token that got a 401 now running (one per token). */
    private val checking = java.util.Collections.synchronizedSet(mutableSetOf<String>())

    /** A `/api/me` check of a 401 is running (tests wait for it). */
    internal fun checkingSession(): Boolean = checking.isNotEmpty()

    /** Profiles (`<serverId>.<userId>`) whose platform is on its way to the server now (one call at a time each). */
    private val reporting = java.util.Collections.synchronizedSet(mutableSetOf<String>())

    /** A [reportPlatformIfNeeded] is running (tests wait for it). */
    internal fun reportingPlatform(): Boolean = reporting.isNotEmpty()

    /**
     * Tells the server what this app runs on, for a token that has not said so yet (signed in before the app
     * sent `platform`): `PATCH /api/me/device`, once per profile and server. The flag is kept in the store, and set
     * only when the server took it: a server without the call (404, 405), a failure or no network leave it
     * unset, so the next start asks again (a server updated later learns it). A fresh sign-in does not set it
     * either (the server may have been an older one), so it costs one extra call. Nothing is sent when the
     * app's [deviceInfo] names no platform. Never throws; true when the server took it now.
     */
    internal suspend fun reportPlatformIfNeeded(session: StoredSession): Boolean {
        val key = "${session.serverId}.${session.userId}"
        if (!reporting.add(key)) return false
        try {
            if (store.load().isPlatformReported(session.serverId, session.userId)) return false
            val platform = deviceInfo(store.deviceId()).platform.takeIf { it.isNotBlank() } ?: return false
            // The session's own token on its own client: the shared one may be switched to another profile meanwhile.
            val took = try {
                AntresolClient(session.serverUrl, httpClient, language, token = session.token).reportPlatform(platform)
            } catch (e: CancellationException) {
                throw e
            } catch (_: IOException) {
                false // offline, 401, or the server's trouble: nothing is lost, the next start asks again
            }
            if (took) store.update { it.platformReported(session.serverId, session.userId) }
            return took
        } finally {
            reporting.remove(key)
        }
    }

    private fun reportPlatformInBackground(session: StoredSession) {
        scope.launch { reportPlatformIfNeeded(session) }
    }

    /**
     * The profile picker of the current server (no auth). `/api/health` is asked alongside: the picker opened from the
     * stored session ([restore], an expired token) carries the stored server id, which is stale when the server's
     * database was made anew at the same address, and a sign-in from it would keep that id (the phone then refuses
     * this server's TVs as «another server»). An id that differs is taken ([refreshServerId]).
     */
    suspend fun profiles(): List<Profile> = coroutineScope {
        val client = requireClient()
        val checked = async { refreshServerId(client) }
        val profiles = client.profiles()
        checked.await()
        profiles
    }

    /**
     * Takes the id [client]'s server answers with now for the open picker (and the stored state), when it differs from
     * the one the picker has. Not over a live session («Switch Profile»: its token works, so its id is this server's),
     * and nothing changes when the server cannot be asked. Tokens kept under the old id stay as they are (the new
     * database refuses them anyway); they are no longer offered on this server.
     */
    private suspend fun refreshServerId(client: AntresolClient) {
        val chooser = _state.value as? AuthState.ChooseProfile ?: return
        if (chooser.switchingFrom != null) return
        val live = try {
            client.health().serverId
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            return
        }
        if (live.isBlank() || live.equals(chooser.serverId, ignoreCase = true)) return
        mutex.withLock {
            val now = _state.value as? AuthState.ChooseProfile ?: return@withLock
            if (now.serverUrl != chooser.serverUrl || now.switchingFrom != null || this.client !== client) return@withLock
            store.update { if (it.serverUrl == now.serverUrl && it.active == null) it.copy(serverId = live) else it }
            _state.value = now.copy(serverId = live)
        }
    }

    /** The mode the picker open now follows (asked once per opening of the picker); [TvSignInMode.Legacy] on the phone. */
    @Volatile
    private var screenMode: TvSignInMode? = null

    /**
     * «Вход на ТВ» for the profile picker open now: asked from the server once per opening of the picker (a new
     * answer is kept as [SessionState.lastMode]); when it cannot be asked, the mode this server named last, else
     * [TvSignInMode.Ask]. Always [TvSignInMode.Legacy] on the phone, without asking.
     */
    suspend fun signInMode(): TvSignInMode {
        if (!tv) return TvSignInMode.Legacy
        screenMode?.let { return it }
        val serverId = (_state.value as? AuthState.ChooseProfile)?.serverId ?: store.load().serverId
        val answered = client?.tvSignInModeOrNull()
        if (answered != null && serverId != null) store.update { it.withLastMode(serverId, answered) }
        val mode = answered ?: serverId?.let { TvSignInMode.of(store.load().lastMode[it]) } ?: TvSignInMode.Ask
        if (_state.value is AuthState.ChooseProfile) screenMode = mode
        return mode
    }

    /**
     * What picking [profile] on the profile picker needs ([ProfileGate]). The profile the picker was opened over is
     * not asked here: [resume] returns to it first. Kept tokens are those of the token store; a «Семья» asks the server
     * for its adult members only when that decides whether «Enter Password» is offered.
     */
    suspend fun gate(profile: Profile): ProfileGate.Need {
        val chooser = _state.value as? AuthState.ChooseProfile ?: error("Not choosing a profile")
        val mode = signInMode()
        val state = store.load()
        val kept = state.savedOn(chooser.serverId)
        val fromKid = ProfileGate.fromKid(chooser.switchingFrom?.user?.isKid, state.lastKid[chooser.serverId], kept.isNotEmpty())
        val hasStoredToken = state.tokenFor(chooser.serverId, profile.id)?.let { usable(it, chooser) } == true
        val membersDecide = mode == TvSignInMode.Remember && fromKid && profile.isFamily && !profile.isKid && !profile.hasPassword
        val hasPasswordMembers = membersDecide && try {
            requireClient().familyMembers(profile.id).any { it.hasPassword }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            false // not reachable, or the server refused (a 5xx, say): the phone confirms, no member to offer
        }
        return ProfileGate.need(profile, mode, fromKid, hasStoredToken, hasPasswordMembers)
    }

    /** A kept token [resume] may re-use on [chooser]'s server: one kept under another address is not (nor counted by [gate]). */
    private fun usable(saved: StoredSession, chooser: AuthState.ChooseProfile): Boolean = saved.serverUrl == chooser.serverUrl

    /**
     * Signs in without asking anything when possible, and returns false when a confirmation (QR or password) is needed.
     *
     * - The profile «Switch Profile» was opened from: back to it, never asked.
     * - The phone, and the TV unless the server says «Помнить всех»: a saved token of a passwordless profile is re-used,
     *   or the profile signs in directly; a password profile is always asked (its saved tokens are never re-used).
     * - The TV in [TvSignInMode.Remember], when [gate] asks nothing: the saved token, a password profile's too. One the
     *   server refused (401) is forgotten; a password profile then answers false ([gate] asks for a confirmation now).
     */
    suspend fun resume(profile: Profile): Boolean {
        val chooser = _state.value as? AuthState.ChooseProfile ?: return false
        // The profile «Switch Profile» was opened from: back to it, no password asked.
        if (chooser.switchingFrom?.session?.userId == profile.id) return cancelSwitch()
        val mode = signInMode()
        val keepsTokens = mode == TvSignInMode.Remember
        if (keepsTokens) {
            if (gate(profile) != ProfileGate.Need.None) return false
        } else if (profile.hasPassword) {
            return false
        }
        val saved = store.load().tokenFor(chooser.serverId, profile.id)
        if (saved != null && usable(saved, chooser)) {
            // Its own client: the session being switched from keeps its token on the shared one.
            val probe = AntresolClient(saved.serverUrl, httpClient, language, token = saved.token)
            val user = try {
                probe.me()
            } catch (e: ApiException) {
                if (!e.isUnauthorized) throw e
                store.update { it.forgotten(saved.serverId, saved.userId) }
                forgetCached(saved)
                null
            }
            if (user != null) {
                activate(saved.copy(userName = user.name, avatar = user.avatar, photo = user.photo), user)
                retire(chooser, mode)
                return true
            }
        }
        if (profile.hasPassword) return false // its kept token was refused: confirm again
        signIn(profile, null)
        return true
    }

    /** Exchanges [profile] and [password] for a device token. Throws [ApiException] (401 = wrong password). */
    suspend fun signIn(profile: Profile, password: String?) = signIn(profile, password, memberId = null)

    /**
     * Opens the «Семья» [family] with the password of its adult member [memberId]. Throws [ApiException] (401 = wrong
     * password) as [signIn].
     */
    suspend fun signInAsMember(family: Profile, memberId: Long, password: String) = signIn(family, password, memberId)

    private suspend fun signIn(profile: Profile, password: String?, memberId: Long?) {
        val chooser = _state.value as? AuthState.ChooseProfile ?: error("Not choosing a profile")
        val client = requireClient()
        val mode = signInMode()
        // A failed sign-in (wrong password) leaves the token of the session being switched from on the client.
        val response = client.signIn(profile.id, password, deviceInfo(store.deviceId()), memberId)
        val session = StoredSession(
            serverUrl = chooser.serverUrl,
            serverId = chooser.serverId,
            userId = response.user.id,
            token = response.token,
            userName = response.user.name,
            avatar = response.user.avatar,
            photo = response.user.photo,
        )
        activate(session, response.user)
        retire(chooser, mode)
    }

    /** The `device` block this install sends with a sign-in (also the TV's QR sign-in request). */
    suspend fun deviceInfo(): DeviceInfo = deviceInfo(store.deviceId())

    /**
     * Finishes a QR sign-in: [token] came from `/api/auth/pair/poll` and is exactly a device token of
     * `/api/auth/token`, so it is stored and used the same way. [serverId] (the pairing answer's) must
     * be the current server's, or the token is not taken. The current server's id is what it answers now: a picker
     * opened with a stale stored id asks `/api/health` once more before it refuses ([refreshServerId]).
     */
    suspend fun signInWithPairing(token: String, user: Me, serverId: String? = null) {
        var chooser = _state.value as? AuthState.ChooseProfile ?: error("Not choosing a profile")
        if (!serverId.isNullOrBlank() && !serverId.equals(chooser.serverId, ignoreCase = true)) {
            refreshServerId(requireClient())
            chooser = _state.value as? AuthState.ChooseProfile ?: error("Not choosing a profile")
        }
        require(serverId.isNullOrBlank() || serverId.equals(chooser.serverId, ignoreCase = true)) { "Token of another server" }
        val mode = signInMode()
        activate(
            StoredSession(
                serverUrl = chooser.serverUrl,
                serverId = chooser.serverId,
                userId = user.id,
                token = token,
                userName = user.name,
                avatar = user.avatar,
                photo = user.photo,
            ),
            user,
        )
        retire(chooser, mode)
    }

    /**
     * Opens the profile picker over the live session: nothing is revoked or forgotten (the stored
     * session, the client's token), so [cancelSwitch] returns to it and a restart is still signed in.
     */
    suspend fun switchProfile() = mutex.withLock {
        val signedIn = _state.value as? AuthState.SignedIn ?: return@withLock
        screenMode = null
        _state.value = AuthState.ChooseProfile(signedIn.session.serverUrl, signedIn.session.serverId, switchingFrom = signedIn)
    }

    /** Back on the picker [switchProfile] opened: the session it was opened over again. False when there is none. */
    suspend fun cancelSwitch(): Boolean = mutex.withLock {
        val from = (_state.value as? AuthState.ChooseProfile)?.switchingFrom ?: return@withLock false
        screenMode = null
        own(from.session)
        client?.token = from.session.token
        _state.value = from
        true
    }

    /**
     * After another profile signed in from [chooser] in [mode]:
     *
     * - [TvSignInMode.Remember]: nothing is revoked, every token stays for a switch back.
     * - Otherwise the token of a password profile it switched from is revoked with its own Bearer (it is never re-used
     *   without the password); a passwordless one stays saved for a quick switch back.
     * - [TvSignInMode.Ask] on the TV also clears what «Помнить всех» kept: every other saved token of a password
     *   profile on this server is revoked with its own Bearer and forgotten (which have a password: `/api/profiles`;
     *   without an answer it waits for the next switch).
     *
     * It runs to its end although the caller is cancelled: the picker's coroutine is, as soon as the new profile is signed in
     * and the picker leaves the screen, and the revoking would be cut off half way (a token left alive and remembered).
     */
    private suspend fun retire(chooser: AuthState.ChooseProfile, mode: TvSignInMode): Unit = withContext(NonCancellable) {
        if (mode == TvSignInMode.Remember) return@withContext
        val incoming = (_state.value as? AuthState.SignedIn)?.session?.userId
        chooser.switchingFrom?.let { from ->
            val old = from.session
            if (old.userId != incoming && from.user?.hasPassword == true) revokeAndForget(old)
        }
        if (mode == TvSignInMode.Ask) sweepKeptPasswordTokens(chooser.serverId, incoming)
    }

    private suspend fun sweepKeptPasswordTokens(serverId: String, incoming: Long?) {
        val kept = store.load().savedOn(serverId).filter { it.userId != incoming }
        if (kept.isEmpty()) return
        val withPassword = try {
            requireClient().profiles().filter { it.hasPassword }.map { it.id }.toSet()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            return // not reachable, or the server refused (a 5xx, say): waits for the next switch
        }
        kept.filter { it.userId in withPassword }.forEach { revokeAndForget(it) }
    }

    /** Revokes [session]'s token with its own Bearer (best effort) and forgets it. */
    private suspend fun revokeAndForget(session: StoredSession) {
        try {
            AntresolClient(session.serverUrl, httpClient, language, token = session.token).logout()
        } catch (_: IOException) {
            // Offline or already revoked: forgetting it here is what matters.
        }
        store.update { it.forgotten(session.serverId, session.userId) }
        forgetCached(session)
    }

    /** Revokes the token on the server (best effort) and returns to the profile picker. */
    suspend fun signOut() {
        val signedIn = _state.value as? AuthState.SignedIn ?: return
        beforeSignOut()
        try {
            requireClient().logout()
        } catch (_: IOException) {
            // Offline or already revoked: forgetting the token locally is what matters.
        }
        mutex.withLock {
            // What the TV remembers (the kid guard, the mode) stays: only the token goes.
            store.update { it.forgotten(signedIn.session.serverId, signedIn.session.userId) }
            forgetCached(signedIn.session)
            client?.token = null
            screenMode = null
            _state.value = AuthState.ChooseProfile(signedIn.session.serverUrl, signedIn.session.serverId)
        }
    }

    /** Leaves the current server so another address can be entered. Saved tokens stay. */
    suspend fun changeServer() = mutex.withLock {
        screenMode = null
        store.update { it.disconnected() }
        client?.token = null
        _state.value = AuthState.NoServer
    }

    /**
     * Re-reads `/api/me` for the signed-in profile (name, avatar, photo, kid flag), or for the one the picker
     * [switchProfile] opened is over: an answer that comes after the picker opened (a start that asks «Who's watching?»
     * does not wait for a slow server) is kept in [AuthState.ChooseProfile.switchingFrom], so [cancelSwitch] returns to a
     * profile whose user is known and [retire] knows whether it has a password. Network errors are ignored.
     */
    suspend fun refreshUser() {
        val signedIn = when (val current = _state.value) {
            is AuthState.SignedIn -> current
            is AuthState.ChooseProfile -> current.switchingFrom ?: return
            else -> return
        }
        val user = try {
            requireClient().me()
        } catch (_: IOException) {
            return // 401 is handled by onUnauthorized; offline keeps the stored session.
        }
        val session = signedIn.session.copy(userName = user.name, avatar = user.avatar, photo = user.photo)
        mutex.withLock {
            when (val now = _state.value) {
                is AuthState.SignedIn -> {
                    if (now.session.token != session.token) return
                    // Nothing to write when the name, avatar, photo and kid flag are the stored ones (every launch).
                    keep(session, changed = session != now.session, user.isKid)
                    _state.value = AuthState.SignedIn(session, user)
                }
                is AuthState.ChooseProfile -> {
                    val from = now.switchingFrom ?: return
                    if (from.session.token != session.token) return
                    keep(session, changed = session != from.session, user.isKid)
                    _state.value = now.copy(switchingFrom = AuthState.SignedIn(session, user))
                }
                else -> return
            }
        }
    }

    /**
     * This device writes into [history] now (the answer to `PUT /api/me/devices/current/history`): the
     * signed-in user gets it as `/api/me` would give it, so the screens that depend on it reload.
     */
    suspend fun deviceHistoryChanged(history: HistoryRef?) = mutex.withLock {
        val signedIn = _state.value as? AuthState.SignedIn ?: return@withLock
        val user = signedIn.user ?: return@withLock
        if (user.deviceHistory != history) _state.value = signedIn.copy(user = user.copy(deviceHistory = history))
    }

    /**
     * Stores [session] when it [changed], and on the TV whether it is a kid's ([SessionState.lastKid]) when that
     * differs from the stored flag (a session restored at launch, or signed in before the app kept the flag).
     */
    private suspend fun keep(session: StoredSession, changed: Boolean, kid: Boolean) {
        val kidChanged = tv && store.load().lastKid[session.serverId] != kid
        if (!changed && !kidChanged) return
        store.update { state ->
            val stored = if (changed) state.signedIn(session) else state
            if (tv) stored.withLastKid(session.serverId, kid) else stored
        }
    }

    private suspend fun activate(session: StoredSession, user: Me) = mutex.withLock {
        screenMode = null
        store.update { state -> state.signedIn(session).let { if (tv) it.withLastKid(session.serverId, user.isKid) else it } }
        own(session)
        client?.token = session.token
        _state.value = AuthState.SignedIn(session, user)
        reportPlatformInBackground(session)
    }

    private fun clientFor(baseUrl: String): AntresolClient {
        client?.takeIf { it.baseUrl == baseUrl }?.let { return it }
        lateinit var created: AntresolClient
        created = AntresolClient(
            baseUrl = baseUrl,
            httpClient = httpClient,
            language = language,
            onUnauthorized = ::onUnauthorized,
            dataSaver = dataSaver,
            cache = cache,
            cacheOwner = { token -> owners[token] },
        )
        client = created
        return created
    }

    /**
     * A 401 for [failedToken] from some endpoint: ask `/api/me` with it (a client that reports
     * nothing), and only its 401 ends the session — the token is forgotten and the profile picker
     * shows a notice. Any other answer (or no network) keeps the session.
     */
    private fun onUnauthorized(failedToken: String) {
        if (!checking.add(failedToken)) return
        scope.launch {
            try {
                val session = sessionOf(_state.value)?.takeIf { it.token == failedToken } ?: return@launch
                val expired = try {
                    AntresolClient(session.serverUrl, httpClient, language, token = failedToken).me()
                    false
                } catch (e: ApiException) {
                    e.isUnauthorized
                } catch (_: IOException) {
                    false
                }
                if (expired) expire(failedToken)
            } finally {
                checking.remove(failedToken)
            }
        }
    }

    /** The session signed in now, or the one the picker was opened over. */
    private fun sessionOf(state: AuthState): StoredSession? = when (state) {
        is AuthState.SignedIn -> state.session
        is AuthState.ChooseProfile -> state.switchingFrom?.session
        else -> null
    }

    private suspend fun expire(token: String) = mutex.withLock {
        val current = _state.value
        val session = sessionOf(current)?.takeIf { it.token == token } ?: return@withLock
        store.update { it.forgotten(session.serverId, session.userId) }
        forgetCached(session)
        if (client?.token == token) client?.token = null
        if (current !is AuthState.ChooseProfile) screenMode = null
        _state.value = when (current) {
            // Already on the picker: it just can no longer go back.
            is AuthState.ChooseProfile -> current.copy(switchingFrom = null, notice = AuthNotice.SessionExpired)
            else -> AuthState.ChooseProfile(session.serverUrl, session.serverId, AuthNotice.SessionExpired)
        }
    }
}

/** Whose answers a session's are in [JsonCache]: its profile on its server. */
internal fun cacheOwner(session: StoredSession): String = "${session.serverId}/${session.userId}"
