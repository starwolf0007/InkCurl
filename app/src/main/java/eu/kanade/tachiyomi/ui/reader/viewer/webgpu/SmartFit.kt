package eu.kanade.tachiyomi.ui.reader.viewer.webgpu

import tachiyomi.presentation.core.components.adaptive.InkCurlWindowState
import tachiyomi.presentation.core.components.adaptive.WindowWidthClass

/**
 * Stretch slice 1: the folded-vertical gate and the Smart fit / Stretch maths.
 *
 * Pure functions over plain numbers (and the pure [InkCurlWindowState] value type), so the
 * behaviour Bryan approved in the prototype - a page that fills more of a folded phone's
 * tall screen instead of sitting letterboxed - is unit-testable without a device.
 */

/**
 * "Folded vertical" = a portrait window narrower than the dual-page threshold.
 *
 * The brief's alternative (posture != FLAT) was rejected: the primary case is the Razr's
 * COVER screen (about 412dp wide, portrait), where no hinge is in play and the posture
 * reports FLAT - a posture condition would disable the feature exactly where it is wanted.
 * Width < 600dp is also exactly the boundary [WebGpuViewer]'s UNFOLDED dual-page mode
 * already uses, so stretch and spreads can never fight over the same window: below it a
 * single page gets the stretch treatment, at or above it the spread path owns the layout.
 */
object FoldedVerticalGate {

    fun isFoldedVertical(state: InkCurlWindowState): Boolean =
        !state.isLandscape && state.widthClass == WindowWidthClass.COMPACT
}

object SmartFitMath {

    /** Hard cap on vertical distortion - beyond 2x a page is a funhouse mirror, not a fit. */
    const val MAX_STRETCH_Y = 2f

    /**
     * Stretch (stored scale type 2), the classic viewer's meaning: uniform cover - the
     * larger of fit-width / fit-height, so the page fills the viewport on both axes and
     * the overflow on the long axis crops (pannable via the page's normal bounds).
     */
    fun coverScale(pageWidth: Float, pageHeight: Float, viewWidth: Float, viewHeight: Float): Float {
        if (pageWidth <= 0f || pageHeight <= 0f || viewWidth <= 0f || viewHeight <= 0f) return 1f
        return maxOf(viewWidth / pageWidth, viewHeight / pageHeight)
    }

    /** Fit-width scale - Smart fit's horizontal axis, and the base [smartStretchY] divides by. */
    fun fitWidthScale(pageWidth: Float, viewWidth: Float): Float {
        if (pageWidth <= 0f || viewWidth <= 0f) return 1f
        return viewWidth / pageWidth
    }

    /**
     * Smart fit (stored scale type 6): the extra vertical scale, on top of fit-width, that
     * makes the page cover [fillPercent]% of the viewport height.
     *
     * Never squashes (result >= 1: a page already covering the target at fit-width keeps its
     * shape), never stretches past a full anisotropic fill of the viewport height, and never
     * past [MAX_STRETCH_Y]. At 80% on the folded Razr geometry this lands around 1.3x.
     */
    fun smartStretchY(
        pageWidth: Float,
        pageHeight: Float,
        viewWidth: Float,
        viewHeight: Float,
        fillPercent: Int,
    ): Float {
        if (pageWidth <= 0f || pageHeight <= 0f || viewWidth <= 0f || viewHeight <= 0f) return 1f
        val fitW = viewWidth / pageWidth
        val fitH = viewHeight / pageHeight
        val targetHeight = fillPercent.coerceIn(0, 100) / 100f * viewHeight
        val stretch = (targetHeight / pageHeight) / fitW
        // The full-fill ratio is below 1 for a page taller than the viewport at fit-width -
        // it already over-covers, so the ceiling floors at 1 (no stretch) rather than
        // forming an empty range.
        val ceiling = maxOf(1f, minOf(fitH / fitW, MAX_STRETCH_Y))
        return stretch.coerceIn(1f, ceiling)
    }
}
