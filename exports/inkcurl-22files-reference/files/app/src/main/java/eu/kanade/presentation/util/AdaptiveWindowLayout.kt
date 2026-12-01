package eu.kanade.presentation.util

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.window.layout.FoldingFeature
import androidx.window.layout.WindowInfoTracker
import eu.kanade.domain.ui.model.TabletUiMode
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map

enum class WindowWidthBand {
    Compact,
    Medium,
    Expanded,
}

enum class WindowHeightBand {
    Compact,
    Medium,
    Expanded,
}

@Immutable
sealed interface FoldPosture {
    data object Flat : FoldPosture

    /** Vertical fold crease (e.g., Motorola Razr Fold partially unfolded in book posture). */
    data class Book(
        val hingeLeftDp: Int,
        val hingeWidthDp: Int,
        val isSeparating: Boolean,
    ) : FoldPosture

    /** Horizontal fold crease (tabletop posture). */
    data class Tabletop(
        val hingeTopDp: Int,
        val hingeHeightDp: Int,
        val isSeparating: Boolean,
    ) : FoldPosture
}

/**
 * Pure, live window & fold-posture metrics driving adaptive layouts across:
 * - Motorola Razr Fold narrow outer cover display (~340-412dp)
 * - Motorola Razr Fold unfolded inner display (~700-840dp, flat or book posture)
 * - TCL NXTPAPER tablets (~840-1280dp, portrait or landscape)
 * - Conventional phones and multi-window split-screen resizing.
 *
 * All layout math is pure Kotlin so it can be deterministically verified by JVM unit tests
 * without relying on static `smallestScreenWidthDp`.
 */
@Immutable
data class AdaptiveWindowLayout(
    val widthDp: Int,
    val heightDp: Int,
    val widthBand: WindowWidthBand,
    val heightBand: WindowHeightBand,
    val foldPosture: FoldPosture,
    val useNavigationRail: Boolean,
) {
    /** Narrow cover-screen or narrow split-screen pane (< 380dp). */
    val isNarrowOuter: Boolean
        get() = widthDp < 380

    /** Live content width after accounting for the NavigationRail when shown. */
    val contentWidthDp: Int
        get() = (widthDp - if (useNavigationRail) NAV_RAIL_WIDTH_DP else 0).coerceAtLeast(240)

    /** Horizontal content padding scaled calmly from narrow outer screen to wide tablet. */
    val horizontalPaddingDp: Int
        get() = when {
            contentWidthDp < 380 -> 12
            contentWidthDp < 600 -> 16
            contentWidthDp < 900 -> 20
            else -> 28
        }

    val horizontalPadding: Dp
        get() = horizontalPaddingDp.dp

    /** True when horizontal space or a vertical fold supports a balanced side-by-side layout. */
    val supportsTwoPane: Boolean
        get() = when (foldPosture) {
            is FoldPosture.Book -> contentWidthDp >= 520
            else -> contentWidthDp >= 640
        }

    /** Gap placed between left and right panes so content never sits on a physical fold crease. */
    val paneGapDp: Int
        get() = when (foldPosture) {
            is FoldPosture.Book -> maxOf(24, foldPosture.hingeWidthDp + 16)
            else -> if (contentWidthDp >= 900) 24 else 16
        }

    /**
     * Computes balanced cover grid column count for Library Home so covers stay natural and
     * scannable from 340dp Razr Fold outer screen up to 1280dp NXTPAPER tablets.
     *
     * When [explicitUserColumns] is non-null and > 0 (meaning the user manually configured a
     * column count in Library settings), that explicit preference is respected.
     */
    fun libraryGridColumns(explicitUserColumns: Int? = null): Int {
        if (explicitUserColumns != null && explicitUserColumns > 0) {
            return explicitUserColumns.coerceIn(2, 8)
        }
        return when {
            contentWidthDp < 480 -> 2
            contentWidthDp < 680 -> 3
            contentWidthDp < 920 -> 4
            contentWidthDp < 1180 -> 5
            else -> 6
        }
    }

    /** Column count for configured source cards on Get New Stories. */
    val sourceGridColumns: Int
        get() = when {
            supportsTwoPane -> 1 // Inside left pane of two-pane discovery
            contentWidthDp >= 520 -> 2
            else -> 1
        }

    /** Card width for horizontal search-result rails on Get New Stories. */
    val searchResultCardWidthDp: Int
        get() = when {
            isNarrowOuter -> 112
            contentWidthDp < 600 -> 124
            contentWidthDp < 900 -> 136
            else -> 148
        }

    /** Card width for secondary Continue Reading rail cards on Compact screens. */
    val continueRailCardWidthDp: Int
        get() = when {
            isNarrowOuter -> 126
            contentWidthDp < 600 -> 140
            else -> 154
        }

    /** Max readable line measure for empty-state / onboarding guides. */
    val maxGuideWidthDp: Int
        get() = if (supportsTwoPane) 920 else 520

    companion object {
        const val NAV_RAIL_WIDTH_DP = 80

        fun fromDimensions(
            widthDp: Int,
            heightDp: Int,
            foldPosture: FoldPosture = FoldPosture.Flat,
            tabletUiMode: TabletUiMode = TabletUiMode.AUTOMATIC,
        ): AdaptiveWindowLayout {
            val safeWidth = widthDp.coerceAtLeast(1)
            val safeHeight = heightDp.coerceAtLeast(1)
            val widthBand = when {
                safeWidth < 600 -> WindowWidthBand.Compact
                safeWidth < 840 -> WindowWidthBand.Medium
                else -> WindowWidthBand.Expanded
            }
            val heightBand = when {
                safeHeight < 480 -> WindowHeightBand.Compact
                safeHeight < 900 -> WindowHeightBand.Medium
                else -> WindowHeightBand.Expanded
            }
            val useNavigationRail = resolveNavigationRail(
                widthDp = safeWidth,
                heightDp = safeHeight,
                widthBand = widthBand,
                foldPosture = foldPosture,
                tabletUiMode = tabletUiMode,
            )
            return AdaptiveWindowLayout(
                widthDp = safeWidth,
                heightDp = safeHeight,
                widthBand = widthBand,
                heightBand = heightBand,
                foldPosture = foldPosture,
                useNavigationRail = useNavigationRail,
            )
        }

        fun resolveNavigationRail(
            widthDp: Int,
            heightDp: Int,
            widthBand: WindowWidthBand,
            foldPosture: FoldPosture,
            tabletUiMode: TabletUiMode,
        ): Boolean {
            return when (tabletUiMode) {
                TabletUiMode.ALWAYS -> true
                TabletUiMode.NEVER -> false
                TabletUiMode.LANDSCAPE -> widthDp > heightDp && widthDp >= 560
                TabletUiMode.AUTOMATIC -> {
                    widthBand != WindowWidthBand.Compact ||
                        (foldPosture is FoldPosture.Book && widthDp >= 560)
                }
            }
        }
    }
}

@Composable
fun rememberAdaptiveWindowLayout(
    tabletUiMode: TabletUiMode = TabletUiMode.AUTOMATIC,
): AdaptiveWindowLayout {
    val density = LocalDensity.current
    val configuration = LocalConfiguration.current
    val windowInfo = LocalWindowInfo.current
    val context = LocalContext.current

    val containerSize = windowInfo.containerSize
    val widthDp = if (containerSize.width > 0) {
        with(density) { containerSize.width.toDp().value.toInt() }
    } else {
        configuration.screenWidthDp
    }
    val heightDp = if (containerSize.height > 0) {
        with(density) { containerSize.height.toDp().value.toInt() }
    } else {
        configuration.screenHeightDp
    }

    val activity = remember(context) { context.findActivity() }
    val foldPosture by produceState<FoldPosture>(initialValue = FoldPosture.Flat, activity, density) {
        if (activity == null) {
            value = FoldPosture.Flat
            return@produceState
        }
        runCatching {
            WindowInfoTracker.getOrCreate(activity)
                .windowLayoutInfo(activity)
                .map { info ->
                    val feature = info.displayFeatures
                        .filterIsInstance<FoldingFeature>()
                        .firstOrNull()
                    feature?.toFoldPosture(density.density) ?: FoldPosture.Flat
                }
                .catch { emit(FoldPosture.Flat) }
                .collect { value = it }
        }.onFailure {
            value = FoldPosture.Flat
        }
    }

    return remember(widthDp, heightDp, foldPosture, tabletUiMode) {
        AdaptiveWindowLayout.fromDimensions(
            widthDp = widthDp,
            heightDp = heightDp,
            foldPosture = foldPosture,
            tabletUiMode = tabletUiMode,
        )
    }
}

internal fun FoldingFeature.toFoldPosture(density: Float): FoldPosture {
    val safeDensity = density.coerceAtLeast(1f)
    val isHalfOpenedOrSeparating = state == FoldingFeature.State.HALF_OPENED || isSeparating
    if (!isHalfOpenedOrSeparating) {
        return FoldPosture.Flat
    }
    return when (orientation) {
        FoldingFeature.Orientation.VERTICAL -> FoldPosture.Book(
            hingeLeftDp = (bounds.left / safeDensity).toInt(),
            hingeWidthDp = (bounds.width() / safeDensity).toInt(),
            isSeparating = isSeparating,
        )
        FoldingFeature.Orientation.HORIZONTAL -> FoldPosture.Tabletop(
            hingeTopDp = (bounds.top / safeDensity).toInt(),
            hingeHeightDp = (bounds.height() / safeDensity).toInt(),
            isSeparating = isSeparating,
        )
        else -> FoldPosture.Flat
    }
}

private tailrec fun Context.findActivity(): Activity? {
    return when (this) {
        is Activity -> this
        is ContextWrapper -> baseContext.findActivity()
        else -> null
    }
}
