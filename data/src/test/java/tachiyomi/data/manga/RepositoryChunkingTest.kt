package tachiyomi.data.manga

import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import io.kotest.matchers.collections.shouldHaveSize
import io.kotest.matchers.shouldBe
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Test
import tachiyomi.data.Database
import tachiyomi.data.DatabaseBindings
import tachiyomi.data.chapter.ChapterRepositoryImpl
import tachiyomi.domain.chapter.model.Chapter
import tachiyomi.domain.chapter.model.ChapterUpdate
import tachiyomi.domain.library.service.LibraryPreferences
import tachiyomi.domain.manga.model.Manga
import tachiyomi.domain.manga.model.MangaUpdate

class RepositoryChunkingTest {

    @Test
    fun `getMangasByIds handles more than 999 ids via chunked SQLite queries`(): Unit = runBlocking {
        val driver = JdbcSqliteDriver(JdbcSqliteDriver.IN_MEMORY)
        try {
            Database.Schema.create(driver).await()
            val db = DatabaseBindings.providesDatabase(driver)
            val libraryPreferences = mockk<LibraryPreferences> {
                every { defaultChapterFlags() } returns 0L
            }
            val mangaRepo = MangaRepositoryImpl(db, libraryPreferences)

            val total = 1_250
            val inserted = mangaRepo.insertNetworkManga(
                (1..total).map { idx ->
                    Manga.create().copy(
                        source = 5L,
                        url = "/manga/$idx",
                        title = "Title $idx",
                        remoteTitle = "Title $idx",
                        favoriteAt = 1_700_000_000_000L + idx,
                    )
                },
            )
            inserted shouldHaveSize total

            val fetched = mangaRepo.getMangasByIds(inserted.map { it.id })
            fetched shouldHaveSize total
            fetched.map { it.id }.toSet() shouldBe inserted.map { it.id }.toSet()
        } finally {
            driver.close()
        }
    }

    @Test
    fun `getMangasByIds returns each manga once when a duplicate id falls in a later chunk`(): Unit = runBlocking {
        val driver = JdbcSqliteDriver(JdbcSqliteDriver.IN_MEMORY)
        try {
            Database.Schema.create(driver).await()
            val db = DatabaseBindings.providesDatabase(driver)
            val libraryPreferences = mockk<LibraryPreferences> {
                every { defaultChapterFlags() } returns 0L
            }
            val mangaRepo = MangaRepositoryImpl(db, libraryPreferences)

            val total = 1_250
            val inserted = mangaRepo.insertNetworkManga(
                (1..total).map { idx ->
                    Manga.create().copy(
                        source = 5L,
                        url = "/manga/$idx",
                        title = "Title $idx",
                        remoteTitle = "Title $idx",
                        favoriteAt = 1_700_000_000_000L + idx,
                    )
                },
            )
            // First id repeated at the end: without dedupe it lands in a
            // later chunk and its row comes back twice.
            val fetched = mangaRepo.getMangasByIds(inserted.map { it.id } + inserted.first().id)
            fetched shouldHaveSize total
            fetched.map { it.id }.toSet() shouldBe inserted.map { it.id }.toSet()
        } finally {
            driver.close()
        }
    }

    @Test
    fun `chapter updateFromRemote removes more than 999 chapters via chunked SQLite queries`(): Unit = runBlocking {
        val driver = JdbcSqliteDriver(JdbcSqliteDriver.IN_MEMORY)
        try {
            Database.Schema.create(driver).await()
            val db = DatabaseBindings.providesDatabase(driver)
            val libraryPreferences = mockk<LibraryPreferences> {
                every { defaultChapterFlags() } returns 0L
            }
            val mangaRepo = MangaRepositoryImpl(db, libraryPreferences)
            val chapterRepo = ChapterRepositoryImpl(db)

            val manga = mangaRepo.insertNetworkManga(
                listOf(
                    Manga.create().copy(
                        source = 5L,
                        url = "/manga/big",
                        title = "Big Series",
                        remoteTitle = "Big Series",
                        favoriteAt = 1_700_000_000_000L,
                    ),
                ),
            ).single()

            val totalChapters = 1_250
            val added = chapterRepo.updateFromRemote(
                removedIds = emptyList(),
                added = (1..totalChapters).map { idx ->
                    Chapter.create().copy(
                        mangaId = manga.id,
                        url = "/ch/$idx",
                        name = "Chapter $idx",
                        chapterNumber = idx.toDouble(),
                        sourceOrder = idx.toLong(),
                    )
                },
                updated = emptyList(),
            )
            added shouldHaveSize totalChapters

            chapterRepo.updateFromRemote(
                removedIds = added.map { it.id },
                added = emptyList(),
                updated = emptyList(),
            )
            chapterRepo.getChapterByMangaId(manga.id) shouldBe emptyList()
        } finally {
            driver.close()
        }
    }

    @Test
    fun `sync chapter CAS preserves concurrent progress and independently applies bookmark`(): Unit = runBlocking {
        val driver = JdbcSqliteDriver(JdbcSqliteDriver.IN_MEMORY)
        try {
            Database.Schema.create(driver).await()
            val db = DatabaseBindings.providesDatabase(driver)
            val prefs = mockk<LibraryPreferences> {
                every { defaultChapterFlags() } returns 0L
            }
            val mangaRepo = MangaRepositoryImpl(db, prefs)
            val chapterRepo = ChapterRepositoryImpl(db)
            val manga = mangaRepo.insertNetworkManga(
                listOf(Manga.create().copy(source = 5L, url = "/series", title = "Series", remoteTitle = "Series")),
            ).single()
            val expected = chapterRepo.updateFromRemote(
                removedIds = emptyList(),
                added = listOf(
                    Chapter.create().copy(mangaId = manga.id, url = "/ch/1", name = "Chapter 1", lastPageRead = 1L),
                ),
                updated = emptyList(),
            ).single()
            chapterRepo.update(ChapterUpdate(expected.id) {
                read = true
                lastPageRead = 20L
            })
            chapterRepo.applySyncUpdates(
                listOf(
                    expected to ChapterUpdate(expected.id) {
                        read = false
                        lastPageRead = 5L
                        bookmark = true
                    },
                ),
            )
            val afterRace = checkNotNull(chapterRepo.getChapterById(expected.id))
            afterRace.read shouldBe true
            afterRace.lastPageRead shouldBe 20L
            afterRace.bookmark shouldBe true

            // Reusing a numeric ID for another logical chapter must not accept the old snapshot.
            chapterRepo.applySyncUpdates(
                listOf(
                    afterRace.copy(url = "/previous-chapter") to ChapterUpdate(expected.id) {
                        read = false
                        lastPageRead = 3L
                        bookmark = false
                    },
                ),
            )
            chapterRepo.getChapterById(expected.id) shouldBe afterRace

            // Unchanged progress still applies, despite an independently edited bookmark.
            chapterRepo.update(ChapterUpdate(expected.id) { bookmark = false })
            chapterRepo.applySyncUpdates(
                listOf(
                    afterRace to ChapterUpdate(expected.id) {
                        read = true
                        lastPageRead = 21L
                        bookmark = true
                    },
                ),
            )
            val final = checkNotNull(chapterRepo.getChapterById(expected.id))
            final.lastPageRead shouldBe 21L
            final.bookmark shouldBe false
        } finally {
            driver.close()
        }
    }

    @Test
    fun `sync favorite CAS clears only the membership time and identity it observed`(): Unit = runBlocking {
        val driver = JdbcSqliteDriver(JdbcSqliteDriver.IN_MEMORY)
        try {
            Database.Schema.create(driver).await()
            val db = DatabaseBindings.providesDatabase(driver)
            val prefs = mockk<LibraryPreferences> {
                every { defaultChapterFlags() } returns 0L
            }
            val mangaRepo = MangaRepositoryImpl(db, prefs)
            val expected = mangaRepo.insertNetworkManga(
                listOf(
                    Manga.create().copy(
                        source = 5L,
                        url = "/series",
                        title = "Series",
                        remoteTitle = "Series",
                        favoriteAt = 100L,
                    ),
                ),
            ).single()
            mangaRepo.update(MangaUpdate(expected.id) { favoriteAt = 200L }) shouldBe true
            mangaRepo.removeFavoritesIfUnchanged(listOf(expected))
            val current = mangaRepo.getMangaById(expected.id)
            current.favoriteAt shouldBe 200L
            mangaRepo.removeFavoritesIfUnchanged(listOf(current.copy(url = "/other")))
            mangaRepo.getMangaById(expected.id).favoriteAt shouldBe 200L
            mangaRepo.removeFavoritesIfUnchanged(listOf(current))
            mangaRepo.getMangaById(expected.id).favoriteAt shouldBe null
        } finally {
            driver.close()
        }
    }

    @Test
    fun `sync favorite timestamp CAS preserves concurrent removal`(): Unit = runBlocking {
        verifyFavoriteTimestampCas(removeFirst = true, readdAt = null, expectedFinal = null)
    }

    @Test
    fun `sync favorite timestamp CAS preserves concurrent re-add`(): Unit = runBlocking {
        verifyFavoriteTimestampCas(removeFirst = true, readdAt = 300L, expectedFinal = 300L)
    }

    @Test
    fun `sync favorite timestamp CAS applies uncontested remote update`(): Unit = runBlocking {
        verifyFavoriteTimestampCas(removeFirst = false, readdAt = null, expectedFinal = 75L)
    }

    private suspend fun verifyFavoriteTimestampCas(
        removeFirst: Boolean,
        readdAt: Long?,
        expectedFinal: Long?,
    ) {
        val driver = JdbcSqliteDriver(JdbcSqliteDriver.IN_MEMORY)
        try {
            Database.Schema.create(driver).await()
            val db = DatabaseBindings.providesDatabase(driver)
            val prefs = mockk<LibraryPreferences> {
                every { defaultChapterFlags() } returns 0L
            }
            val repo = MangaRepositoryImpl(db, prefs)
            val expected = repo.insertNetworkManga(
                listOf(
                    Manga.create().copy(
                        source = 5L,
                        url = "/series",
                        title = "Series",
                        remoteTitle = "Series",
                        favoriteAt = 100L,
                    ),
                ),
            ).single()

            repo.updateFavoriteIfUnchanged(expected.copy(url = "/other"), 75L)
            repo.getMangaById(expected.id).favoriteAt shouldBe 100L
            if (removeFirst) {
                repo.update(MangaUpdate(expected.id) { favoriteAt = null }) shouldBe true
            }
            if (readdAt != null) {
                repo.update(MangaUpdate(expected.id) { favoriteAt = readdAt }) shouldBe true
            }
            // Same original snapshot after the intervening local writer commits.
            repo.updateFavoriteIfUnchanged(expected, 75L)
            repo.getMangaById(expected.id).favoriteAt shouldBe expectedFinal
        } finally {
            driver.close()
        }
    }

}
