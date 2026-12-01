package eu.kanade.presentation.util

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.platform.LocalContext
import eu.kanade.domain.ui.model.TabletUiMode
import kotlinx.coroutines.flow.collectLatest
import mihon.app.di.appGraph

@Composable
fun rememberTabletUiMode(): TabletUiMode {
    val context = LocalContext.current
    val mode by produceState(initialValue = TabletUiMode.AUTOMATIC, context) {
        runCatching {
            context.appGraph.uiPreferences.tabletUiMode.changes()
                .collectLatest { value = it }
        }
    }
    return mode
}

@Composable
fun isTabletUi(): Boolean {
    val tabletUiMode = rememberTabletUiMode()
    return rememberAdaptiveWindowLayout(tabletUiMode = tabletUiMode).useNavigationRail
}
