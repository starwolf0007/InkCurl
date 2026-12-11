package eu.kanade.tachiyomi.ui.home

import androidx.compose.ui.Alignment

/** The three thumb actions of the Thumb Deck cluster, in display order. */
enum class ThumbDeckAction {
    LIBRARY,
    SEARCH,
    RESUME,
}

data class ThumbDeckResolvedState(
    /** The deck owns the wide-posture corner (instead of the full nav pill). */
    val isVisible: Boolean,
    /** Auto-hide has kicked in: render only the small reveal handle. */
    val isScrollHidden: Boolean,
    val placement: FloatingNavPlacement,
    val actions: List<ThumbDeckAction>,
) {
    val alignment: Alignment
        get() = when (placement) {
            FloatingNavPlacement.BOTTOM_CENTER -> Alignment.BottomCenter
            FloatingNavPlacement.BOTTOM_START -> Alignment.BottomStart
            FloatingNavPlacement.BOTTOM_END -> Alignment.BottomEnd
        }
}

/**
 * Pure policy for the Thumb Deck (Library Home gap round-2, item 8 — also the
 * wishlist §2.B "Posture-Aware Floating Dock"; one dock satisfies both).
 *
 * - Wide postures only (>= [FloatingNavPolicy.WIDE_DOCK_BREAKPOINT_DP]): the
 *   deck is the one-handed control cluster docked to the holding-side bottom
 *   corner (persisted via the shared floating-nav dock side preference).
 *   Phone / folded postures keep the regular navigation pill untouched.
 * - The cluster is Library / Search (Get New Stories) / Resume. Resume is
 *   present only when there is a most-recent title that cleared the Family
 *   Mode gate — the caller resolves that; the policy just omits the action.
 * - Auto-hide is a scroll-driven state fed in from outside ([scrollHidden]);
 *   the deck never hides for any other reason besides the shared
 *   [requestedVisible] signal (selection mode, modal sheets).
 */
object ThumbDeckPolicy {

    fun resolve(
        availableWidthDp: Float,
        enabled: Boolean,
        dockEnd: Boolean,
        requestedVisible: Boolean,
        scrollHidden: Boolean,
        hasResumeTarget: Boolean,
    ): ThumbDeckResolvedState {
        val isWide = availableWidthDp >= FloatingNavPolicy.WIDE_DOCK_BREAKPOINT_DP
        val isVisible = isWide && enabled && requestedVisible
        return ThumbDeckResolvedState(
            isVisible = isVisible,
            isScrollHidden = isVisible && scrollHidden,
            placement = if (dockEnd) {
                FloatingNavPlacement.BOTTOM_END
            } else {
                FloatingNavPlacement.BOTTOM_START
            },
            actions = buildList {
                add(ThumbDeckAction.LIBRARY)
                add(ThumbDeckAction.SEARCH)
                if (hasResumeTarget) add(ThumbDeckAction.RESUME)
            },
        )
    }
}

/**
 * Accumulates scroll deltas (in dp, positive = scrolling deeper into the
 * content) and decides when the Thumb Deck auto-hides. Any deliberate scroll
 * back up reveals it again immediately, so the deck is never more than one
 * upward flick away.
 */
class ThumbDeckScrollTracker(
    private val hideThresholdDp: Float = HIDE_THRESHOLD_DP,
) {

    var hidden: Boolean = false
        private set

    private var accumulatedDp: Float = 0f

    /** Returns true when [hidden] flipped as a result of this delta. */
    fun onScroll(deltaDp: Float): Boolean {
        if (deltaDp < 0f) {
            // Scrolling back up always reveals.
            accumulatedDp = 0f
            return setHidden(false)
        }
        if (hidden) return false
        accumulatedDp += deltaDp
        return if (accumulatedDp >= hideThresholdDp) {
            accumulatedDp = 0f
            setHidden(true)
        } else {
            false
        }
    }

    fun reveal() {
        accumulatedDp = 0f
        setHidden(false)
    }

    private fun setHidden(value: Boolean): Boolean {
        val flipped = hidden != value
        hidden = value
        return flipped
    }

    companion object {
        const val HIDE_THRESHOLD_DP = 48f
    }
}
