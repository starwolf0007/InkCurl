package eu.kanade.tachiyomi.ui.reader.viewer.webgpu

import eu.kanade.tachiyomi.ui.reader.setting.ReaderPreferences

/**
 * Snapshot of Jetpack WindowManager's [androidx.window.layout.FoldingFeature] for the active
 * reader window. Plain value type so [ReaderAdaptivePolicy] is 100% JVM-unit-testable.
 */
data class ReaderFoldState(
    val hasVerticalHinge: Boolean = false,
    val hasHorizontalHinge: Boolean = false,
    val isHalfOpened: Boolean = false,
    val isSeparating: Boolean = false,
    val hingeLeftPx: Int = 0,
    val hingeRightPx: Int = 0,
    val hingeWidthPx: Int = 0,
) {
    val isTabletopPosture: Boolean
        get() = hasHorizontalHinge && isHalfOpened

    val isBookPosture: Boolean
        get() = hasVerticalHinge && isHalfOpened

    companion object {
        val Flat = ReaderFoldState()
    }
}

/**
 * Pure, content- and fold-aware adaptive policy for [WebGpuViewer].
 *
 * Replaces the flat `widthDp >= 600` heuristic with live [ReaderFoldState] posture/hinge
 * sensing and split-screen aspect guarding, while always honoring explicit user overrides.
 */
object ReaderAdaptivePolicy {
    const val UNFOLDED_MIN_WIDTH_DP = 600f
    const val MIN_HINGE_PANE_WIDTH_DP = 240f
    const val MIN_DUAL_PAGE_ASPECT_RATIO = 0.72f

    fun shouldUseDualPage(
        mode: ReaderPreferences.DualPageView,
        isContinuous: Boolean,
        surfaceWidthPx: Int,
        surfaceHeightPx: Int,
        density: Float,
        fallbackScreenWidthDp: Int,
        foldState: ReaderFoldState,
    ): Boolean {
        if (isContinuous) return false
        return when (mode) {
            ReaderPreferences.DualPageView.NEVER -> false
            ReaderPreferences.DualPageView.ALWAYS -> true
            ReaderPreferences.DualPageView.UNFOLDED -> {
                if (foldState.isTabletopPosture) {
                    return false
                }
                val safeDensity = density.coerceAtLeast(0.5f)
                val widthDp = if (surfaceWidthPx > 0) {
                    surfaceWidthPx / safeDensity
                } else {
                    fallbackScreenWidthDp.toFloat()
                }
                if (foldState.hasVerticalHinge) {
                    if (surfaceWidthPx <= 0) return true
                    val leftDp = foldState.hingeLeftPx / safeDensity
                    val rightDp = (surfaceWidthPx - foldState.hingeRightPx) / safeDensity
                    return leftDp >= MIN_HINGE_PANE_WIDTH_DP && rightDp >= MIN_HINGE_PANE_WIDTH_DP
                }
                if (widthDp < UNFOLDED_MIN_WIDTH_DP) return false
                if (surfaceWidthPx > 0 && surfaceHeightPx > 0) {
                    val aspect = surfaceWidthPx.toFloat() / surfaceHeightPx.toFloat()
                    aspect >= MIN_DUAL_PAGE_ASPECT_RATIO
                } else {
                    true
                }
            }
            ReaderPreferences.DualPageView.WIDE -> {
                if (foldState.isTabletopPosture) return false
                surfaceWidthPx > 0 && surfaceHeightPx > 0 && surfaceWidthPx > surfaceHeightPx
            }
        }
    }
}
