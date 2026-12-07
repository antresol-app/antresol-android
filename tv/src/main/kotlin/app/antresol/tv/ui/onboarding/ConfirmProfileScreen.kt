package app.antresol.tv.ui.onboarding

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.tv.material3.Text
import app.antresol.core.model.Profile
import app.antresol.core.pairing.PairingApi
import app.antresol.core.pairing.PairingFlow
import app.antresol.core.pairing.PairingState
import app.antresol.core.session.SessionManager
import app.antresol.tv.R
import app.antresol.tv.ui.components.PillButton
import app.antresol.tv.ui.components.PillStyle
import app.antresol.tv.ui.components.tryRequestFocus
import app.antresol.ui.theme.Antresol
import app.antresol.ui.userMessage
import kotlinx.coroutines.CancellationException

/**
 * A profile switch that needs a confirmation ([app.antresol.core.session.ProfileGate]): a QR bound to [profile]
 * («Confirm on Daria's phone»; a «Семья» on any member's), with «Enter Password» when [offersPassword] and «Back».
 * The code is renewed for the same profile when it runs out; when the profile is gone ([PairingState.TargetGone])
 * [onTargetGone] goes back to the picker. An approval signs in like the phone sign-in.
 */
@Composable
fun ConfirmProfileScreen(
    session: SessionManager,
    pairing: PairingApi,
    profile: Profile,
    offersPassword: Boolean,
    onPassword: () -> Unit,
    onBack: () -> Unit,
    onTargetGone: () -> Unit,
    now: () -> Long = System::currentTimeMillis,
) {
    BackHandler(onBack = onBack)
    val resources = LocalContext.current.resources
    var attempt by remember { mutableIntStateOf(0) }
    val states = remember(pairing, profile.id, attempt) {
        PairingFlow(pairing, session::deviceInfo, now, targetUserId = profile.id).states()
    }
    val state by states.collectAsStateWithLifecycle(PairingState.Starting)
    var signInError by remember { mutableStateOf<String?>(null) }
    var serverId by remember { mutableStateOf<String?>(null) }
    val targetGone by rememberUpdatedState(onTargetGone)

    LaunchedEffect(state) {
        when (val current = state) {
            is PairingState.Pending -> serverId = current.serverId
            is PairingState.Approved -> try {
                session.signInWithPairing(current.token, current.user, serverId)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                signInError = e.userMessage(resources)
            }
            PairingState.TargetGone -> targetGone()
            else -> Unit
        }
    }

    val offerNewCode = state is PairingState.Denied || (state is PairingState.Approved && signInError != null)
    val mainFocus = remember { FocusRequester() }
    val newCodeFocus = remember { FocusRequester() }
    LaunchedEffect(offerNewCode) { (if (offerNewCode) newCodeFocus else mainFocus).tryRequestFocus() }

    QrScreenLayout(
        modifier = Modifier.testTag("confirm-profile"),
        qr = {
            QrPanel(state)
            Spacer(Modifier.height(18.dp))
            CodeAndStatus(
                state = state,
                signInError = signInError,
                now = now,
                offerNewCode = offerNewCode,
                newCodeFocus = newCodeFocus,
                onNewCode = {
                    signInError = null
                    attempt++
                },
                codeInSentence = true,
            )
        },
    ) {
        Text(
            text = if (profile.isFamily) {
                stringResource(R.string.confirm_on_member_phone)
            } else {
                stringResource(R.string.confirm_on_phone, profile.name)
            },
            style = Antresol.typography.pageTitle,
        )
        Spacer(Modifier.height(6.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            if (offersPassword) {
                PillButton(
                    text = stringResource(R.string.confirm_enter_password),
                    onClick = onPassword,
                    style = PillStyle.Primary,
                    modifier = Modifier.focusRequester(mainFocus),
                )
            }
            PillButton(
                text = stringResource(R.string.confirm_back),
                onClick = onBack,
                modifier = if (offersPassword) Modifier else Modifier.focusRequester(mainFocus),
            )
        }
    }
}
