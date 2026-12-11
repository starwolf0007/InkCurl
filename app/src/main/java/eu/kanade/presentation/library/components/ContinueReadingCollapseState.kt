package eu.kanade.presentation.library.components

const val CONTINUE_COLLAPSE_THRESHOLD_DP = 48f
const val CONTINUE_EXPAND_HYSTERESIS_DP = 16f

/**
 * Pure state calculation for Continue Reading scroll-collapse with hysteresis.
 */
fun computeContinueReadingCollapsed(
    firstVisibleItemIndex: Int,
    firstVisibleItemScrollOffsetPx: Int,
    collapseThresholdPx: Int,
    expandThresholdPx: Int,
    previouslyCollapsed: Boolean,
    manualOverride: Boolean?,
    itemCount: Int,
    selectionMode: Boolean,
): Boolean {
    if (itemCount <= 0 || selectionMode) return false
    if (manualOverride != null) return manualOverride

    if (!previouslyCollapsed &&
        (firstVisibleItemIndex > 0 || firstVisibleItemScrollOffsetPx >= collapseThresholdPx)
    ) {
        return true
    }

    if (previouslyCollapsed &&
        firstVisibleItemIndex == 0 &&
        firstVisibleItemScrollOffsetPx < expandThresholdPx
    ) {
        return false
    }

    return previouslyCollapsed
}

/**
 * Clears a manual `Mini boxes` collapse only after the user has scrolled away
 * and later scrolled all the way back to the top.
 */
fun shouldClearManualCollapseOnReturnToTop(
    firstVisibleItemIndex: Int,
    firstVisibleItemScrollOffsetPx: Int,
    expandThresholdPx: Int,
    wasScrolledAway: Boolean,
): Boolean {
    return wasScrolledAway &&
        firstVisibleItemIndex == 0 &&
        firstVisibleItemScrollOffsetPx < expandThresholdPx
}
