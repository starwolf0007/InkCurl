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
    autoCollapseThresholdPx: Int,
    manualScrollAwayThresholdPx: Int,
    expandThresholdPx: Int,
): ShelfContinueReadingMode {
    val scrollingAway = consumedY < 0f
    val returnedToTop = consumedY + availableY > 0f && offsetPx < expandThresholdPx

    return when (mode) {
        ShelfContinueReadingMode.Expanded ->
            if (scrollingAway && offsetPx >= autoCollapseThresholdPx) ShelfContinueReadingMode.AutoCollapsed else mode
        ShelfContinueReadingMode.ManualCollapsed ->
            if (scrollingAway && offsetPx >= manualScrollAwayThresholdPx) {
                ShelfContinueReadingMode.ManualScrolledAway
            } else {
                mode
            }
        ShelfContinueReadingMode.AutoCollapsed, ShelfContinueReadingMode.ManualScrolledAway ->
            if (returnedToTop) ShelfContinueReadingMode.Expanded else mode
    }
}

/** Keep Resume reachable before removing the full deck in a short pane. */
internal fun shelfAutoCollapseThreshold(
    defaultPx: Int,
    deckHeightPx: Int,
    viewportHeightPx: Int,
    revealMarginPx: Int,
): Int {
    if (deckHeightPx <= 0 || viewportHeightPx <= 0) return Int.MAX_VALUE
    return maxOf(defaultPx, deckHeightPx - viewportHeightPx + revealMarginPx)
}
