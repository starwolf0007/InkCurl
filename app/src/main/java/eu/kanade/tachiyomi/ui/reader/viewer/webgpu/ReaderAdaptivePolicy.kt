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

    /**
     * Normalized [0, 1] x-coordinate of the physical vertical hinge centerline inside the
     * reader surface, or null when flat/hingeless or outside a reasonable center band.
     */
    fun normalizedHingeX(foldState: ReaderFoldState, surfaceWidthPx: Int): Float? {
        if (!foldState.hasVerticalHinge || surfaceWidthPx <= 0) return null
        val centerPx = (foldState.hingeLeftPx + foldState.hingeRightPx) * 0.5f
        val norm = centerPx / surfaceWidthPx.toFloat()
        return norm.takeIf { it in 0.25f..0.75f }
    }

    /**
     * Content-aware spread pairing check: verifies both that the two pages share a compatible
     * shape AND that pairing them in the current viewport will not overly shrink wide/square
     * artwork compared to single-page presentation.
     */
    fun shouldPairPageShapes(
        anchorAspect: Float,
        partnerAspect: Float,
        pairAspectTolerance: Float,
        viewportWidthPx: Int,
        viewportHeightPx: Int,
    ): Boolean {
        if (kotlin.math.abs(anchorAspect - partnerAspect) > pairAspectTolerance) return false
        if (anchorAspect >= WIDE_SINGLE_ASPECT || partnerAspect >= WIDE_SINGLE_ASPECT) return false
        if (viewportWidthPx > 0 && viewportHeightPx > 0) {
            val viewportAspect = viewportWidthPx.toFloat() / viewportHeightPx.toFloat()
            val combinedAspect = (anchorAspect + partnerAspect).coerceAtLeast(0.1f)
            if (viewportAspect / combinedAspect < MIN_PAIR_VIEWPORT_FIT_RATIO) return false
        }
        return true
    }

    private const val WIDE_SINGLE_ASPECT = 0.95f
    private const val MIN_PAIR_VIEWPORT_FIT_RATIO = 0.55f
}
