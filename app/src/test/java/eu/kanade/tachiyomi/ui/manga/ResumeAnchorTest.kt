package eu.kanade.tachiyomi.ui.manga

import eu.kanade.tachiyomi.data.download.model.Download
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test
import tachiyomi.domain.chapter.model.Chapter

class ResumeAnchorTest {

    private fun item(id: Long) = ChapterList.Item(
        chapter = Chapter.create().copy(id = id),
        downloadState = Download.State.NOT_DOWNLOADED,
        downloadProgress = 0,
    )

    private val items: List<ChapterList> = listOf(
        item(10),
        ChapterList.MissingCount(id = "missing-1", count = 3),
        item(11),
        item(12),
    )

    @Test
    fun `no last-read chapter means no anchor`() {
        assertNull(ResumeAnchor.listIndex(items, lastReadChapterId = null, leadingItemCount = 4))
    }

    @Test
    fun `last-read chapter not in the displayed list means no anchor`() {
        assertNull(ResumeAnchor.listIndex(items, lastReadChapterId = 99, leadingItemCount = 4))
    }

    @Test
    fun `empty list means no anchor`() {
        assertNull(ResumeAnchor.listIndex(emptyList(), lastReadChapterId = 10, leadingItemCount = 4))
    }

    @Test
    fun `anchor index counts leading items and missing-count separators`() {
        // Chapter 12 is the 4th displayed entry (index 3, after a separator);
        // with 4 leading layout items the LazyColumn index is 7.
        assertEquals(7, ResumeAnchor.listIndex(items, lastReadChapterId = 12, leadingItemCount = 4))
    }

    @Test
    fun `first chapter anchors right after the leading items`() {
        assertEquals(1, ResumeAnchor.listIndex(items, lastReadChapterId = 10, leadingItemCount = 1))
    }
}
