package eu.kanade.tachiyomi.ui.library

import androidx.activity.compose.LocalActivity
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.unit.DpRect
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.window.layout.FoldingFeature
import androidx.window.layout.WindowInfoTracker
import eu.kanade.tachiyomi.data.library.LibraryPosture
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import tachiyomi.presentation.core.components.adaptive.FoldPosture
import tachiyomi.presentation.core.components.adaptive.InkCurlWindowState
import tachiyomi.presentation.core.components.adaptive.WindowWidthClass

@Composable
fun currentLibraryWindowState(): InkCurlWindowState {
    val activity = LocalActivity.current
    val folds = remember(activity) {
        if (activity == null) {
            flowOf(null)
        } else {
            WindowInfoTracker.getOrCreate(activity).windowLayoutInfo(activity).map { info ->
                val features = info.displayFeatures.filterIsInstance<FoldingFeature>()
                features.firstOrNull { it.isSeparating } ?: features.firstOrNull()
            }
        }
    }
    val fold by folds.collectAsStateWithLifecycle(initialValue = null)
    val size = LocalWindowInfo.current.containerSize
    val configuration = LocalConfiguration.current
    val density = LocalDensity.current
    val sizeDp = if (size.width > 0 && size.height > 0) {
        with(density) { DpSize(size.width.toDp(), size.height.toDp()) }
    } else {
        DpSize(configuration.screenWidthDp.dp, configuration.screenHeightDp.dp)
    }
    val hinge = fold?.bounds?.let { bounds ->
        with(density) { DpRect(bounds.left.toDp(), bounds.top.toDp(), bounds.right.toDp(), bounds.bottom.toDp()) }
    }
    val posture = when {
        fold?.state != FoldingFeature.State.HALF_OPENED -> FoldPosture.FLAT
        fold?.orientation == FoldingFeature.Orientation.VERTICAL -> FoldPosture.BOOK
        else -> FoldPosture.TABLETOP
    }

    return InkCurlWindowState.resolve(sizeDp, posture, hinge, fold?.isSeparating == true)
}

fun InkCurlWindowState.libraryPosture(): LibraryPosture {
    val width = windowSize.width.value
    val height = windowSize.height.value
    val widthToHeight = width / height
    return when {
        isSeparatingHinge || (widthClass != WindowWidthClass.COMPACT && widthToHeight in 0.83f..1.20f) ->
            LibraryPosture.InnerSquare
        !isLandscape && widthClass != WindowWidthClass.COMPACT -> LibraryPosture.TabletPortrait
        isLandscape && windowSize.height >= InkCurlWindowState.MEDIUM_WIDTH_BREAKPOINT -> LibraryPosture.TabletLandscape
        widthClass == WindowWidthClass.COMPACT && widthToHeight <= 0.46f -> LibraryPosture.CoverNarrow
        else -> LibraryPosture.StandardPhone
    }
}
