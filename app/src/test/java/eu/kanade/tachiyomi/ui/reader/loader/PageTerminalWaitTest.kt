package eu.kanade.tachiyomi.ui.reader.loader

import eu.kanade.tachiyomi.source.model.Page
import kotlinx.coroutines.async
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class PageTerminalWaitTest {
    @Test
    fun `stalled page ends opportunistic preload wait after fifteen seconds`() = runTest {
        val page = Page(0).apply { status = Page.State.DownloadImage }
        val wait = async { awaitTerminalPageStates(listOf(page)) }
        advanceTimeBy(14_999)
        assertFalse(wait.isCompleted)
        advanceTimeBy(1)
        runCurrent()
        assertFalse(wait.await())
        // The foreground page can continue downloading normally.
        assertEquals(Page.State.DownloadImage, page.status)
    }

    @Test
    fun `ready and error are both terminal states`() = runTest {
        val ready = Page(0).apply { status = Page.State.Ready }
        val error = Page(1).apply { status = Page.State.Error(IllegalStateException("page unavailable")) }
        assertTrue(awaitTerminalPageStates(listOf(ready, error)))
    }

    @Test
    fun `pages progressing before each timeout still allow preload`() = runTest {
        val first = Page(0)
        val second = Page(1)
        val wait = async { awaitTerminalPageStates(listOf(first, second)) }
        advanceTimeBy(10_000)
        first.status = Page.State.Ready
        runCurrent()
        advanceTimeBy(10_000)
        second.status = Page.State.Ready
        runCurrent()
        assertTrue(wait.await())
    }
}
