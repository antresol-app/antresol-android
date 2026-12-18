package app.antresol.mobile.ui.home

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import app.antresol.mobile.ui.components.AccentPillButton
import app.antresol.mobile.ui.components.GlassPillButton
import app.antresol.mobile.ui.components.PageGutter
import app.antresol.ui.R
import app.antresol.ui.components.ProgressBar
import app.antresol.ui.theme.Antresol
import app.antresol.ui.theme.AntresolColors
import app.antresol.ui.theme.AntresolShapes
import app.antresol.ui.update.UpdateBanner

/** Test tags of [UpdateBannerCard]. */
object UpdateBannerTags {
    const val BANNER = "update-banner"
    const val UPDATE = "update-now"
    const val LATER = "update-later"
    const val RESTART = "update-restart"
    const val PROGRESS = "update-progress"
}

/**
 * «Доступно обновление» [Обновить] [Позже] on Home (Google Play's in-app updates), the glass card of the app's banners;
 * then «Загружается обновление…» with its bar, then «Обновление загружено» [Перезапустить]. Draws nothing when hidden.
 */
@Composable
fun UpdateBannerCard(
    state: UpdateBanner,
    onUpdate: () -> Unit,
    onLater: () -> Unit,
    onRestart: () -> Unit,
    modifier: Modifier = Modifier,
) {
    if (state == UpdateBanner.Hidden) return
    Column(
        modifier = modifier
            .padding(horizontal = PageGutter, vertical = 8.dp)
            .fillMaxWidth()
            .background(AntresolColors.Glass, AntresolShapes.card)
            .border(1.dp, AntresolColors.GlassBorder, AntresolShapes.card)
            .padding(14.dp)
            .testTag(UpdateBannerTags.BANNER)
            .semantics { liveRegion = LiveRegionMode.Polite },
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        when (state) {
            is UpdateBanner.Available -> {
                Texts(
                    stringResource(R.string.update_available),
                    stringResource(if (state.required) R.string.update_required_detail else R.string.update_available_detail),
                )
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    AccentPillButton(stringResource(R.string.update_now), onUpdate, Modifier.weight(1f).testTag(UpdateBannerTags.UPDATE))
                    if (!state.required) {
                        GlassPillButton(stringResource(R.string.update_later), onLater, Modifier.weight(1f).testTag(UpdateBannerTags.LATER))
                    }
                }
            }
            is UpdateBanner.Downloading -> {
                val percent = state.fraction?.let { (it * 100).toInt() }
                Texts(
                    if (percent != null) stringResource(R.string.update_downloading_percent, percent) else stringResource(R.string.update_downloading),
                    null,
                )
                ProgressBar(state.fraction ?: 0f, Modifier.testTag(UpdateBannerTags.PROGRESS))
            }
            UpdateBanner.Downloaded -> {
                Texts(stringResource(R.string.update_downloaded), stringResource(R.string.update_downloaded_detail))
                AccentPillButton(stringResource(R.string.update_restart), onRestart, Modifier.fillMaxWidth().testTag(UpdateBannerTags.RESTART))
            }
            UpdateBanner.Hidden -> Unit
        }
    }
}

@Composable
private fun Texts(title: String, detail: String?) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(title, style = Antresol.typography.bodyEmphasis, color = AntresolColors.Label)
        if (detail != null) Text(detail, style = Antresol.typography.caption, color = AntresolColors.LabelSecondary)
    }
}
