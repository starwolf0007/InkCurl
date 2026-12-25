package eu.kanade.tachiyomi.ui.reader.loader

import eu.kanade.tachiyomi.source.model.Page
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull

/** Bound each wait for a terminal page state, without changing the page's active download. */
internal suspend fun awaitTerminalPageStates(
    pages: List<Page>,
    timeoutMillis: Long = 15_000L,
): Boolean {
    for (page in pages) {
        withTimeoutOrNull(timeoutMillis) {
            page.statusFlow.first { it == Page.State.Ready || it is Page.State.Error }
        } ?: return false
    }
    return true
}
