package app.antresol.mobile.player

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.antresol.mobile.R
import app.antresol.mobile.ui.LocalMediaUrls
import app.antresol.mobile.ui.components.AccentPillButton
import app.antresol.mobile.ui.components.GlassPillButton
import app.antresol.mobile.ui.shell.FloatingBarMaxWidth
import app.antresol.ui.components.ProfileAvatar
import app.antresol.ui.theme.Antresol
import app.antresol.ui.theme.AntresolColors
import app.antresol.ui.theme.AntresolShapes
import app.antresol.ui.theme.AntresolSpacing
import app.antresol.ui.together.TogetherInvitation

/**
 * «Мама зовёт смотреть «Песчаное море»» [Смотреть] [Позже]: the banner of an invitation over the open app, and over a
 * player too (somebody who watches alone is asked there). «Смотреть» opens the player at the minute the others are at.
 */
@Composable
internal fun InviteBanner(
    invitation: TogetherInvitation,
    onWatch: () -> Unit,
    onLater: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val urls = LocalMediaUrls.current
    Column(
        modifier = modifier
            .windowInsetsPadding(WindowInsets.safeDrawing)
            .padding(horizontal = AntresolSpacing.l, vertical = AntresolSpacing.s)
            .widthIn(max = FloatingBarMaxWidth)
            .fillMaxWidth()
            .background(AntresolColors.Glass, AntresolShapes.card)
            .border(1.dp, AntresolColors.GlassBorder, AntresolShapes.card)
            .padding(14.dp)
            .testTag("together-invite")
            .semantics { liveRegion = LiveRegionMode.Polite },
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            ProfileAvatar(invitation.from.name, invitation.from.avatar, size = 40.dp, photoUrl = urls?.image(invitation.from.photo.ifEmpty { null }))
            Text(
                stringResource(R.string.together_banner_title, invitation.from.name, invitation.title),
                style = Antresol.typography.body,
                maxLines = 3,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
        }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            AccentPillButton(stringResource(R.string.together_banner_watch), onWatch, Modifier.weight(1f).testTag("together-watch"))
            GlassPillButton(stringResource(R.string.together_banner_later), onLater, Modifier.weight(1f).testTag("together-later"))
        }
    }
}
