package eu.kanade.presentation.library.components

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class ShelfContinueReadingScrollTest {
    private fun update(
        mode: ShelfContinueReadingMode,
        offset: Int = 0,
        consumed: Float = 0f,
        available: Float = 0f,
    ) = updateShelfContinueReadingMode(mode, offset, consumed, available, 48, 16)

    @Test
    fun `starts expanded and collapses only after scrolling past the grid threshold`() {
        val expanded = ShelfContinueReadingMode.Expanded
        assertEquals(expanded, update(expanded))
        assertEquals(expanded, update(expanded, offset = 47, consumed = -7f))
        assertEquals(ShelfContinueReadingMode.AutoCollapsed, update(expanded, offset = 48, consumed = -1f))
    }

    @Test
    fun `removing the deck does not expand it again when the offset clamps to zero`() {
        val compact = ShelfContinueReadingMode.AutoCollapsed
        assertEquals(compact, update(compact))
        assertEquals(compact, update(compact, available = -15f))
        assertEquals(compact, update(compact, offset = 16, consumed = 9f))
        assertEquals(ShelfContinueReadingMode.Expanded, update(compact, offset = 15, consumed = 1f))
        assertEquals(ShelfContinueReadingMode.Expanded, update(compact, available = 4f))
    }

    @Test
    fun `manual mini boxes stay compact until a scroll away and return or explicit expand`() {
        val compact = ShelfContinueReadingMode.ManualCollapsed
        assertEquals(compact, update(compact, available = 8f))
        assertEquals(compact, update(compact, offset = 47, consumed = -7f))

        val away = update(compact, offset = 49, consumed = -2f)
        assertEquals(ShelfContinueReadingMode.ManualScrolledAway, away)
        assertEquals(ShelfContinueReadingMode.Expanded, update(away, available = 2f))
    }

    @Test
    fun `horizontal movement and unconsumed forward drag never collapse the section`() {
        val expanded = ShelfContinueReadingMode.Expanded
        assertEquals(expanded, update(expanded, offset = 48))
        assertEquals(expanded, update(expanded, offset = 48, available = -30f))
    }
}
