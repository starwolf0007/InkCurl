package eu.kanade.tachiyomi.ui.home

import androidx.compose.ui.Alignment
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class FloatingNavPolicyTest {

    @Test
    fun `folded compact screen centers full 5-destination bar and ignores collapsed preference`() {
        val state = FloatingNavPolicy.resolve(
            availableWidthDp = 412f,
            dockEnd = true,
            collapsedPreference = true,
            requestedVisible = true,
        )

        assertTrue(state.isVisible)
        assertFalse(state.isWideDockable)
        assertFalse(state.isCollapsedPill)
        assertEquals(FloatingNavPlacement.BOTTOM_CENTER, state.placement)
        assertEquals(Alignment.BottomCenter, state.alignment)
    }

    @Test
    fun `unfolded foldable docks to right or left holding corner and supports collapse and expand`() {
        val rightExpanded = FloatingNavPolicy.resolve(
            availableWidthDp = 820f,
            dockEnd = true,
            collapsedPreference = false,
            requestedVisible = true,
        )
        assertTrue(rightExpanded.isWideDockable)
        assertFalse(rightExpanded.isCollapsedPill)
        assertEquals(FloatingNavPlacement.BOTTOM_END, rightExpanded.placement)
        assertEquals(Alignment.BottomEnd, rightExpanded.alignment)

        val leftCollapsed = FloatingNavPolicy.resolve(
            availableWidthDp = 820f,
            dockEnd = false,
            collapsedPreference = true,
            requestedVisible = true,
        )
        assertTrue(leftCollapsed.isWideDockable)
        assertTrue(leftCollapsed.isCollapsedPill)
        assertEquals(FloatingNavPlacement.BOTTOM_START, leftCollapsed.placement)
        assertEquals(Alignment.BottomStart, leftCollapsed.alignment)
    }

    @Test
    fun `selection mode hides floating pill on both folded and unfolded displays`() {
        val foldedHidden = FloatingNavPolicy.resolve(
            availableWidthDp = 412f,
            dockEnd = true,
            collapsedPreference = false,
            requestedVisible = false,
        )
        val unfoldedHidden = FloatingNavPolicy.resolve(
            availableWidthDp = 1000f,
            dockEnd = false,
            collapsedPreference = true,
            requestedVisible = false,
        )

        assertFalse(foldedHidden.isVisible)
        assertFalse(unfoldedHidden.isVisible)
    }
    @Test
    fun `compact dock keeps all five destinations in one row at normal scale`() {
        assertEquals(listOf(5), FloatingNavPolicy.compactRowSizes(340f, 1f, 5))
    }

    @Test
    fun `compact dock balances rows at large font scale without dropping tabs`() {
        assertEquals(listOf(3, 2), FloatingNavPolicy.compactRowSizes(340f, 2f, 5))
    }

    @Test
    fun `narrow split screen keeps all targets reachable`() {
        assertEquals(listOf(3, 2), FloatingNavPolicy.compactRowSizes(180f, 1f, 5))
        assertEquals(listOf(1, 1, 1, 1, 1), FloatingNavPolicy.compactRowSizes(80f, 1f, 5))
    }

    @Test
    fun `fully hidden dock releases the extra viewport reservation`() {
        val hidden = FloatingNavPolicy.isSurfaceOccupyingSpace(false, false, true)
        assertFalse(hidden)
        assertFalse(FloatingNavPolicy.reservesBottomSpace(true, false, hidden))
    }

    @Test
    fun `shown dock and all enter exit or interrupted transitions reserve space`() {
        for ((current, target, idle) in listOf(
            Triple(true, true, true),
            Triple(true, false, false),
            Triple(false, true, false),
            Triple(false, false, false),
        )) {
            val occupies = FloatingNavPolicy.isSurfaceOccupyingSpace(current, target, idle)
            assertTrue(FloatingNavPolicy.reservesBottomSpace(true, false, occupies))
        }
    }

    @Test
    fun `selection and modal overlay still release the extra reservation immediately`() {
        assertFalse(FloatingNavPolicy.reservesBottomSpace(false, false, true))
        assertFalse(FloatingNavPolicy.reservesBottomSpace(true, true, true))
    }

}
