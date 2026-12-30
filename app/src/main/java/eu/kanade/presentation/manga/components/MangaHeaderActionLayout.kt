package eu.kanade.presentation.manga.components

/**
 * Keep series actions reachable inside the actual pane. Do not infer pane
 * width from handset/tablet classification; split screen and folded layouts
 * can be narrower. Scale the preferred cell width with system text size.
 * Balance the rows instead of leaving a single orphan when five actions fit
 * into at most three or four cells.
 */
internal fun mangaHeaderActionRowSizes(
    actionCount: Int,
    availableWidthDp: Float,
    fontScale: Float,
): List<Int> {
    if (actionCount <= 0) return emptyList()
    val preferredCellWidth = 76f * fontScale.coerceAtLeast(1f)
    val columns = (availableWidthDp / preferredCellWidth).toInt().coerceIn(1, actionCount)
    val rowCount = (actionCount - 1) / columns + 1
    val minimumRowSize = actionCount / rowCount
    val extraItems = actionCount % rowCount
    return List(rowCount) { row -> minimumRowSize + if (row < extraItems) 1 else 0 }
}
