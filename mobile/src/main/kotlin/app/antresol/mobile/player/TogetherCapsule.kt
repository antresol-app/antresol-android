package app.antresol.mobile.player

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import app.antresol.core.together.REACTIONS
import app.antresol.core.together.TogetherMember
import app.antresol.mobile.R
import app.antresol.mobile.ui.components.RoundIconButton
import app.antresol.ui.components.AntresolIcons
import app.antresol.ui.components.ProfileAvatar
import app.antresol.mobile.ui.LocalMediaUrls
import app.antresol.ui.theme.Antresol
import app.antresol.ui.theme.AntresolColors
import app.antresol.ui.theme.AntresolShapes

private val AVATAR = 32.dp
private val BUTTON = 36.dp

/**
 * The capsule over the picture, top centre (the owner's variant A): the avatars of those in the session (the one who is
 * speaking has a ring), a separator, the microphone, the reactions and the red way out. It is drawn inside the player's
 * controls, so it hides with them. A microphone that is off or not allowed is crossed out; pressing it turns it on, or
 * says why it cannot be. The reactions open as a pill of their own under the capsule (the faces stay where they are, as on
 * the web); what is sent flies at the left edge ([TogetherOverlay]).
 */
@Composable
internal fun TogetherCapsule(
    people: List<TogetherMember>,
    /** The ids of the profiles speaking now. */
    speaking: List<Long>,
    micOn: Boolean,
    /** The microphone is not allowed (or there is none): crossed out, and its label says so. */
    micDenied: Boolean,
    /** The voice room is out: «Нет связи» under the capsule (the film still plays in step, by the server's place). */
    offline: Boolean = false,
    onMic: () -> Unit,
    onReact: (String) -> Unit,
    onLeave: () -> Unit,
    modifier: Modifier = Modifier,
    /** The reactions are open: the player keeps its controls on screen. */
    onPicking: (Boolean) -> Unit = {},
) {
    var picking by remember { mutableStateOf(false) }
    val urls = LocalMediaUrls.current
    val describe = stringResource(R.string.together_capsule)
    val context = LocalContext.current
    Column(modifier.testTag("together-capsule"), horizontalAlignment = Alignment.CenterHorizontally) {
        Row(
            modifier = Modifier
                .background(AntresolColors.Glass.copy(alpha = 0.7f), AntresolShapes.pill)
                .border(1.dp, AntresolColors.GlassBorder, AntresolShapes.pill)
                .padding(start = 10.dp, end = 6.dp, top = 6.dp, bottom = 6.dp)
                .semantics { contentDescription = describe },
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            // the faces stay while the reactions are open: they open as a pill of their own under the capsule
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                for (m in people) {
                    val isSpeaking = m.id in speaking
                    Box(
                        Modifier
                            .testTag(if (isSpeaking) "together-speaking" else "together-person")
                            .then(if (isSpeaking) Modifier.speakingRing() else Modifier)
                            .semantics { contentDescription = if (isSpeaking) context.getString(R.string.together_speaking, m.name) else m.name },
                    ) {
                        ProfileAvatar(m.name, m.avatar, size = AVATAR, photoUrl = urls?.image(m.photo.ifEmpty { null }))
                    }
                }
            }
            Box(Modifier.width(1.dp).height(22.dp).background(AntresolColors.Hairline))
            RoundIconButton(
                icon = if (micOn) AntresolIcons.Mic else AntresolIcons.MicSlash,
                contentDescription = stringResource(
                    when {
                        micOn -> R.string.together_mic_off
                        micDenied -> R.string.together_mic_denied
                        else -> R.string.together_mic_on
                    },
                ),
                onClick = onMic,
                size = BUTTON,
                iconSize = 20.dp,
                filled = !micOn,
                modifier = Modifier.testTag("together-mic"),
            )
            RoundIconButton(
                icon = AntresolIcons.Smile,
                contentDescription = stringResource(R.string.together_react),
                onClick = {
                    picking = !picking
                    onPicking(picking)
                },
                size = BUTTON,
                iconSize = 20.dp,
                modifier = Modifier.testTag("together-react"),
            )
            RoundIconButton(
                icon = AntresolIcons.SignOut,
                contentDescription = stringResource(R.string.together_leave),
                onClick = onLeave,
                size = BUTTON,
                iconSize = 20.dp,
                containerColor = AntresolColors.Red,
                modifier = Modifier.testTag("together-leave"),
            )
        }
        if (picking) {
            Row(
                modifier = Modifier
                    .padding(top = 6.dp)
                    .background(AntresolColors.Glass.copy(alpha = 0.7f), AntresolShapes.pill)
                    .border(1.dp, AntresolColors.GlassBorder, AntresolShapes.pill)
                    .padding(horizontal = 6.dp, vertical = 4.dp)
                    .testTag("together-picker"),
                horizontalArrangement = Arrangement.spacedBy(2.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                for (emoji in REACTIONS) {
                    val label = stringResource(R.string.together_react_send, emoji)
                    Box(
                        Modifier
                            .size(BUTTON)
                            .clip(CircleShape)
                            .clickable(onClickLabel = label) {
                                onReact(emoji)
                                picking = false
                                onPicking(false)
                            }
                            .semantics { contentDescription = label }
                            .testTag("together-emoji"),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(emoji, style = Antresol.typography.sectionTitle)
                    }
                }
            }
        }
        if (offline) {
            Text(
                stringResource(R.string.together_offline),
                style = Antresol.typography.caption,
                color = AntresolColors.Red,
                modifier = Modifier.padding(top = 4.dp).testTag("together-offline"),
            )
        }
    }
}

/** A light ring and a soft glow round the avatar of the one who speaks (the palette's label colour). */
private fun Modifier.speakingRing(): Modifier = this
    .shadow(10.dp, CircleShape, ambientColor = AntresolColors.Label, spotColor = AntresolColors.Label)
    .border(2.dp, AntresolColors.Label, CircleShape)
    .padding(2.dp)
