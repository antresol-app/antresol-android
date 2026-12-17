package app.antresol.mobile.player

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.antresol.core.together.TogetherPerson
import app.antresol.mobile.R
import app.antresol.mobile.ui.LocalMediaUrls
import app.antresol.mobile.ui.components.AccentPillButton
import app.antresol.ui.components.AntresolIcons
import app.antresol.ui.components.ProfileAvatar
import app.antresol.ui.theme.Antresol
import app.antresol.ui.theme.AntresolColors
import app.antresol.ui.theme.AntresolShapes
import app.antresol.ui.together.TogetherInviteModel
import app.antresol.ui.userMessage
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private const val NOTE_MS = 4_000L
private val FACE = 56.dp

/**
 * «Смотреть вместе»: whom to ask (the owner's variant B), in a sheet over the player. A row of the server's profiles as
 * faces: a tap marks one with a blue tick, «Позвать (N)» asks the marked. A grey face is somebody who may not watch this
 * title (or a fourth one): a tap on it says why. The sheet only chooses; [onCalled] gets the session that was made.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun InviteSheet(model: TogetherInviteModel, onDismiss: () -> Unit, onCalled: () -> Unit) {
    LaunchedEffect(model) { model.load() }
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = AntresolColors.BackgroundElevated,
        shape = AntresolShapes.sheet,
    ) {
        InviteRow(model, onCalled, Modifier.padding(bottom = 16.dp))
    }
}

/** The sheet's content: the title, the faces and the call. Apart from the sheet so a test can show it on its own. */
@Composable
internal fun InviteRow(model: TogetherInviteModel, onCalled: () -> Unit, modifier: Modifier = Modifier) {
    val resources = LocalContext.current.resources
    val scope = rememberCoroutineScope()
    // The reason of a grey face stays a few seconds.
    LaunchedEffect(model.reason) {
        val shown = model.reason ?: return@LaunchedEffect
        delay(NOTE_MS)
        if (model.reason == shown) model.clearReason()
    }
    Column(modifier.fillMaxWidth().padding(horizontal = 20.dp).testTag("together-invite-sheet"), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Text(stringResource(R.string.together_sheet_title), style = Antresol.typography.sectionTitle)
        when {
            model.loading -> Spinner()
            model.failed != null -> Text(stringResource(R.string.together_sheet_load_failed), style = Antresol.typography.body, color = AntresolColors.Red)
            model.people.isEmpty() -> Text(stringResource(R.string.together_sheet_nobody), style = Antresol.typography.body, color = AntresolColors.LabelSecondary)
            else -> Row(
                Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).testTag("together-faces"),
                horizontalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                for (person in model.people) Face(person, picked = person.id in model.selected, onClick = { model.toggle(person) })
            }
        }
        model.reason?.let { reason ->
            val text = when (reason) {
                is TogetherInviteModel.Reason.Cannot -> stringResource(
                    R.string.together_person_cannot,
                    reason.name,
                    reason.why ?: stringResource(R.string.together_person_no_reason),
                )
                TogetherInviteModel.Reason.Full -> stringResource(R.string.together_person_full)
            }
            Text(text, style = Antresol.typography.caption, color = AntresolColors.Orange, modifier = Modifier.testTag("together-reason"))
        }
        model.refusal?.let { error ->
            Text(
                stringResource(R.string.together_sheet_failed, error.userMessage(resources)),
                style = Antresol.typography.caption,
                color = AntresolColors.Red,
                modifier = Modifier.testTag("together-refusal"),
            )
        }
        AccentPillButton(
            text = if (model.count > 0) stringResource(R.string.together_sheet_invite, model.count) else stringResource(R.string.together_sheet_invite_none),
            onClick = { scope.launch { if (model.call() != null) onCalled() } },
            enabled = model.count > 0 && !model.calling,
            modifier = Modifier.fillMaxWidth().testTag("together-call"),
        )
    }
}

/** One profile as a face: a blue tick when marked, grey when it may not watch the title. */
@Composable
private fun Face(person: TogetherPerson, picked: Boolean, onClick: () -> Unit) {
    val urls = LocalMediaUrls.current
    val label = if (person.ok) stringResource(R.string.together_person_ask, person.name) else stringResource(R.string.together_person_cannot, person.name, person.reason ?: stringResource(R.string.together_person_no_reason))
    Column(
        Modifier
            .width(FACE + 12.dp)
            .clickable(onClick = onClick)
            .semantics {
                contentDescription = label
                if (person.ok) selected = picked
            }
            .testTag("together-face-${person.id}"),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Box(Modifier.alpha(if (person.ok) 1f else 0.4f)) {
            ProfileAvatar(person.name, person.avatar, size = FACE, photoUrl = urls?.image(person.photo.ifEmpty { null }))
            if (picked) {
                Box(
                    Modifier
                        .align(Alignment.BottomEnd)
                        .size(22.dp)
                        .background(AntresolColors.Accent, CircleShape)
                        .border(2.dp, AntresolColors.BackgroundElevated, CircleShape)
                        .testTag("together-tick"),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(AntresolIcons.Check, contentDescription = null, tint = Color.White, modifier = Modifier.size(13.dp))
                }
            }
        }
        Text(
            person.name,
            style = Antresol.typography.caption,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center,
            modifier = Modifier.alpha(if (person.ok) 1f else 0.4f),
        )
    }
}
