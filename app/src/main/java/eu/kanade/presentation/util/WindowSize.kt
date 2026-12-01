package eu.kanade.presentation.util

import android.app.Activity
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.DpRect
import androidx.compose.ui.unit.DpSize
import androidx.window.layout.FoldingFeature
import androidx.window.layout.WindowInfoTracker
import androidx.window.layout.WindowLayoutInfo
import androidx.window.layout.WindowMetricsCalculator
import eu.kanade.domain.ui.model.TabletUiMode
import eu.kanade.tachiyomi.util.system.isTabletUi
import tachiyomi.presentation.core.components.adaptive.FoldPosture
import tachiyomi.presentation.core.components.adaptive.InkCurlWindowState
import tachiyomi.presentation.core.components.adaptive.LocalInkCurlWindowState
import tachiyomi.presentation.core.components.adaptive.TabletLayoutOverride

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

@Composable
fun ProvideInkCurlWindowState(
    activity: Activity,
    tabletUiMode: TabletUiMode,
    content: @Composable () -> Unit,
) {
    val configuration = LocalConfiguration.current
    val density = LocalDensity.current

    val layoutInfo by produceState<WindowLayoutInfo?>(initialValue = null, key1 = activity) {
        WindowInfoTracker.getOrCreate(activity)
            .windowLayoutInfo(activity)
            .collect { value = it }
    }

    val windowState = remember(configuration, density, layoutInfo, tabletUiMode) {
        val bounds = WindowMetricsCalculator.getOrCreate()
            .computeCurrentWindowMetrics(activity)
            .bounds
        val windowSize = with(density) {
            DpSize(bounds.width().toDp(), bounds.height().toDp())
        }

        val foldingFeature = layoutInfo?.displayFeatures
            ?.filterIsInstance<FoldingFeature>()
            ?.firstOrNull()

        val posture = when {
            foldingFeature == null -> FoldPosture.FLAT
            foldingFeature.state == FoldingFeature.State.HALF_OPENED &&
                foldingFeature.orientation == FoldingFeature.Orientation.VERTICAL -> FoldPosture.BOOK
            foldingFeature.state == FoldingFeature.State.HALF_OPENED &&
                foldingFeature.orientation == FoldingFeature.Orientation.HORIZONTAL -> FoldPosture.TABLETOP
            else -> FoldPosture.FLAT
        }

        val hingeBounds = foldingFeature?.bounds?.let { rect ->
            with(density) {
                DpRect(
                    left = rect.left.toDp(),
                    top = rect.top.toDp(),
                    right = rect.right.toDp(),
                    bottom = rect.bottom.toDp(),
                )
            }
        }

        val override = when (tabletUiMode) {
            TabletUiMode.AUTOMATIC -> TabletLayoutOverride.AUTOMATIC
            TabletUiMode.ALWAYS -> TabletLayoutOverride.ALWAYS
            TabletUiMode.LANDSCAPE -> TabletLayoutOverride.LANDSCAPE
            TabletUiMode.NEVER -> TabletLayoutOverride.NEVER
        }

        InkCurlWindowState.resolve(
            windowSize = windowSize,
            posture = posture,
            hingeBoundsInWindow = hingeBounds,
            isSeparatingHinge = foldingFeature?.isSeparating == true,
            tabletLayoutOverride = override,
        )
    }

    CompositionLocalProvider(
        LocalInkCurlWindowState provides windowState,
        content = content,
    )
}
