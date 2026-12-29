package eu.kanade.tachiyomi.ui.home

import androidx.compose.ui.Alignment

enum class FloatingNavPlacement {
    BOTTOM_CENTER,
    BOTTOM_START,
    BOTTOM_END,
}

data class FloatingNavResolvedState(
    val isVisible: Boolean,
    val isWideDockable: Boolean,
    val isCollapsedPill: Boolean,
    val placement: FloatingNavPlacement,
) {
    val alignment: Alignment
        get() = when (placement) {
            FloatingNavPlacement.BOTTOM_CENTER -> Alignment.BottomCenter
            FloatingNavPlacement.BOTTOM_START -> Alignment.BottomStart
            FloatingNavPlacement.BOTTOM_END -> Alignment.BottomEnd
        }
}

/**
 * Pure layout & state policy for InkCurl's dockable floating glass navigation pill.
 *
 * - On compact / folded viewports (< 600dp), centers at the bottom as a full 5-destination
 *   pill (wrapping rows when needed) so all five short labels ("Library", "Updates", "History", "New Stories", "More")
 *   remain directly reachable.
 * - On wide / unfolded foldable & tablet viewports (>= 600dp), docks to the bottom corner
 *   on the owner's persisted holding side (`dockEnd = true` -> bottom-right, `false` ->
 *   bottom-left), and supports collapsing to a compact corner pill or expanding to the full
 *   5-destination bar.
 * - Hides cleanly whenever a screen requests bottom action-bar space (e.g. multi-select).
 */
object FloatingNavPolicy {
    const val WIDE_DOCK_BREAKPOINT_DP = 600f

    /**
     * Keep all destinations visible, balancing into additional rows only
     * when the actual compact content width or font scale demands it.
     * Each cell has at least a 48dp target whenever the viewport permits.
     */
    fun compactRowSizes(availableWidthDp: Float, fontScale: Float, itemCount: Int): List<Int> {
        if (itemCount <= 0) return emptyList()
        val preferredCellWidth = 48f * fontScale.coerceAtLeast(1f)
        val gap = 2f
        val columns = ((availableWidthDp + gap) / (preferredCellWidth + gap)).toInt().coerceIn(1, itemCount)
        val rowCount = (itemCount - 1) / columns + 1
        val baseSize = itemCount / rowCount
        val extra = itemCount % rowCount
        return List(rowCount) { index -> baseSize + if (index < extra) 1 else 0 }
    }

    /**
     * Hold the extra dock inset through enter/exit and interrupted animations;
     * once every surface is fully hidden, the caller leaves only system insets.
     */
    fun isSurfaceOccupyingSpace(currentVisible: Boolean, targetVisible: Boolean, idle: Boolean): Boolean =
        currentVisible || targetVisible || !idle

    /** Selection and modal overlays retain their pre-existing immediate release. */
    fun reservesBottomSpace(
        requestedVisible: Boolean,
        modalOverlayVisible: Boolean,
        dockVisibleOrTransitioning: Boolean,
    ): Boolean = requestedVisible && !modalOverlayVisible && dockVisibleOrTransitioning

    fun resolve(
        availableWidthDp: Float,
        dockEnd: Boolean,
        collapsedPreference: Boolean,
        requestedVisible: Boolean,
    ): FloatingNavResolvedState {
        val isWide = availableWidthDp >= WIDE_DOCK_BREAKPOINT_DP
        val placement = when {
            !isWide -> FloatingNavPlacement.BOTTOM_CENTER
            dockEnd -> FloatingNavPlacement.BOTTOM_END
            else -> FloatingNavPlacement.BOTTOM_START
        }
        return FloatingNavResolvedState(
            isVisible = requestedVisible,
            isWideDockable = isWide,
            isCollapsedPill = isWide && collapsedPreference,
            placement = placement,
        )
    }
}
