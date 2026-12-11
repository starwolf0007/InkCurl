package eu.kanade.presentation.updates

const val UPDATES_TUCK_THRESHOLD_DP = 48f
const val UPDATES_UNTUCK_HYSTERESIS_DP = 16f

/**
 * Pure scroll-driven compact tuck calculation for the Updates list with hysteresis
 * matching Library Home (`>= 48dp` tuck, `< 16dp` untuck).
 */
fun computeUpdatesScrolledCompact(
    firstVisibleItemIndex: Int,
    firstVisibleItemScrollOffsetPx: Int,
    tuckThresholdPx: Int,
    untuckThresholdPx: Int,
    previouslyCompact: Boolean,
    selectionMode: Boolean,
): Boolean {
    if (selectionMode) return false

    if (!previouslyCompact &&
        (firstVisibleItemIndex > 0 || firstVisibleItemScrollOffsetPx >= tuckThresholdPx)
    ) {
        return true
    }

    if (previouslyCompact &&
        firstVisibleItemIndex == 0 &&
        firstVisibleItemScrollOffsetPx < untuckThresholdPx
    ) {
        return false
    }

    return previouslyCompact
}

/**
 * Filters out individual chapter rows and group toggles for title groups that are
 * currently tucked into single-row compact cards, preserving date headers and
 * all groups explicitly tapped open by the user.
 */
fun filterTuckedUpdatesUiModels(
    uiModels: List<UpdatesUiModel>,
    isScrolledCompact: Boolean,
    manuallyExpandedGroups: Set<String>,
): List<UpdatesUiModel> {
    if (!isScrolledCompact) return uiModels

    val result = ArrayList<UpdatesUiModel>(uiModels.size)
    var currentGroupKey: String? = null

    for (model in uiModels) {
        when (model) {
            is UpdatesUiModel.Header -> {
                currentGroupKey = null
                result.add(model)
            }
            is UpdatesUiModel.TitleHeader -> {
                currentGroupKey = model.groupKey
                result.add(model)
            }
            is UpdatesUiModel.Item -> {
                if (currentGroupKey in manuallyExpandedGroups) {
                    result.add(model)
                }
            }
            is UpdatesUiModel.GroupToggle -> {
                if (model.groupKey in manuallyExpandedGroups) {
                    result.add(model)
                }
            }
        }
    }

    return result
}
