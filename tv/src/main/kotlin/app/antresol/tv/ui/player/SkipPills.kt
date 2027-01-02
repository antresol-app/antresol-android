package app.antresol.tv.ui.player

import androidx.compose.foundation.background
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Text
import app.antresol.core.playback.SkipNote
import app.antresol.core.playback.SkipPill
import app.antresol.core.playback.SkipSegments
import app.antresol.tv.ui.components.PillButton
import app.antresol.tv.ui.components.PillStyle
import app.antresol.ui.R
import app.antresol.ui.components.AntresolIcons
import app.antresol.ui.theme.Antresol
import app.antresol.ui.theme.AntresolColors
import app.antresol.ui.theme.AntresolShapes

/** The skip state the playing overlay draws: the pill of the segment playing and the note of an automatic skip. */
internal class SkipOverlay(
    val pill: SkipPill?,
    val note: SkipNote?,
    val onPress: () -> Unit,
    val onWatchCredits: () -> Unit,
    val onUndo: () -> Unit,
) {
    /** The pill shows now: a skip pill alone for its first 8 s, then with the controls; «Следующая серия» always. */
    fun pillShown(controlsVisible: Boolean): Boolean = when (pill) {
        is SkipPill.Next -> true
        is SkipPill.Skip -> pill.alone || controlsVisible
        null -> false
    }

    /**
     * What takes focus with the controls hidden (OK presses it): a skip pill within its first 8 s,
     * changes when another one shows. «Следующая серия» and the note of an automatic skip never take it,
     * so OK still pauses while they are up; they are reached with the controls (Up from the seek bar).
     */
    fun focusKey(controlsVisible: Boolean): String? = when (pill) {
        is SkipPill.Skip -> if (pillShown(controlsVisible)) "skip:${pill.kind}" else null
        else -> null
    }

    /** What is on screen now (a pill or the note), for when it goes: changes when another one shows. */
    fun shownKey(controlsVisible: Boolean): String? = when {
        pillShown(controlsVisible) -> when (pill) {
            is SkipPill.Skip -> "skip:${pill.kind}"
            else -> "next"
        }
        note != null -> "note"
        else -> null
    }
}

/** Test tags of the skip pills. */
internal object SkipTags {
    const val SKIP = "player-skip"
    const val NEXT = "player-skip-next"
    const val WATCH_CREDITS = "player-skip-watch-credits"
    const val UNDO = "player-skip-undo"
}

/**
 * The skip pills over the video, bottom right: «Пропустить пересказ / вступление / титры»,
 * «Смотреть титры» + «Следующая серия» (filling while it counts down), and the note of an automatic
 * skip with «Вернуть». [focus] goes on the skip pill OK should press ([SkipOverlay.focusKey]).
 */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
internal fun SkipPills(skip: SkipOverlay, controlsVisible: Boolean, focus: FocusRequester, modifier: Modifier = Modifier) {
    val pillShown = skip.pillShown(controlsVisible)
    Column(modifier, horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(12.dp)) {
        skip.note?.let { note ->
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier
                    .background(AntresolColors.Glass, AntresolShapes.pill)
                    .padding(start = 22.dp, end = 6.dp, top = 6.dp, bottom = 6.dp),
            ) {
                Text(
                    stringResource(if (note.kind == SkipSegments.RECAP) R.string.player_recap_skipped else R.string.player_intro_skipped),
                    style = Antresol.typography.body,
                )
                PillButton(
                    text = stringResource(R.string.player_skip_undo),
                    onClick = skip.onUndo,
                    modifier = Modifier.testTag(SkipTags.UNDO),
                )
            }
        }
        if (!pillShown) return@Column
        when (val pill = skip.pill) {
            is SkipPill.Skip -> PillButton(
                text = stringResource(
                    when (pill.kind) {
                        SkipSegments.RECAP -> R.string.player_skip_recap
                        SkipSegments.INTRO -> R.string.player_skip_intro
                        else -> R.string.player_skip_credits
                    },
                ),
                onClick = skip.onPress,
                icon = AntresolIcons.SkipAhead,
                progress = pill.fill,
                modifier = Modifier.focusRequester(focus).testTag(SkipTags.SKIP),
            )
            // Focus entering the pair (Up from the seek bar) lands on «Следующая серия», not on its neighbour.
            is SkipPill.Next -> Row(
                modifier = Modifier.focusProperties { enter = { focus } }.focusGroup(),
                horizontalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                PillButton(
                    text = stringResource(R.string.player_watch_credits),
                    onClick = skip.onWatchCredits,
                    modifier = Modifier.testTag(SkipTags.WATCH_CREDITS),
                )
                PillButton(
                    text = stringResource(R.string.player_next_episode),
                    onClick = skip.onPress,
                    icon = AntresolIcons.Play,
                    style = PillStyle.Primary,
                    progress = pill.fill,
                    modifier = Modifier.focusRequester(focus).testTag(SkipTags.NEXT),
                )
            }
            null -> Unit
        }
    }
}
