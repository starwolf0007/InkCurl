package eu.kanade.presentation.library.components

// Width is measured after navigation rail and window-content insets.
private const val WIDE_CONTROLS_DP = 600f
private const val FOUR_COVERS_DP = 840f
private const val TWO_COVERS_DP = 250f
private const val THREE_RESUME_CARDS_DP = 600f
private const val TWO_RESUME_CARDS_DP = 248f
private const val RESUME_CARD_GAP_DP = 10f

internal fun libraryHomeUsesWideControls(viewportWidthDp: Float): Boolean =
    viewportWidthDp >= WIDE_CONTROLS_DP

internal fun libraryHomeCoverColumns(
    viewportWidthDp: Float,
    postureColumns: Int,
    useAdaptiveHomeDefaults: Boolean,
): Int {
    if (!useAdaptiveHomeDefaults) {
        // Preserve explicit Auto (0) and the requested density wherever it fits.
        val safeMax = ((viewportWidthDp - 32f) / 52f).toInt().coerceIn(1, 10)
        return postureColumns.coerceIn(0, safeMax)
    }
    val availableColumns = when {
        viewportWidthDp >= FOUR_COVERS_DP -> 4
        viewportWidthDp >= WIDE_CONTROLS_DP -> 3
        viewportWidthDp >= TWO_COVERS_DP -> 2
        else -> 1
    }
    return minOf(postureColumns.coerceAtLeast(1), availableColumns)
}

internal fun libraryHomeResumePreviewCount(contentWidthDp: Float): Int = when {
    contentWidthDp >= THREE_RESUME_CARDS_DP -> 3
    contentWidthDp >= TWO_RESUME_CARDS_DP -> 2
    else -> 1
}

internal fun libraryHomeResumeCardWidthDp(contentWidthDp: Float, visibleCards: Int): Float {
    val columns = visibleCards.coerceAtLeast(1)
    return ((contentWidthDp - (columns - 1) * RESUME_CARD_GAP_DP) / columns).coerceAtLeast(1f)
}
