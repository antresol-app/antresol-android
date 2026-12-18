package app.antresol.ui.update

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.LifecycleResumeEffect
import app.antresol.ui.R

/** The TV's version codes are the phone's plus this; the build number shown is the phone's. */
private const val TV_VERSION_CODE_OFFSET = 1_000_000

/** «Доступно обновление», with «(1.0.0 · 93)» when the release is known by name. */
@Composable
fun updateTitle(state: UpdateBanner.Available): String = state.versionName?.let {
    stringResource(R.string.update_available_version, it, state.versionCode % TV_VERSION_CODE_OFFSET)
} ?: stringResource(R.string.update_available)

/** The line under the title: an important update, a new version on Google Play, or on GitHub. */
@Composable
fun updateDetail(state: UpdateBanner.Available): String = stringResource(
    when {
        state.required -> R.string.update_required_detail
        state.fromGitHub -> R.string.update_available_detail_github
        else -> R.string.update_available_detail
    },
)

/** Put once in an activity's content: asks [model] on each return to the app. Draws nothing. */
@Composable
fun ServerUpdateHost(model: ServerUpdateModel) {
    LifecycleResumeEffect(model) {
        model.onForeground()
        onPauseOrDispose { }
    }
}
