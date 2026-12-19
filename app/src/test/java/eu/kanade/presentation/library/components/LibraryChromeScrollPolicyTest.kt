package eu.kanade.presentation.library.components

import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class LibraryChromeScrollPolicyTest {
    @Test
    fun `chrome starts visible and ignores small movements at the top`() {
        assertFalse(libraryChromeTucked(false, 0, 0, 12))
        assertFalse(libraryChromeTucked(false, 0, 12, 12))
    }

    @Test
    fun `both layouts tuck away as the content advances`() {
        assertTrue(libraryChromeTucked(false, 0, 13, 12))
        assertTrue(libraryChromeTucked(false, 1, 0, 12))
    }

    @Test
    fun `reversing direction does not reveal the chrome before reaching the top`() {
        assertTrue(libraryChromeTucked(true, 0, 1, 12))
        assertFalse(libraryChromeTucked(true, 0, 0, 12))
    }

    @Test
    fun `toggle placement follows the header width`() {
        val wide = libraryHeaderTogglePlacement(600f, 1.0f)
        assertFalse(wide.compact)
        assertTrue(wide.showInPill)

        // A two-pane start pane: compact, and the toggle leaves the pill so
        // the Settings action keeps its room.
        val pane = libraryHeaderTogglePlacement(240f, 1.0f)
        assertTrue(pane.compact)
        assertFalse(pane.showInPill)

        val medium = libraryHeaderTogglePlacement(340f, 1.0f)
        assertTrue(medium.compact)
        assertTrue(medium.showInPill)
    }

    @Test
    fun `toggle placement respects font scale`() {
        assertTrue(libraryHeaderTogglePlacement(600f, 1.3f).compact)
        assertFalse(libraryHeaderTogglePlacement(600f, 1.6f).showInPill)
    }
}
