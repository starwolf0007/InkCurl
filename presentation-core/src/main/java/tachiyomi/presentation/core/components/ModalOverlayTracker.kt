package tachiyomi.presentation.core.components

import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue

/**
 * Counts the modal overlays (sheets) currently composed inside a subtree so chrome
 * hosted outside the screens — InkCurl's floating nav pill in HomeScreen — can get
 * out of the way while any of them is up.
 *
 * In-composition sheets (see [AdaptiveSheet]) live in the same composition as the
 * tab content, underneath sibling chrome drawn later in the host layout, so the
 * chrome has to hide itself; window-level dialogs never need this because the
 * window system already layers them above the activity content.
 *
 * The host provides one remembered instance via [LocalModalOverlayTracker];
 * overlay primitives register with it for as long as they are composed.
 */
class ModalOverlayTracker {

    var activeOverlayCount by mutableIntStateOf(0)
        private set

    val isModalOverlayVisible: Boolean
        get() = activeOverlayCount > 0

    fun overlayShown() {
        activeOverlayCount++
    }

    fun overlayHidden() {
        activeOverlayCount = (activeOverlayCount - 1).coerceAtLeast(0)
    }
}

/**
 * The [ModalOverlayTracker] shared by the current composition subtree. Hosts that
 * draw floating chrome over screen content provide a remembered instance; subtrees
 * without a provider fall back to a throwaway instance nobody observes.
 */
val LocalModalOverlayTracker = compositionLocalOf { ModalOverlayTracker() }
