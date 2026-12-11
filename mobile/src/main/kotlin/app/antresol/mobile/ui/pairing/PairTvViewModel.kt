package app.antresol.mobile.ui.pairing

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.antresol.core.api.AntresolClient
import app.antresol.core.api.attempt
import app.antresol.core.model.PairApproved
import app.antresol.core.model.PairLookup
import app.antresol.core.model.Profile
import app.antresol.core.tvsetup.ScannedTvCode
import app.antresol.core.tvsetup.TvSetupAnswer
import app.antresol.core.tvsetup.TvSetupApprover
import app.antresol.core.tvsetup.TvSetupLink
import app.antresol.core.tvsetup.TvSetupSender
import app.antresol.core.tvsetup.approveTvCode
import app.antresol.core.tvsetup.sendTvSetup
import app.antresol.core.pairing.PairLink
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

/** The phone calls of approving a TV (contract §2.4), so the screen can be tested without a server. */
interface PairApprover {
    suspend fun lookup(code: String): PairLookup

    suspend fun approve(code: String, userId: Long): PairApproved

    suspend fun deny(code: String)

    /** The profile picker (admins may sign the TV in to another profile). */
    suspend fun profiles(): List<Profile>

    /** The id the server answers with now (`/api/health`), or null when it cannot be asked. */
    suspend fun serverId(): String? = null
}

internal fun PairApprover.asTvSetupApprover(): TvSetupApprover = object : TvSetupApprover {
    override suspend fun lookup(code: String): PairLookup = this@asTvSetupApprover.lookup(code)

    override suspend fun approve(code: String, userId: Long): PairApproved = this@asTvSetupApprover.approve(code, userId)
}

fun AntresolClient.pairApprover(): PairApprover = object : PairApprover {
    override suspend fun lookup(code: String): PairLookup = pairLookup(code)

    override suspend fun approve(code: String, userId: Long): PairApproved = pairApprove(code, userId)

    override suspend fun deny(code: String) = pairDeny(code)

    override suspend fun profiles(): List<Profile> = this@pairApprover.profiles()

    override suspend fun serverId(): String? = attempt { health().serverId }?.takeIf { it.isNotBlank() }
}

/** Where «Sign in a TV» is. */
sealed interface PairStep {
    /** The scanner and the code field. [notice]: why the last scan or code was not taken. */
    data class Scan(val notice: PairNotice? = null) : PairStep

    data object Checking : PairStep

    /**
     * The TV asks to sign in: [profiles] is non-empty only for admins (they may pick another
     * profile); [selectedUserId] the profile the TV gets. [error]: the last approve/deny failure.
     */
    data class Confirm(
        val lookup: PairLookup,
        val profiles: List<Profile>,
        val selectedUserId: Long,
        val sending: Boolean = false,
        val error: Throwable? = null,
    ) : PairStep

    /**
     * A TV without a server showed its setup QR: «Set Up a TV» with this phone's server
     * ([serverUrl]) and the profile ([profiles] non-empty only for admins). [code] is set once the
     * TV took the server: a retry then only approves that code. [error]: the last failure.
     */
    data class SetupConfirm(
        val link: TvSetupLink,
        val serverUrl: String,
        val profiles: List<Profile>,
        val selectedUserId: Long,
        val sending: Boolean = false,
        val error: Throwable? = null,
        val code: String? = null,
    ) : PairStep

    /** Approved ([approved]) or declined: nothing more to do, the TV picks it up. [setup]: the TV was set up. */
    data class Done(val approved: Boolean, val setup: Boolean = false) : PairStep
}

sealed interface PairNotice {
    data object NotATvCode : PairNotice
    data object InvalidCode : PairNotice
    data object OtherServer : PairNotice
    data class Failed(val error: Throwable) : PairNotice
}

/**
 * «Sign in a TV»: a scanned QR (or a typed code) → `lookup` → show the device → Approve (as this
 * profile, or for admins another one) / Decline. The phone always calls its own signed-in server; a QR naming
 * another server is refused with a message. «Its own server's id» is what the server answers now ([PairApprover.serverId],
 * asked once per screen): the stored [ownServerId] can be stale (the server's database made anew at the same address)
 * and is only used when the server cannot be asked.
 *
 * The QR of a TV that has no server yet («TV setup by phone») → «Set Up a TV» card → `POST /setup`
 * to the TV with this phone's server ([ownServerUrl]) → `lookup` + `approve` of the code it
 * answers ([sendSetup] is the TV call, replaced in tests).
 */
class PairTvViewModel(
    private val api: PairApprover,
    private val ownServerId: String,
    private val ownUserId: Long,
    private val isAdmin: Boolean,
    initialLink: String? = null,
    private val ownServerUrl: String = "",
    private val sendSetup: suspend (TvSetupLink, String, String) -> TvSetupAnswer = TvSetupSender()::send,
) : ViewModel() {
    var step: PairStep by mutableStateOf(PairStep.Scan())
        private set

    private var lastRejectedScan: String? = null

    /** The server's id as it answered (asked once per screen). */
    private var answeredServerId: String? = null

    /** The id of this phone's server: what it answers now, else the stored [ownServerId]. */
    private suspend fun currentServerId(): String {
        answeredServerId?.let { return it }
        val live = api.serverId() ?: return ownServerId
        answeredServerId = live
        return live
    }

    init {
        initialLink?.let(::onScanned)
    }

    /** A QR the camera read. Repeats of a rejected one are ignored (the camera keeps reading it). */
    fun onScanned(text: String) {
        if (step !is PairStep.Scan || text == lastRejectedScan) return
        when (val scanned = ScannedTvCode.parse(text)) {
            null -> reject(text, PairNotice.NotATvCode)
            is ScannedTvCode.Setup -> confirmSetup(scanned.link)
            is ScannedTvCode.SignIn -> signIn(text, scanned.link)
        }
    }

    private fun signIn(text: String, link: PairLink) {
        if (link.serverId == null) return lookup(link.code)
        step = PairStep.Checking
        viewModelScope.launch {
            if (link.belongsTo(currentServerId())) lookup(link.code) else reject(text, PairNotice.OtherServer)
        }
    }

    /** The code typed by hand. */
    fun onCodeEntered(text: String) {
        if (step !is PairStep.Scan) return
        val link = PairLink.parse(text)
        if (link == null) step = PairStep.Scan(PairNotice.InvalidCode) else lookup(link.code)
    }

    fun select(userId: Long) {
        when (val current = step) {
            is PairStep.Confirm -> if (!current.sending) step = current.copy(selectedUserId = userId, error = null)
            // Once the TV took the server, the profile is what the retry approves: still free to change.
            is PairStep.SetupConfirm -> if (!current.sending) step = current.copy(selectedUserId = userId, error = null)
            else -> Unit
        }
    }

    /**
     * «Set Up»: tell the TV to use this phone's server, check that it joined this server, then
     * look its code up and approve it for the chosen profile. A retry after the TV already took
     * the server only approves.
     */
    fun setUp() {
        val confirm = step as? PairStep.SetupConfirm ?: return
        if (confirm.sending) return
        step = confirm.copy(sending = true, error = null)
        viewModelScope.launch {
            var code = confirm.code
            step = try {
                if (code == null) {
                    code = sendTvSetup(sendSetup, confirm.link, confirm.serverUrl, currentServerId()).code
                }
                val target = if (confirm.selectedUserId == ownUserId) 0 else confirm.selectedUserId
                approveTvCode(api.asTvSetupApprover(), code, target)
                PairStep.Done(approved = true, setup = true)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                confirm.copy(sending = false, error = e, code = code)
            }
        }
    }

    private fun confirmSetup(link: TvSetupLink) {
        step = PairStep.Checking
        viewModelScope.launch {
            val profiles = if (isAdmin) {
                try {
                    api.profiles()
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    emptyList()
                }
            } else {
                emptyList()
            }
            step = PairStep.SetupConfirm(link, ownServerUrl, profiles, ownUserId)
        }
    }

    fun approve() = send { confirm ->
        // 0 = "the caller's own profile" in the contract; another id only for admins.
        val target = if (confirm.selectedUserId == ownUserId) 0 else confirm.selectedUserId
        api.approve(confirm.lookup.code, target)
        PairStep.Done(approved = true)
    }

    fun deny() = send { confirm ->
        api.deny(confirm.lookup.code)
        PairStep.Done(approved = false)
    }

    /** Back to the scanner for another TV. */
    fun again() {
        lastRejectedScan = null
        step = PairStep.Scan()
    }

    private fun reject(text: String, notice: PairNotice) {
        lastRejectedScan = text
        step = PairStep.Scan(notice)
    }

    private fun lookup(code: String) {
        step = PairStep.Checking
        viewModelScope.launch {
            step = try {
                val lookup = api.lookup(code)
                val profiles = if (isAdmin) attempt { api.profiles() }.orEmpty() else emptyList()
                PairStep.Confirm(lookup, profiles, ownUserId)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                PairStep.Scan(PairNotice.Failed(e))
            }
        }
    }

    private fun send(call: suspend (PairStep.Confirm) -> PairStep) {
        val confirm = step as? PairStep.Confirm ?: return
        if (confirm.sending) return
        step = confirm.copy(sending = true, error = null)
        viewModelScope.launch {
            step = try {
                call(confirm)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                confirm.copy(sending = false, error = e)
            }
        }
    }
}
