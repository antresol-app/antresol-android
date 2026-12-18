package app.antresol.mobile.ui.update

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import app.antresol.mobile.ui.components.AccentPillButton
import app.antresol.ui.R
import app.antresol.ui.components.LogoTile
import app.antresol.ui.theme.Antresol
import app.antresol.ui.theme.AntresolColors

/** Test tags of [TooOldScreen]. */
object TooOldTags {
    const val SCREEN = "too-old"
    const val OPEN = "too-old-open"
}

/**
 * «Обновите Антресоль»: the server no longer serves this app's level, so nothing else is shown. One button: «Открыть
 * Google Play» (or «Открыть GitHub» for an install not from Play, [fromPlay] false).
 */
@Composable
fun TooOldScreen(fromPlay: Boolean, onOpen: () -> Unit, modifier: Modifier = Modifier) {
    Column(
        modifier = modifier
            .fillMaxSize()
            .background(AntresolColors.Background)
            .safeDrawingPadding()
            .padding(horizontal = 32.dp)
            .testTag(TooOldTags.SCREEN),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        LogoTile(size = 80.dp)
        Spacer(Modifier.height(28.dp))
        Text(
            stringResource(R.string.too_old_title),
            style = Antresol.typography.pageTitle,
            color = AntresolColors.Label,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(10.dp))
        Text(
            stringResource(R.string.too_old_detail),
            style = Antresol.typography.body,
            color = AntresolColors.LabelSecondary,
            textAlign = TextAlign.Center,
            modifier = Modifier.widthIn(max = 420.dp),
        )
        Spacer(Modifier.height(32.dp))
        AccentPillButton(
            text = stringResource(if (fromPlay) R.string.too_old_open_play else R.string.too_old_open_github),
            onClick = onOpen,
            modifier = Modifier.widthIn(max = 360.dp).fillMaxWidth().testTag(TooOldTags.OPEN),
        )
    }
}
