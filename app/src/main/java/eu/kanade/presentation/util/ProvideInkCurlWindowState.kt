package eu.kanade.presentation.util

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.DpRect
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.window.layout.FoldingFeature
import androidx.window.layout.WindowInfoTracker
import androidx.window.layout.WindowMetricsCalculator
import eu.kanade.domain.ui.model.TabletUiMode
import eu.kanade.presentation.theme.ProvideInkCurlEffects
import kotlinx.coroutines.flow.collectLatest
import mihon.app.di.appGraph
import tachiyomi.presentation.core.components.adaptive.FoldPosture
import tachiyomi.presentation.core.components.adaptive.InkCurlWindowState
import tachiyomi.presentation.core.components.adaptive.LocalInkCurlWindowState
import tachiyomi.presentation.core.components.adaptive.TabletLayoutOverride

@Composable
fun ProvideInkCurlWindowState(
    content: @Composable () -> Unit,
) {
    val context = LocalContext.current
    val activity = remember(context) { context.findActivity() }
    val configuration = LocalConfiguration.current
    val density = LocalDensity.current
    val uiPreferences = remember(context) { context.appGraph.uiPreferences }

    val tabletUiMode by produceState(initialValue = uiPreferences.tabletUiMode.get(), uiPreferences) {
        uiPreferences.tabletUiMode.changes().collectLatest { value = it }
    }
    val tabletOverride = when (tabletUiMode) {
        TabletUiMode.AUTOMATIC -> TabletLayoutOverride.AUTOMATIC
        TabletUiMode.ALWAYS -> TabletLayoutOverride.ALWAYS
        TabletUiMode.LANDSCAPE -> TabletLayoutOverride.LANDSCAPE
        TabletUiMode.NEVER -> TabletLayoutOverride.NEVER
    }

    val foldingFeature by produceState<FoldingFeature?>(initialValue = null, activity) {
        if (activity == null) {
            value = null
            return@produceState
        }
        WindowInfoTracker.getOrCreate(activity)
            .windowLayoutInfo(activity)
            .collectLatest { layoutInfo ->
                val features = layoutInfo.displayFeatures.filterIsInstance<FoldingFeature>()
                value = features.firstOrNull { it.isSeparating } ?: features.firstOrNull()
            }
    }

    val windowSize = remember(activity, configuration, density, foldingFeature) {
        val bounds = activity?.let {
            WindowMetricsCalculator.getOrCreate().computeCurrentWindowMetrics(it).bounds
        }
        if (bounds != null && bounds.width() > 0 && bounds.height() > 0) {
            with(density) {
                DpSize(bounds.width().toDp(), bounds.height().toDp())
            }
        } else {
            DpSize(configuration.screenWidthDp.dp, configuration.screenHeightDp.dp)
        }
    }

    val posture = when {
        foldingFeature?.state != FoldingFeature.State.HALF_OPENED -> FoldPosture.FLAT
        foldingFeature?.orientation == FoldingFeature.Orientation.VERTICAL -> FoldPosture.BOOK
        else -> FoldPosture.TABLETOP
    }
    val hingeBounds = foldingFeature?.bounds?.let { bounds ->
        with(density) {
            DpRect(
                left = bounds.left.toDp(),
                top = bounds.top.toDp(),
                right = bounds.right.toDp(),
                bottom = bounds.bottom.toDp(),
            )
        }
    }
    val isSeparatingHinge = foldingFeature?.isSeparating == true

    val windowState = remember(windowSize, posture, hingeBounds, isSeparatingHinge, tabletOverride) {
        InkCurlWindowState.resolve(
            windowSize = windowSize,
            posture = posture,
            hingeBoundsInWindow = hingeBounds,
            isSeparatingHinge = isSeparatingHinge,
            tabletLayoutOverride = tabletOverride,
        )
    }

    CompositionLocalProvider(
        LocalInkCurlWindowState provides windowState,
    ) {
        ProvideInkCurlEffects(content)
    }
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}
