package tachiyomi.domain.library.model

import eu.kanade.tachiyomi.source.model.SManga
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import tachiyomi.domain.manga.model.Manga

class DynamicChipPredicatesTest {

    private val now = 1_700_000_000_000L
    private val hour = 60L * 60L * 1000L

    private fun entry(
        status: Int = SManga.ONGOING,
        lastRead: Long = 0L,
        nextUpdate: Long = 0L,
    ): LibraryManga = LibraryManga(
        manga = Manga.create().copy(
            id = 1L,
            title = "Sample",
            status = status.toLong(),
            nextUpdate = nextUpdate,
        ),
        categories = emptyList(),
        totalChapters = 10L,
        readCount = 3L,
        bookmarkCount = 0L,
        latestUpload = 0L,
        chapterFetchedAt = 0L,
        lastRead = lastRead,
    )

    @Test
    fun `hot is true only when read within the last 24 hours`() {
        assertTrue(entry(lastRead = now - 2 * hour).isHot(now))
        assertTrue(entry(lastRead = now - 24 * hour).isHot(now))
        assertFalse(entry(lastRead = now - 24 * hour - 1L).isHot(now))
        assertFalse(entry(lastRead = 0L).isHot(now))
        assertFalse(entry(lastRead = now + hour).isHot(now))
    }

    @Test
    fun `update soon is true only for active titles expected within 48 hours`() {
        assertTrue(entry(status = SManga.ONGOING, nextUpdate = now + 12 * hour).isUpdateSoon(now))
        assertTrue(entry(status = SManga.ONGOING, nextUpdate = now + 48 * hour).isUpdateSoon(now))
        assertFalse(entry(status = SManga.ONGOING, nextUpdate = now + 48 * hour + 1L).isUpdateSoon(now))
        assertFalse(entry(status = SManga.ONGOING, nextUpdate = now - hour).isUpdateSoon(now))
        assertFalse(entry(status = SManga.COMPLETED, nextUpdate = now + 12 * hour).isUpdateSoon(now))
        assertFalse(entry(status = SManga.ON_HIATUS, nextUpdate = now + 12 * hour).isUpdateSoon(now))
        assertFalse(entry(status = SManga.CANCELLED, nextUpdate = now + 12 * hour).isUpdateSoon(now))
    }
}
