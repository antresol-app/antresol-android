package app.antresol.mobile.player

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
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
private const val FACES = "together-faces"

// The sheet's measures (the same on every platform): everything stands on the sheet's centre axis.
private val FACE = 56.dp
private val TILE = 72.dp
private val MARGIN = 16.dp
private val BOTTOM = 16.dp
private val ROW_GAP = 16.dp
private val TITLE_TO_ITEM = 4.dp
private val BLOCK_GAP = 20.dp
private val NOTE_GAP = 8.dp

/**
 * «Смотреть вместе»: whom to ask, in a sheet over the player. A centred column: the title, what plays and from where, the
 * server's profiles as faces (they wrap to the next row when they do not fit), «Позвать». A tap on a face marks it with a blue
 * tick (nobody is marked when the sheet opens), «Позвать (N)» asks the marked. A grey face is somebody who may not watch this
 * title (or a fourth one): a tap on it says why. The sheet only chooses; [onCalled] gets the session that was made.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun InviteSheet(model: TogetherInviteModel, onDismiss: () -> Unit, onCalled: () -> Unit) {
    LaunchedEffect(model) { model.load() }
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        modifier = Modifier.testTag("together-sheet"),
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = AntresolColors.BackgroundElevated,
        shape = AntresolShapes.bottomSheet,
    ) {
        InviteRow(model, onCalled, Modifier.windowInsetsPadding(WindowInsets.navigationBars))
    }
}

/**
 * The sheet's content: the title, the item, the faces and the call, centred. Apart from the sheet so a test can show it on its
 * own. The sheet is as high as this is (a drag handle above it); taller than the screen, it scrolls.
 */
@OptIn(ExperimentalLayoutApi::class)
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
    Column(
        modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(start = MARGIN, end = MARGIN, bottom = BOTTOM)
            .testTag("together-invite-sheet"),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            stringResource(R.string.together_sheet_title),
            style = Antresol.typography.sectionTitle,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth().testTag("together-title"),
        )
        Spacer(Modifier.height(TITLE_TO_ITEM))
        if (model.itemLine.isNotBlank()) {
            Text(
                model.itemLine,
                style = Antresol.typography.body,
                color = AntresolColors.Label,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth().testTag("together-item"),
            )
        }
        Text(
            stringResource(R.string.together_sheet_from, model.fromClock),
            style = Antresol.typography.body,
            color = AntresolColors.LabelSecondary,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth().testTag("together-from"),
        )
        Spacer(Modifier.height(BLOCK_GAP))
        when {
            model.loading -> Spinner()
            model.failed != null -> Text(
                stringResource(R.string.together_sheet_load_failed),
                style = Antresol.typography.body,
                color = AntresolColors.Red,
                textAlign = TextAlign.Center,
            )
            model.people.isEmpty() -> Text(
                stringResource(R.string.together_sheet_nobody),
                style = Antresol.typography.body,
                color = AntresolColors.LabelSecondary,
                textAlign = TextAlign.Center,
            )
            // Fixed tiles, centred as a group; when they do not fit in a row they wrap to the next one (centred as well).
            else -> FlowRow(
                Modifier.fillMaxWidth().testTag(FACES),
                horizontalArrangement = Arrangement.Center,
                verticalArrangement = Arrangement.spacedBy(ROW_GAP),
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
            Spacer(Modifier.height(NOTE_GAP))
            Text(
                text,
                style = Antresol.typography.caption,
                color = AntresolColors.Orange,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth().testTag("together-reason"),
            )
        }
        model.refusal?.let { error ->
            Spacer(Modifier.height(NOTE_GAP))
            Text(
                stringResource(R.string.together_sheet_failed, error.userMessage(resources)),
                style = Antresol.typography.caption,
                color = AntresolColors.Red,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth().testTag("together-refusal"),
            )
        }
        Spacer(Modifier.height(BLOCK_GAP))
        AccentPillButton(
            text = if (model.count > 0) stringResource(R.string.together_sheet_invite, model.count) else stringResource(R.string.together_sheet_invite_none),
            onClick = { scope.launch { if (model.call() != null) onCalled() } },
            enabled = model.canCall,
            modifier = Modifier.fillMaxWidth().testTag("together-call"),
        )
    }
}

/** One profile as a face (56 dp) over its name (one line, cut with «…» at the end), in a tile 72 dp wide: a blue tick when marked, grey when it may not watch the title. */
@Composable
private fun Face(person: TogetherPerson, picked: Boolean, onClick: () -> Unit) {
    val urls = LocalMediaUrls.current
    val label = if (person.ok) stringResource(R.string.together_person_ask, person.name) else stringResource(R.string.together_person_cannot, person.name, person.reason ?: stringResource(R.string.together_person_no_reason))
    Column(
        Modifier
            .width(TILE)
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
                    Icon(AntresolIcons.Check, contentDescription = null, tint = AntresolColors.Label, modifier = Modifier.size(13.dp))
                }
            }
        }
        Text(
            person.name,
            style = Antresol.typography.caption,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth().alpha(if (person.ok) 1f else 0.4f),
        )
    }
}
