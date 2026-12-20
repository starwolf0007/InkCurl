package eu.kanade.presentation.library.components

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class ShelfContinueReadingScrollTest {
    private fun update(
        mode: ShelfContinueReadingMode,
        offset: Int = 0,
        consumed: Float = 0f,
        available: Float = 0f,
        autoCollapseThreshold: Int = 48,
    ) = updateShelfContinueReadingMode(mode, offset, consumed, available, autoCollapseThreshold, 48, 16)

    @Test
    fun `starts expanded and collapses only when scrolling reaches the default threshold`() {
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
    fun `manual collapse tracks scroll away before the deck is measured`() {
        val autoThreshold = shelfAutoCollapseThreshold(48, 0, 240, 40)
        val expanded = ShelfContinueReadingMode.Expanded
        val compact = ShelfContinueReadingMode.ManualCollapsed
        assertEquals(expanded, update(expanded, offset = 48, consumed = -1f, autoCollapseThreshold = autoThreshold))
        assertEquals(
            ShelfContinueReadingMode.ManualScrolledAway,
            update(compact, offset = 48, consumed = -1f, autoCollapseThreshold = autoThreshold),
        )
    }

    @Test
    fun `short panes keep the deck until Resume can be reached`() {
        val short = shelfAutoCollapseThreshold(48, 350, 240, 40)
        val expanded = ShelfContinueReadingMode.Expanded
        assertEquals(150, short)
        assertEquals(expanded, update(expanded, offset = 48, consumed = -48f, autoCollapseThreshold = short))
        assertEquals(expanded, update(expanded, offset = 126, consumed = -1f, autoCollapseThreshold = short))
        assertEquals(
            ShelfContinueReadingMode.AutoCollapsed,
            update(expanded, offset = 150, consumed = -1f, autoCollapseThreshold = short),
        )
    }

    @Test
    fun `roomy panes keep the grid threshold and unmeasured panes wait`() {
        assertEquals(48, shelfAutoCollapseThreshold(48, 350, 520, 40))
        assertEquals(Int.MAX_VALUE, shelfAutoCollapseThreshold(48, 0, 240, 40))
        assertEquals(Int.MAX_VALUE, shelfAutoCollapseThreshold(48, 350, 0, 40))
    }

    @Test
    fun `horizontal movement and unconsumed forward drag never collapse the section`() {
        val expanded = ShelfContinueReadingMode.Expanded
        assertEquals(expanded, update(expanded, offset = 48))
        assertEquals(expanded, update(expanded, offset = 48, available = -30f))
    }
}
