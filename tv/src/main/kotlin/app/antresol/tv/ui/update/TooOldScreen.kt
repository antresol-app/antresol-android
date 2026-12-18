package app.antresol.tv.ui.update

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Text
import app.antresol.tv.ui.components.PillButton
import app.antresol.tv.ui.components.PillStyle
import app.antresol.ui.R
import app.antresol.ui.components.LogoTile
import app.antresol.ui.theme.Antresol
import app.antresol.ui.theme.AntresolColors

/** Test tags of [TooOldScreen]. */
object TooOldTags {
    const val SCREEN = "too-old"
    const val OPEN = "too-old/open"
}

/**
 * «Обновите Антресоль»: the server no longer serves this app's level, so nothing else is shown. One pill, focused at once:
 * «Открыть Google Play» (or «Открыть GitHub» for an install not from Play, [fromPlay] false). Back leaves the app.
 */
@Composable
fun TooOldScreen(fromPlay: Boolean, onOpen: () -> Unit, onBack: () -> Unit, modifier: Modifier = Modifier) {
    val focus = remember { FocusRequester() }
    BackHandler(onBack = onBack)
    Column(
        modifier = modifier
            .fillMaxSize()
            .background(AntresolColors.Background)
            .padding(48.dp)
            .testTag(TooOldTags.SCREEN),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        LogoTile(size = 96.dp)
        Spacer(Modifier.height(32.dp))
        Text(
            stringResource(R.string.too_old_title),
            style = Antresol.typography.pageTitle,
            color = AntresolColors.Label,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(12.dp))
        Text(
            stringResource(R.string.too_old_detail),
            style = Antresol.typography.body,
            color = AntresolColors.LabelSecondary,
            textAlign = TextAlign.Center,
            modifier = Modifier.widthIn(max = 560.dp),
        )
        Spacer(Modifier.height(36.dp))
        PillButton(
            text = stringResource(if (fromPlay) R.string.too_old_open_play else R.string.too_old_open_github),
            onClick = onOpen,
            style = PillStyle.Primary,
            modifier = Modifier.focusRequester(focus).testTag(TooOldTags.OPEN),
        )
    }
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
}
