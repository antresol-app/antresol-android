package app.antresol.mobile.player

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import app.antresol.core.together.TogetherAdmin
import app.antresol.core.together.expectedPosition
import app.antresol.core.together.togetherApi
import app.antresol.mobile.AntresolMobileApp
import app.antresol.mobile.R
import app.antresol.mobile.ui.components.GlassPillButton
import app.antresol.ui.components.AntresolIcons
import app.antresol.ui.theme.Antresol
import app.antresol.ui.theme.AntresolColors
import app.antresol.ui.theme.AntresolShapes
import app.antresol.ui.together.TogetherController
import app.antresol.ui.together.TogetherView
import kotlin.math.roundToLong
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** How long the hint about a microphone that is not allowed stays (milliseconds). */
private const val MIC_HINT_MS = 7_000L

/**
 * The banner of the invitation that stands («Мама зовёт смотреть «Дюна»»), over whatever is on screen: the app's pages and
 * the player. Nothing when nothing is asked or the app has no such place (a test's own host).
 */
@Composable
internal fun TogetherBanner(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val app = context.applicationContext as? AntresolMobileApp ?: return
    val invites = app.togetherInvites
    val invitation by invites.current.collectAsState()
    val scope = rememberCoroutineScope()
    val shown = invitation ?: return
    InviteBanner(
        invitation = shown,
        onWatch = {
            invites.accept()
            scope.launch { openTogether(context, app, shown.sessionId, shown.itemId) }
        },
        onLater = { invites.later() },
        modifier = modifier,
    )
}

/**
 * Opens the player on the title of session [sessionId], joined, at the minute the others are at (read from the session;
 * the player starts at the beginning when it cannot be read). [itemHint] is the title when the caller knows it. Nothing
 * happens when nobody is signed in or the title is unknown.
 */
internal suspend fun openTogether(context: Context, app: AntresolMobileApp, sessionId: Long, itemHint: Long = 0) {
    val client = app.session.client ?: return
    val view = try {
        client.togetherApi().session(sessionId)
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        null
    }
    val itemId = view?.item?.id?.takeIf { it > 0 } ?: itemHint
    if (itemId <= 0) return
    val startMs = view?.let { (expectedPosition(it.state, it.serverMs) * 1000).roundToLong() } ?: 0L
    VideoPlayerActivity.startTogether(context, itemId, sessionId, startMs)
}

/**
 * «Микрофон не разрешён, вас не слышно»: shown each time the viewer's try to turn the microphone on is refused, with the way
 * to the app's settings (the system asks only once for good).
 */
@Composable
internal fun MicHint(view: TogetherView, modifier: Modifier = Modifier) {
    var shownFor by remember { mutableStateOf(0) }
    val context = LocalContext.current
    LaunchedEffect(view.micHint) {
        if (view.micHint == 0) return@LaunchedEffect
        shownFor = view.micHint
        delay(MIC_HINT_MS)
        if (shownFor == view.micHint) shownFor = 0
    }
    if (shownFor == 0 || !view.micDenied) return
    Column(
        modifier = modifier
            .windowInsetsPadding(WindowInsets.safeDrawing)
            .padding(horizontal = 16.dp)
            .widthIn(max = 420.dp)
            .background(AntresolColors.Glass, AntresolShapes.card)
            .padding(14.dp)
            .testTag("together-mic-hint"),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text(stringResource(R.string.together_mic_hint), style = Antresol.typography.body)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End, verticalAlignment = Alignment.CenterVertically) {
            GlassPillButton(
                text = stringResource(R.string.together_mic_settings),
                onClick = {
                    context.startActivity(
                        Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null))
                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                    )
                },
            )
        }
    }
}

/**
 * «Смотреть вместе» in the player's top bar, beside «Продолжить на TV»; nothing while the server has no voice service or a
 * session is on, except for an administrator, whose button opens the setup («Голосовой сервис не настроен»), as on the web.
 */
@Composable
internal fun TogetherButton(together: TogetherController, onTouch: () -> Unit) {
    LaunchedEffect(together) { together.load() }
    val setup = !together.canStart && together.canSetup
    if (!together.canStart && !setup) return
    PlayerTopBarTool(AntresolIcons.Together, stringResource(R.string.together_button), Modifier.testTag("player-together")) {
        onTouch()
        if (setup) together.openSetup() else together.openInvite()
    }
}

/** The sheet that asks others, or the setup of an administrator, while it is open. */
@Composable
internal fun TogetherSheet(together: TogetherController) {
    val setup = together.setup
    if (together.setupOpen && setup != null) SetupSheet(setup, onDismiss = together::closeSetup)
    val invite = together.invite ?: return
    InviteSheet(invite, onDismiss = together::closeInvite, onCalled = together::closeInvite)
}

/**
 * What an administrator sees where the button would be while the voice service is not there: that it is not set up, why, and
 * the block to add to the server's compose file (it holds this server's own key and secret, so it is for the administrator's
 * eyes and clipboard only).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun SetupSheet(admin: TogetherAdmin, onDismiss: () -> Unit) {
    val clipboard = LocalClipboardManager.current
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = AntresolColors.BackgroundElevated,
        shape = AntresolShapes.sheet,
    ) {
        Column(
            Modifier.padding(horizontal = 20.dp).padding(bottom = 20.dp).testTag("together-setup"),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(stringResource(R.string.together_setup_title), style = Antresol.typography.sectionTitle)
            val message = stringResource(R.string.together_setup_message)
            Text(
                if (admin.reason.isNotEmpty()) "${admin.reason}. $message" else message,
                style = Antresol.typography.body,
                color = AntresolColors.LabelSecondary,
            )
            SelectionContainer {
                Text(
                    admin.block,
                    style = Antresol.typography.caption.copy(fontFamily = FontFamily.Monospace),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 220.dp)
                        .background(AntresolColors.BackgroundRaised, AntresolShapes.card)
                        .padding(12.dp)
                        .verticalScroll(rememberScrollState()),
                )
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                GlassPillButton(
                    text = stringResource(R.string.together_setup_copy),
                    onClick = { clipboard.setText(AnnotatedString(admin.block)) },
                    modifier = Modifier.testTag("together-setup-copy"),
                )
            }
        }
    }
}
