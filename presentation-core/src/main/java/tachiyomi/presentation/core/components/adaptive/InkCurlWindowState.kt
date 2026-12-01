package tachiyomi.presentation.core.components.adaptive

import androidx.compose.runtime.Immutable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpRect
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.height
import androidx.compose.ui.unit.width

enum class WindowWidthClass {
    COMPACT,
    MEDIUM,
    EXPANDED,
}

enum class WindowHeightClass {
    COMPACT,
    MEDIUM,
    EXPANDED,
}

enum class FoldPosture {
    FLAT,
    BOOK,
    TABLETOP,
}

enum class TabletLayoutOverride {
    AUTOMATIC,
    ALWAYS,
    LANDSCAPE,
    NEVER,
}

/**
 * Live adaptive window state for InkCurl's foldable-first and tablet-first UI.
 *
 * Tracks actual window dimensions (accurate in split-screen and freeform multi-window),
 * folding posture and physical hinge bounds from Jetpack WindowManager, and the user's
 * explicit tablet layout preference without mutating `smallestScreenWidthDp`.
 */
@Immutable
data class InkCurlWindowState(
    val windowSize: DpSize,
    val widthClass: WindowWidthClass,
    val heightClass: WindowHeightClass,
    val posture: FoldPosture = FoldPosture.FLAT,
    val hingeBoundsInWindow: DpRect? = null,
    val isSeparatingHinge: Boolean = false,
    val tabletLayoutOverride: TabletLayoutOverride = TabletLayoutOverride.AUTOMATIC,
    val isProvided: Boolean = false,
) {
    val isLandscape: Boolean
        get() = windowSize.width > windowSize.height

    val useExpandedLayout: Boolean
        get() = when (tabletLayoutOverride) {
            TabletLayoutOverride.ALWAYS -> true
            TabletLayoutOverride.NEVER -> false
            TabletLayoutOverride.LANDSCAPE -> isLandscape && widthClass != WindowWidthClass.COMPACT
            TabletLayoutOverride.AUTOMATIC -> widthClass != WindowWidthClass.COMPACT
        }

    /**
     * Two-pane layouts require both expanded layout eligibility and at least 600dp of live
     * window width so split-screen panes on tablets and foldables collapse gracefully.
     */
    val canShowTwoPane: Boolean
        get() = useExpandedLayout && windowSize.width >= MEDIUM_WIDTH_BREAKPOINT

    val hasVerticalHinge: Boolean
        get() {
            val hinge = hingeBoundsInWindow ?: return false
            return hinge.height > hinge.width &&
                hinge.left >= MIN_HINGE_PANE_WIDTH &&
                (windowSize.width - hinge.right) >= MIN_HINGE_PANE_WIDTH
        }

    val recommendedHorizontalPadding: Dp
        get() = when (widthClass) {
            WindowWidthClass.COMPACT -> 12.dp
            WindowWidthClass.MEDIUM -> 20.dp
            WindowWidthClass.EXPANDED -> 28.dp
        }

    val continueReadingCardWidth: Dp
        get() = when (widthClass) {
            WindowWidthClass.COMPACT -> 148.dp
            WindowWidthClass.MEDIUM -> 168.dp
            WindowWidthClass.EXPANDED -> 184.dp
        }

    companion object {
        val MEDIUM_WIDTH_BREAKPOINT = 600.dp
        val EXPANDED_WIDTH_BREAKPOINT = 840.dp
        val MEDIUM_HEIGHT_BREAKPOINT = 480.dp
        val EXPANDED_HEIGHT_BREAKPOINT = 900.dp
        val MIN_HINGE_PANE_WIDTH = 240.dp

        val Default = InkCurlWindowState(
            windowSize = DpSize(412.dp, 915.dp),
            widthClass = WindowWidthClass.COMPACT,
            heightClass = WindowHeightClass.EXPANDED,
            isProvided = false,
        )

        fun resolve(
            windowSize: DpSize,
            posture: FoldPosture = FoldPosture.FLAT,
            hingeBoundsInWindow: DpRect? = null,
            isSeparatingHinge: Boolean = false,
            tabletLayoutOverride: TabletLayoutOverride = TabletLayoutOverride.AUTOMATIC,
        ): InkCurlWindowState {
            val widthClass = when {
                windowSize.width >= EXPANDED_WIDTH_BREAKPOINT -> WindowWidthClass.EXPANDED
                windowSize.width >= MEDIUM_WIDTH_BREAKPOINT -> WindowWidthClass.MEDIUM
                else -> WindowWidthClass.COMPACT
            }
            val heightClass = when {
                windowSize.height >= EXPANDED_HEIGHT_BREAKPOINT -> WindowHeightClass.EXPANDED
                windowSize.height >= MEDIUM_HEIGHT_BREAKPOINT -> WindowHeightClass.MEDIUM
                else -> WindowHeightClass.COMPACT
            }
            return InkCurlWindowState(
                windowSize = windowSize,
                widthClass = widthClass,
                heightClass = heightClass,
                posture = posture,
                hingeBoundsInWindow = hingeBoundsInWindow,
                isSeparatingHinge = isSeparatingHinge,
                tabletLayoutOverride = tabletLayoutOverride,
                isProvided = true,
            )
        }
    }
}

val LocalInkCurlWindowState = compositionLocalOf { InkCurlWindowState.Default }
