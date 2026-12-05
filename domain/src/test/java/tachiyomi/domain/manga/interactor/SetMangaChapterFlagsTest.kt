package tachiyomi.domain.manga.interactor

import io.kotest.matchers.shouldBe
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.parallel.Execution
import org.junit.jupiter.api.parallel.ExecutionMode
import tachiyomi.domain.library.model.LibraryManga
import tachiyomi.domain.manga.model.Manga
import tachiyomi.domain.manga.model.MangaRemoteUpdate
import tachiyomi.domain.manga.model.MangaUpdate
import tachiyomi.domain.manga.model.MangaUserEdits
import tachiyomi.domain.manga.model.MangaWithChapterCount
import tachiyomi.domain.manga.repository.MangaRepository

/**
 * Per-title chapter sort persistence (QoL B): the sort mode and direction the
 * user picks for a series are bit-packed into that manga's own chapterFlags,
 * so they are stored per-title in the database and read back through
 * [Manga.sorting] / [Manga.sortDescending] when the series page reopens.
 */
@Execution(ExecutionMode.CONCURRENT)
class SetMangaChapterFlagsTest {

    private class FakeMangaRepository(var manga: Manga) : MangaRepository {
        override suspend fun getMangaById(id: Long): Manga = manga

        override suspend fun updateAll(mangaUpdates: List<MangaUpdate>): Boolean {
            mangaUpdates.forEach { update ->
                update.chapterFlags?.let { manga = manga.copy(chapterFlags = it) }
            }
            return true
        }

        override fun getMangaByIdAsFlow(id: Long): Flow<Manga> = flowOf(manga)
        override suspend fun getMangaByUrlAndSourceId(url: String, sourceId: Long): Manga? = null
        override fun getMangaByUrlAndSourceIdAsFlow(url: String, sourceId: Long): Flow<Manga?> = flowOf(null)
        override suspend fun getFavorites(): List<Manga> = listOf(manga)
        override suspend fun getReadMangaNotInLibrary(): List<Manga> = emptyList()
        override suspend fun getLibraryManga(): List<LibraryManga> = emptyList()
        override fun getLibraryMangaAsFlow(): Flow<List<LibraryManga>> = flowOf(emptyList())
        override fun getFavoritesBySourceId(sourceId: Long): Flow<List<Manga>> = flowOf(emptyList())
        override suspend fun getDuplicateLibraryManga(
            id: Long,
            title: String,
        ): List<MangaWithChapterCount> = emptyList()

        override suspend fun getUpcomingManga(
            statuses: Set<Long>,
            excludedCategories: List<Long>,
            includedCategories: List<Long>,
        ): Flow<List<Manga>> = flowOf(emptyList())

        override suspend fun resetViewerFlags(): Boolean = true
        override suspend fun deleteNonLibraryManga(sourceIds: List<Long>, keepReadManga: Boolean) = Unit
        override suspend fun setMangaCategories(mangaId: Long, categoryIds: List<Long>) = Unit
        override suspend fun getExcludedScanlators(mangaId: Long): Set<String> = emptySet()
        override fun getExcludedScanlatorsAsFlow(mangaId: Long): Flow<Set<String>> = flowOf(emptySet())
        override suspend fun setExcludedScanlators(mangaId: Long, excludedScanlators: Set<String>) = Unit
        override suspend fun update(update: MangaUpdate): Boolean = updateAll(listOf(update))
        override suspend fun updateRemote(update: MangaRemoteUpdate): Boolean = true
        override suspend fun updateUserMetadata(id: Long, edits: MangaUserEdits): Boolean = true
        override suspend fun insertNetworkManga(manga: List<Manga>): List<Manga> = manga
    }

    private fun interactor(startFlags: Long): Pair<SetMangaChapterFlags, FakeMangaRepository> {
        val repository = FakeMangaRepository(Manga.create().copy(id = 1, chapterFlags = startFlags))
        return SetMangaChapterFlags(repository) to repository
    }

    @Test
    fun `choosing a sort mode stores it per-title, ascending`() = runTest {
        val (setFlags, repository) = interactor(startFlags = 0L)

        setFlags.awaitSetSortingModeOrFlipOrder(repository.manga, Manga.CHAPTER_SORTING_NUMBER)

        repository.manga.sorting shouldBe Manga.CHAPTER_SORTING_NUMBER
        repository.manga.sortDescending() shouldBe false
    }

    @Test
    fun `choosing the same sort mode again flips the direction`() = runTest {
        val (setFlags, repository) = interactor(
            startFlags = Manga.CHAPTER_SORTING_NUMBER or Manga.CHAPTER_SORT_ASC,
        )

        setFlags.awaitSetSortingModeOrFlipOrder(repository.manga, Manga.CHAPTER_SORTING_NUMBER)

        repository.manga.sorting shouldBe Manga.CHAPTER_SORTING_NUMBER
        repository.manga.sortDescending() shouldBe true
    }

    @Test
    fun `switching sort mode resets the direction to ascending`() = runTest {
        val (setFlags, repository) = interactor(
            startFlags = Manga.CHAPTER_SORTING_NUMBER or Manga.CHAPTER_SORT_DESC,
        )

        setFlags.awaitSetSortingModeOrFlipOrder(repository.manga, Manga.CHAPTER_SORTING_UPLOAD_DATE)

        repository.manga.sorting shouldBe Manga.CHAPTER_SORTING_UPLOAD_DATE
        repository.manga.sortDescending() shouldBe false
    }

    @Test
    fun `sort changes preserve the other per-title chapter flags`() = runTest {
        val otherFlags = Manga.CHAPTER_SHOW_UNREAD or Manga.CHAPTER_SHOW_DOWNLOADED or
            Manga.CHAPTER_DISPLAY_NUMBER
        val (setFlags, repository) = interactor(startFlags = otherFlags)

        setFlags.awaitSetSortingModeOrFlipOrder(repository.manga, Manga.CHAPTER_SORTING_ALPHABET)

        repository.manga.chapterFlags shouldBe
            (otherFlags or Manga.CHAPTER_SORTING_ALPHABET or Manga.CHAPTER_SORT_ASC)
        repository.manga.unreadFilterRaw shouldBe Manga.CHAPTER_SHOW_UNREAD
        repository.manga.displayMode shouldBe Manga.CHAPTER_DISPLAY_NUMBER
    }

    @Test
    fun `flags decode back to the sort the user picked`() {
        val manga = Manga.create().copy(
            chapterFlags = Manga.CHAPTER_SORTING_UPLOAD_DATE or Manga.CHAPTER_SORT_DESC,
        )

        manga.sorting shouldBe Manga.CHAPTER_SORTING_UPLOAD_DATE
        manga.sortDescending() shouldBe true
    }
}
