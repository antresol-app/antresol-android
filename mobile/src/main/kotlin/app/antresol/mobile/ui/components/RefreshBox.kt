package app.antresol.mobile.ui.components

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.pulltorefresh.PullToRefreshDefaults
import androidx.compose.material3.pulltorefresh.rememberPullToRefreshState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import app.antresol.ui.theme.AntresolColors

/** Pull-to-refresh for a tab page, with the indicator below the status bar. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RefreshBox(
    refreshing: Boolean,
    onRefresh: () -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable BoxScope.() -> Unit,
) {
    val state = rememberPullToRefreshState()
    // A pull leaves the sign where it turns, and material3 puts it away only when [refreshing] changes: it does not when
    // the page refused the pull (a load already running) or the load ended before the next frame. So every pull is
    // followed here.
    var pulls by remember { mutableIntStateOf(0) }
    LaunchedEffect(pulls, refreshing) {
        if (pulls == 0 || refreshing) return@LaunchedEffect
        withFrameNanos {}
        state.animateToHidden()
    }
    PullToRefreshBox(
        isRefreshing = refreshing,
        onRefresh = {
            pulls++
            onRefresh()
        },
        state = state,
        modifier = modifier,
        indicator = {
            PullToRefreshDefaults.Indicator(
                state = state,
                isRefreshing = refreshing,
                containerColor = AntresolColors.BackgroundElevated,
                color = AntresolColors.Label,
                modifier = Modifier.align(Alignment.TopCenter).windowInsetsPadding(WindowInsets.statusBars),
            )
        },
    ) {
        Box(content = content)
    }
}
