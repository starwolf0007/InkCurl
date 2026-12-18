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
}
