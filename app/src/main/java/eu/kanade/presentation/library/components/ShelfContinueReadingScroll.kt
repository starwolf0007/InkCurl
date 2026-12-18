package eu.kanade.presentation.library.components

internal enum class ShelfContinueReadingMode {
    Expanded,
    AutoCollapsed,
    ManualCollapsed,
    ManualScrolledAway,
}

/**
 * React only to vertical scroll motion after the child consumes it. A layout clamp
 * from removing the deck is not evidence that the user came back to the top.
 */
internal fun updateShelfContinueReadingMode(
    mode: ShelfContinueReadingMode,
    offsetPx: Int,
    consumedY: Float,
    availableY: Float,
    collapseThresholdPx: Int,
    expandThresholdPx: Int,
): ShelfContinueReadingMode {
    val movedAway = consumedY < 0f && offsetPx >= collapseThresholdPx
    val returnedToTop = consumedY + availableY > 0f && offsetPx < expandThresholdPx

    return when (mode) {
        ShelfContinueReadingMode.Expanded ->
            if (movedAway) ShelfContinueReadingMode.AutoCollapsed else mode
        ShelfContinueReadingMode.ManualCollapsed ->
            if (movedAway) ShelfContinueReadingMode.ManualScrolledAway else mode
        ShelfContinueReadingMode.AutoCollapsed, ShelfContinueReadingMode.ManualScrolledAway ->
            if (returnedToTop) ShelfContinueReadingMode.Expanded else mode
    }
}
