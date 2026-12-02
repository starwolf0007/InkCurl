package tachiyomi.presentation.core.components

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class ModalOverlayTrackerTest {

    @Test
    fun `no overlay composed means no modal visible`() {
        val tracker = ModalOverlayTracker()

        assertEquals(0, tracker.activeOverlayCount)
        assertFalse(tracker.isModalOverlayVisible)
    }

    @Test
    fun `one overlay shown makes a modal visible until it hides`() {
        val tracker = ModalOverlayTracker()

        tracker.overlayShown()
        assertEquals(1, tracker.activeOverlayCount)
        assertTrue(tracker.isModalOverlayVisible)

        tracker.overlayHidden()
        assertEquals(0, tracker.activeOverlayCount)
        assertFalse(tracker.isModalOverlayVisible)
    }

    @Test
    fun `nested overlays keep the modal visible until the last one hides`() {
        val tracker = ModalOverlayTracker()

        tracker.overlayShown()
        tracker.overlayShown()
        tracker.overlayHidden()

        assertEquals(1, tracker.activeOverlayCount)
        assertTrue(tracker.isModalOverlayVisible)

        tracker.overlayHidden()
        assertEquals(0, tracker.activeOverlayCount)
        assertFalse(tracker.isModalOverlayVisible)
    }

    @Test
    fun `hiding more overlays than shown never goes negative`() {
        val tracker = ModalOverlayTracker()

        tracker.overlayShown()
        tracker.overlayHidden()
        tracker.overlayHidden()

        assertEquals(0, tracker.activeOverlayCount)
        assertFalse(tracker.isModalOverlayVisible)
    }
}
