package eu.kanade.presentation.manga.components

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class MangaHeaderActionLayoutTest {
    @Test
    fun `folded phone balances five actions without an orphan`() {
        assertEquals(listOf(3, 2), mangaHeaderActionRowSizes(5, 328f, 1f))
    }

    @Test
    fun `four actions fit on a normal folded phone`() {
        assertEquals(listOf(4), mangaHeaderActionRowSizes(4, 328f, 1f))
    }

    @Test
    fun `expanded detail pane keeps all five in one row`() {
        assertEquals(listOf(5), mangaHeaderActionRowSizes(5, 600f, 1f))
    }

    @Test
    fun `large font scale fits fewer actions per row`() {
        assertEquals(listOf(2, 2, 1), mangaHeaderActionRowSizes(5, 328f, 2f))
        assertEquals(listOf(3, 2), mangaHeaderActionRowSizes(5, 600f, 2f))
    }

    @Test
    fun `extremely narrow split screen retains all actions`() {
        assertEquals(listOf(1, 1, 1, 1, 1), mangaHeaderActionRowSizes(5, 100f, 2f))
    }

    @Test
    fun `no actions creates no rows`() {
        assertEquals(emptyList<Int>(), mangaHeaderActionRowSizes(0, 328f, 1f))
    }
}
