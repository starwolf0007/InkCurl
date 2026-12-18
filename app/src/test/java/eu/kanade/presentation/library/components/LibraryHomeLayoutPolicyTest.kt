package eu.kanade.presentation.library.components

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class LibraryHomeLayoutPolicyTest {
    @Test
    fun `folded phone and narrow split window use compact controls`() {
        assertFalse(libraryHomeUsesWideControls(394f))
        assertFalse(libraryHomeUsesWideControls(290f))
        assertEquals(2, libraryHomeCoverColumns(394f, 2, true))
        assertEquals(2, libraryHomeCoverColumns(290f, 3, true))
        assertEquals(1, libraryHomeCoverColumns(220f, 3, true))
    }

    @Test
    fun `unfolded and tablet use their posture targets only where they fit`() {
        assertTrue(libraryHomeUsesWideControls(690f))
        assertEquals(3, libraryHomeCoverColumns(690f, 3, true))
        assertEquals(3, libraryHomeCoverColumns(770f, 4, true))
        assertEquals(4, libraryHomeCoverColumns(920f, 4, true))
    }

    @Test
    fun `explicit density and auto survive posture without writing preferences`() {
        assertEquals(0, libraryHomeCoverColumns(394f, 0, false))
        assertEquals(1, libraryHomeCoverColumns(920f, 1, false))
        assertEquals(6, libraryHomeCoverColumns(920f, 6, false))
        assertEquals(3, libraryHomeCoverColumns(220f, 10, false))
    }

    @Test
    fun `visible Resume cards fit without clipping behind controls`() {
        listOf(185f to 1, 362f to 2, 658f to 3).forEach { (width, count) ->
            assertEquals(count, libraryHomeResumePreviewCount(width))
            val cardWidth = libraryHomeResumeCardWidthDp(width, count)
            assertEquals(width, count * cardWidth + (count - 1) * 10f, 0.01f)
        }
    }
}
