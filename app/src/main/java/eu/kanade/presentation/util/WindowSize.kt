package eu.kanade.presentation.util

import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.ui.platform.LocalConfiguration
import eu.kanade.tachiyomi.util.system.isTabletUi
import tachiyomi.presentation.core.components.adaptive.LocalInkCurlWindowState

@Composable
@ReadOnlyComposable
fun isTabletUi(): Boolean {
    val windowState = LocalInkCurlWindowState.current
    return if (windowState.isProvided) {
        windowState.canShowTwoPane
    } else {
        LocalConfiguration.current.isTabletUi()
    }
}
