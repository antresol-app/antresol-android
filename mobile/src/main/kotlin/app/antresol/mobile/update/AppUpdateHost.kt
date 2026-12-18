package app.antresol.mobile.update

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.lifecycle.compose.LifecycleResumeEffect

/**
 * Put once in an activity's content: gives [model] the launcher of Play's update screens and asks Play on each return
 * to the app. Draws nothing.
 */
@Composable
fun AppUpdateHost(model: AppUpdateModel) {
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { result ->
        model.onFlowResult(result.resultCode)
    }
    LifecycleResumeEffect(model, launcher) {
        model.onForeground(launcher)
        onPauseOrDispose { model.onBackground(launcher) }
    }
}
