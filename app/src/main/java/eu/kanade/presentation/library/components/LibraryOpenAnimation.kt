package eu.kanade.presentation.library.components

import java.util.concurrent.atomic.AtomicBoolean

/**
 * Timing model for the Library Home open animation, kept free of Compose so the
 * stagger / progress maths is unit-testable. Mirrors the approved Library Home
 * prototype: covers open FULL SIZE, hold briefly, then shrink with a stagger
 * into the compact grid.
 *
 * The animation is a FLIP-style overlay (see LibraryHomeContent): the real grid
 * loads and lays out exactly as usual underneath, and the overlay interpolates
 * each cover's bounds from its full-size start rect to the real grid cell rect.
 * Nothing here touches data loading, so the animation costs zero latency.
 */
object LibraryOpenAnimation {

    /** How long the full-size covers rest before the shrink starts. */
    const val HOLD_MS = 1_000L

    /** Duration of one cover's shrink once its stagger delay has elapsed. */
    const val SHRINK_DURATION_MS = 720L

    /** Total stagger spread across all animated covers (first starts at 0). */
    const val MAX_STAGGER_MS = 270L

    /** Cap on covers participating in the intro; targets only exist for the
     *  grid's first composed rows anyway. */
    const val MAX_ITEMS = 12

    /** Width (dp) at or above which the intro opens with 2 full-size columns
     *  instead of 1 (wide / tablet / unfolded widths). */
    const val WIDE_WIDTH_DP = 600

    fun introColumns(availableWidthDp: Int): Int =
        if (availableWidthDp >= WIDE_WIDTH_DP) 2 else 1

    /**
     * Per-item stagger delay: item 0 starts immediately, the last item starts
     * [MAX_STAGGER_MS] later, evenly spread. A single item never waits.
     */
    fun staggerDelayMs(index: Int, itemCount: Int): Long {
        if (itemCount <= 1 || index <= 0) return 0L
        val lastIndex = itemCount - 1
        val clamped = index.coerceIn(0, lastIndex)
        return MAX_STAGGER_MS * clamped / lastIndex
    }

    /** Total wall-clock length of the shrink phase for [itemCount] covers. */
    fun totalShrinkMs(itemCount: Int): Long =
        if (itemCount <= 0) {
            0L
        } else {
            staggerDelayMs(itemCount - 1, itemCount) + SHRINK_DURATION_MS
        }

    fun isShrinkComplete(shrinkElapsedMs: Long, itemCount: Int): Boolean =
        shrinkElapsedMs >= totalShrinkMs(itemCount)

    /**
     * Eased progress (0..1) of one cover at [shrinkElapsedMs] into the shrink
     * phase. Before its stagger delay the cover rests at its start rect (0);
     * after its own duration it rests at its target rect (1).
     */
    fun itemProgress(shrinkElapsedMs: Long, index: Int, itemCount: Int): Float {
        val local = shrinkElapsedMs - staggerDelayMs(index, itemCount)
        if (local <= 0L) return 0f
        if (local >= SHRINK_DURATION_MS) return 1f
        return easeOutCubic(local.toFloat() / SHRINK_DURATION_MS)
    }

    /** Fast start, gentle landing — the prototype's shrink feel. */
    private fun easeOutCubic(t: Float): Float {
        val u = 1f - t
        return 1f - u * u * u
    }
}

/**
 * Process-level one-shot gate: the open animation plays on the COLD entry to
 * Library Home only — the first time the surface composes in the process.
 * Tab returns, navigation back, and recompositions never replay it.
 */
object LibraryOpenAnimationGate {

    private val played = AtomicBoolean(false)

    /** Atomically claim the single play for this process. */
    fun tryClaim(): Boolean = played.compareAndSet(false, true)

    fun hasPlayed(): Boolean = played.get()

    internal fun resetForTesting() {
        played.set(false)
    }
}
