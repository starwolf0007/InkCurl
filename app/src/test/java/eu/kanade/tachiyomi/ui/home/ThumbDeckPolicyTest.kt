package eu.kanade.tachiyomi.ui.home

import androidx.compose.ui.Alignment
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class ThumbDeckPolicyTest {

    @Test
    fun `compact folded posture never shows the deck`() {
        val state = ThumbDeckPolicy.resolve(
            availableWidthDp = 412f,
            enabled = true,
            dockEnd = true,
            requestedVisible = true,
            scrollHidden = false,
            hasResumeTarget = true,
        )

        assertFalse(state.isVisible)
        assertFalse(state.isScrollHidden)
    }

    @Test
    fun `wide posture docks to the holding side corner`() {
        val right = ThumbDeckPolicy.resolve(
            availableWidthDp = 820f,
            enabled = true,
            dockEnd = true,
            requestedVisible = true,
            scrollHidden = false,
            hasResumeTarget = false,
        )
        assertTrue(right.isVisible)
        assertEquals(FloatingNavPlacement.BOTTOM_END, right.placement)
        assertEquals(Alignment.BottomEnd, right.alignment)

        val left = ThumbDeckPolicy.resolve(
            availableWidthDp = 820f,
            enabled = true,
            dockEnd = false,
            requestedVisible = true,
            scrollHidden = false,
            hasResumeTarget = false,
        )
        assertTrue(left.isVisible)
        assertEquals(FloatingNavPlacement.BOTTOM_START, left.placement)
        assertEquals(Alignment.BottomStart, left.alignment)
    }

    @Test
    fun `disabled preference or hidden chrome keeps the deck away`() {
        val disabled = ThumbDeckPolicy.resolve(
            availableWidthDp = 1000f,
            enabled = false,
            dockEnd = true,
            requestedVisible = true,
            scrollHidden = false,
            hasResumeTarget = true,
        )
        val selectionMode = ThumbDeckPolicy.resolve(
            availableWidthDp = 1000f,
            enabled = true,
            dockEnd = true,
            requestedVisible = false,
            scrollHidden = false,
            hasResumeTarget = true,
        )

        assertFalse(disabled.isVisible)
        assertFalse(selectionMode.isVisible)
    }

    @Test
    fun `resume action only appears with an eligible resume target`() {
        val withResume = ThumbDeckPolicy.resolve(
            availableWidthDp = 820f,
            enabled = true,
            dockEnd = true,
            requestedVisible = true,
            scrollHidden = false,
            hasResumeTarget = true,
        )
        assertEquals(
            listOf(ThumbDeckAction.LIBRARY, ThumbDeckAction.SEARCH, ThumbDeckAction.RESUME),
            withResume.actions,
        )

        val withoutResume = ThumbDeckPolicy.resolve(
            availableWidthDp = 820f,
            enabled = true,
            dockEnd = true,
            requestedVisible = true,
            scrollHidden = false,
            hasResumeTarget = false,
        )
        assertEquals(
            listOf(ThumbDeckAction.LIBRARY, ThumbDeckAction.SEARCH),
            withoutResume.actions,
        )
    }

    @Test
    fun `scroll hidden state only applies while the deck is visible`() {
        val hidden = ThumbDeckPolicy.resolve(
            availableWidthDp = 820f,
            enabled = true,
            dockEnd = true,
            requestedVisible = true,
            scrollHidden = true,
            hasResumeTarget = true,
        )
        assertTrue(hidden.isVisible)
        assertTrue(hidden.isScrollHidden)

        val compact = ThumbDeckPolicy.resolve(
            availableWidthDp = 412f,
            enabled = true,
            dockEnd = true,
            requestedVisible = true,
            scrollHidden = true,
            hasResumeTarget = true,
        )
        assertFalse(compact.isScrollHidden)
    }

    @Test
    fun `scroll tracker hides after threshold of downward scroll and reveals on scroll up`() {
        val tracker = ThumbDeckScrollTracker(hideThresholdDp = 48f)

        assertFalse(tracker.onScroll(20f))
        assertFalse(tracker.hidden)
        assertFalse(tracker.onScroll(20f))
        assertTrue(tracker.onScroll(10f))
        assertTrue(tracker.hidden)

        // Further downward scroll is a no-op while hidden.
        assertFalse(tracker.onScroll(30f))
        assertTrue(tracker.hidden)

        // Any scroll back up reveals immediately.
        assertTrue(tracker.onScroll(-1f))
        assertFalse(tracker.hidden)
    }

    @Test
    fun `scroll tracker resets accumulation on reveal`() {
        val tracker = ThumbDeckScrollTracker(hideThresholdDp = 48f)

        assertFalse(tracker.onScroll(40f))
        tracker.reveal()
        assertFalse(tracker.hidden)
        // Accumulation restarted: another 40dp is not enough on its own.
        assertFalse(tracker.onScroll(40f))
        assertFalse(tracker.hidden)
        assertTrue(tracker.onScroll(8f))
        assertTrue(tracker.hidden)
    }
}
