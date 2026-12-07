package app.antresol.mobile.player

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.antresol.core.model.SendTarget
import app.antresol.mobile.R
import app.antresol.ui.components.AntresolIcons
import app.antresol.ui.sendto.SendToTvModel
import app.antresol.ui.sendto.SendToTvNotice
import app.antresol.ui.theme.Antresol
import app.antresol.ui.theme.AntresolColors
import app.antresol.ui.theme.AntresolShapes
import app.antresol.ui.userMessage
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private const val SENT_NOTICE_MS = 3_500L

/** «Продолжить на TV» in the player's top bar; nothing while there is no TV, no server or nothing to send. */
@Composable
internal fun SendToTvButton(model: SendToTvModel, onTouch: () -> Unit) {
    if (!model.visible) return
    val scope = rememberCoroutineScope()
    PlayerTopBarTool(AntresolIcons.SendToTv, stringResource(R.string.player_send_to_tv), Modifier.testTag("player-send-to-tv")) {
        onTouch()
        scope.launch { model.tap() }
    }
}

/** «Куда отправить»: the TVs in the server's order, each with the profile it is on. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun SendToTvSheet(model: SendToTvModel) {
    if (!model.picking) return
    val scope = rememberCoroutineScope()
    ModalBottomSheet(
        onDismissRequest = { model.picking = false },
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = AntresolColors.BackgroundElevated,
        shape = AntresolShapes.sheet,
    ) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(bottom = 16.dp)) {
            Text(stringResource(R.string.player_send_to_title), style = Antresol.typography.sectionTitle, modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp))
            model.targets.forEach { target -> TargetRow(target) { scope.launch { model.send(target) } } }
        }
    }
}

@Composable
private fun TargetRow(target: SendTarget, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 20.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Icon(AntresolIcons.Tv, contentDescription = null, tint = AntresolColors.Label, modifier = Modifier.size(22.dp))
        Column(Modifier.weight(1f)) {
            Text(target.name, style = Antresol.typography.body, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (target.profile.name.isNotBlank()) {
                Text(target.profile.name, style = Antresol.typography.caption, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

/** What a send came to, for a moment at the top: «Отправлено на …», or the server's words of a refusal. */
@Composable
internal fun SendToTvNotice(model: SendToTvModel) {
    val notice = model.notice ?: return
    LaunchedEffect(notice) {
        delay(SENT_NOTICE_MS)
        if (model.notice === notice) model.clearNotice()
    }
    val text = when (notice) {
        is SendToTvNotice.Sent -> stringResource(R.string.player_sent_to, notice.device)
        is SendToTvNotice.Refused -> notice.error.userMessage(LocalContext.current.resources)
    }
    PlayerNoticePill(text)
}
