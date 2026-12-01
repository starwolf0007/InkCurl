package eu.kanade.tachiyomi.ui.library

import eu.kanade.presentation.library.components.HomeChip
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test
import tachiyomi.domain.library.model.LibraryManga
import tachiyomi.domain.manga.model.Manga

class LibraryHomeFilterTest {

    private fun item(
        id: Long,
        sourceId: Long,
        categories: List<Long> = listOf(0L),
        downloadCount: Int = 0,
        isLocal: Boolean = false,
        totalChapters: Long = 10L,
        readCount: Long = 0L,
    ): LibraryItem {
        val manga = Manga.create().copy(id = id, source = sourceId, title = "Title $id", favoriteAt = 1L)
        val libraryManga = LibraryManga(
            manga = manga,
            categories = categories,
            totalChapters = totalChapters,
            readCount = readCount,
            bookmarkCount = 0L,
            latestUpload = 0L,
            chapterFetchedAt = 0L,
            lastRead = 0L,
        )
        return LibraryItem(
            libraryManga = libraryManga,
            downloadCount = downloadCount,
            unreadCount = totalChapters - readCount,
            isLocal = isLocal,
            sourceName = "src-$sourceId",
            sourceLanguage = "en",
            badges = LibraryItem.Badges(downloadCount, totalChapters - readCount, isLocal, "en"),
        )
    }

    @Test
    fun partitionsMagazinesAndScopesChipsWithAccurateCounts() {
        val manga1 = item(id = 1L, sourceId = 100L, downloadCount = 3)
        val comic1 = item(id = 2L, sourceId = 200L, isLocal = true)
        val magazine1 = item(id = 3L, sourceId = 100L, downloadCount = 1)
        val untagged = item(id = 4L, sourceId = 300L, downloadCount = 0)

        val allResult = LibraryHomeFilter.compute(
            orderedItems = listOf(manga1, comic1, magazine1, untagged),
            magazineIds = setOf(3L),
            chip = HomeChip.All,
            selectedCategoryId = null,
            offlineOnly = false,
            mangaSourceIds = setOf(100L),
            comicsSourceIds = setOf(200L),
        )

        assertEquals(listOf(1L, 2L, 4L), allResult.items.map { it.id })
        assertEquals(listOf(3L), allResult.magazineItems.map { it.id })
        assertEquals(LibraryHomeCounts(all = 3, manga = 1, comics = 1, offline = 2), allResult.counts)

        val comicsOnly = LibraryHomeFilter.compute(
            orderedItems = listOf(manga1, comic1, magazine1, untagged),
            magazineIds = setOf(3L),
            chip = HomeChip.Comics,
            selectedCategoryId = null,
            offlineOnly = false,
            mangaSourceIds = setOf(100L),
            comicsSourceIds = setOf(200L),
        )
        assertEquals(listOf(2L), comicsOnly.items.map { it.id })
    }

    @Test
    fun filtersByCategoryAndOfflineTogether() {
        val downloadedInCat = item(id = 1L, sourceId = 100L, categories = listOf(5L), downloadCount = 2)
        val onlineInCat = item(id = 2L, sourceId = 100L, categories = listOf(5L), downloadCount = 0)
        val localOtherCat = item(id = 3L, sourceId = 200L, categories = listOf(6L), isLocal = true)

        val result = LibraryHomeFilter.compute(
            orderedItems = listOf(downloadedInCat, onlineInCat, localOtherCat),
            magazineIds = emptySet(),
            chip = HomeChip.All,
            selectedCategoryId = 5L,
            offlineOnly = true,
            mangaSourceIds = setOf(100L),
            comicsSourceIds = setOf(200L),
        )

        assertEquals(listOf(1L), result.items.map { it.id })
        assertEquals(1, result.counts.all)
        assertEquals(1, result.counts.offline)
    }

    @Test
    fun readingProgressReturnsNullWhenUnstartedOrZeroTotalAndClampsWhenStarted() {
        val unstarted = item(id = 1L, sourceId = 1L, totalChapters = 20L, readCount = 0L).libraryManga
        val zeroChapters = item(id = 2L, sourceId = 1L, totalChapters = 0L, readCount = 0L).libraryManga
        val halfRead = item(id = 3L, sourceId = 1L, totalChapters = 20L, readCount = 10L).libraryManga
        val complete = item(id = 4L, sourceId = 1L, totalChapters = 10L, readCount = 12L).libraryManga

        assertNull(LibraryHomeFilter.readingProgress(unstarted))
        assertNull(LibraryHomeFilter.readingProgress(zeroChapters))
        assertEquals(0.5f, LibraryHomeFilter.readingProgress(halfRead))
        assertEquals(1f, LibraryHomeFilter.readingProgress(complete))
    }
}
