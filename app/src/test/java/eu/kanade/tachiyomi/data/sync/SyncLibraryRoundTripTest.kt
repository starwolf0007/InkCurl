package eu.kanade.tachiyomi.data.sync

import io.kotest.matchers.shouldBe
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Test
import tachiyomi.domain.category.model.Category
import tachiyomi.domain.category.model.NewCategory
import tachiyomi.domain.category.repository.CategoryRepository
import tachiyomi.domain.chapter.model.Chapter
import tachiyomi.domain.chapter.model.ChapterRemoteUpdate
import tachiyomi.domain.chapter.model.ChapterSummary
import tachiyomi.domain.chapter.model.ChapterUpdate
import tachiyomi.domain.chapter.repository.ChapterRepository
import tachiyomi.domain.history.model.History
import tachiyomi.domain.history.model.HistoryUpdate
import tachiyomi.domain.history.model.HistoryWithRelations
import tachiyomi.domain.history.repository.HistoryRepository
import tachiyomi.domain.library.model.LibraryManga
import tachiyomi.domain.manga.model.Manga
import tachiyomi.domain.manga.model.MangaRemoteUpdate
import tachiyomi.domain.manga.model.MangaUpdate
import tachiyomi.domain.manga.model.MangaUserEdits
import tachiyomi.domain.manga.model.MangaWithChapterCount
import tachiyomi.domain.manga.repository.MangaRepository
import tachiyomi.domain.source.model.StubSource

/**
 * S2 two-device round trips: two independent "devices" (own repositories,
 * own SyncManager, own published record) sharing one fake Drive file.
 * Everything between the repository interface boundary and the file —
 * snapshot, codec, library merge, apply, write-back — is the real
 * production code, as in the S1 round-trip tests.
 */
class SyncLibraryRoundTripTest {

    @Test
    fun `book added on A appears on B with its category and locked title, and its source is named`() = runTest {
        val store = FakeSyncFileStore()
        val deviceA = FakeLibraryDevice(
            store = store,
            installedSources = mapOf(SOURCE_ID to StubSource(SOURCE_ID, "en", "MangaDex")),
        )
        val favourites = deviceA.addCategory("Favourites")
        deviceA.addBook(
            sourceId = SOURCE_ID,
            url = "lady-killer",
            title = "Lady Killer",
            favoriteAt = FAV,
            categories = listOf(favourites),
            edits = MangaUserEdits(title = "Lady Killer (Locked)"),
        )

        deviceA.manager.syncNow() shouldBe SyncManager.Outcome.SUCCESS
        val written = decodeFile(store.content)
        written.version shouldBe 2
        written.manga.map { it.url } shouldBe listOf("lady-killer")
        written.categories.map { it.name } shouldBe listOf("Favourites")

        // B has never seen the book, and does not have the source installed.
        val deviceB = FakeLibraryDevice(store = store)
        deviceB.manager.syncNow() shouldBe SyncManager.Outcome.SUCCESS

        val onB = deviceB.book(SOURCE_ID, "lady-killer")
        onB.favoriteAt shouldBe FAV
        onB.userEdits.title shouldBe "Lady Killer (Locked)"
        onB.title shouldBe "Lady Killer (Locked)"
        (deviceB.categoryByName("Favourites") != null) shouldBe true
        deviceB.categoriesOf(onB.id) shouldBe listOf("Favourites")
        // The missing source is NAMED on B, so Bryan knows what to install.
        deviceB.stubSources.upserted shouldBe listOf(StubSource(SOURCE_ID, "en", "MangaDex"))

        // A second pass on B changes nothing and drops nothing.
        deviceB.manager.syncNow() shouldBe SyncManager.Outcome.SUCCESS
        deviceB.libraryBooks().size shouldBe 1
        decodeFile(store.content).manga.map { it.url } shouldBe listOf("lady-killer")
        decodeFile(store.content).manga.single().sourceName shouldBe "MangaDex"
    }

    @Test
    fun `book removed on B leaves A too, and stays gone`() = runTest {
        val store = FakeSyncFileStore()
        val deviceA = FakeLibraryDevice(
            store = store,
            installedSources = mapOf(SOURCE_ID to StubSource(SOURCE_ID, "en", "MangaDex")),
        )
        deviceA.addBook(sourceId = SOURCE_ID, url = "doomed", title = "Doomed", favoriteAt = FAV)
        deviceA.manager.syncNow() shouldBe SyncManager.Outcome.SUCCESS

        val deviceB = FakeLibraryDevice(store = store)
        deviceB.manager.syncNow() shouldBe SyncManager.Outcome.SUCCESS
        val onB = deviceB.book(SOURCE_ID, "doomed")
        onB.favoriteAt shouldBe FAV

        // B removes it and syncs: the file gains a tombstone, loses the entry.
        deviceB.nowMillisValue = T_REMOVE
        deviceB.removeFromLibrary(onB.id)
        deviceB.manager.syncNow() shouldBe SyncManager.Outcome.SUCCESS
        val afterRemoval = decodeFile(store.content)
        afterRemoval.manga shouldBe emptyList()
        afterRemoval.tombstones.map { it.kind } shouldBe listOf(SyncTombstone.Kind.MANGA)

        // A syncs: the book leaves A's library (the row itself stays).
        deviceA.manager.syncNow() shouldBe SyncManager.Outcome.SUCCESS
        deviceA.book(SOURCE_ID, "doomed").favoriteAt shouldBe null

        // And it does not come back on a further pass.
        deviceA.manager.syncNow() shouldBe SyncManager.Outcome.SUCCESS
        deviceA.book(SOURCE_ID, "doomed").favoriteAt shouldBe null
        decodeFile(store.content).manga shouldBe emptyList()
    }

    @Test
    fun `category rename on A reaches B and the book stays in it`() = runTest {
        val store = FakeSyncFileStore()
        val deviceA = FakeLibraryDevice(
            store = store,
            installedSources = mapOf(SOURCE_ID to StubSource(SOURCE_ID, "en", "MangaDex")),
        )
        val favourites = deviceA.addCategory("Favourites")
        deviceA.addBook(
            sourceId = SOURCE_ID,
            url = "some-book",
            title = "Some Book",
            favoriteAt = FAV,
            categories = listOf(favourites),
        )
        deviceA.manager.syncNow() shouldBe SyncManager.Outcome.SUCCESS

        val deviceB = FakeLibraryDevice(store = store)
        deviceB.manager.syncNow() shouldBe SyncManager.Outcome.SUCCESS
        (deviceB.categoryByName("Favourites") != null) shouldBe true

        deviceA.nowMillisValue = T_RENAME
        deviceA.renameCategory(favourites, "Faves")
        deviceA.manager.syncNow() shouldBe SyncManager.Outcome.SUCCESS

        deviceB.manager.syncNow() shouldBe SyncManager.Outcome.SUCCESS
        deviceB.categoryByName("Favourites") shouldBe null
        (deviceB.categoryByName("Faves") != null) shouldBe true
        deviceB.categoriesOf(deviceB.book(SOURCE_ID, "some-book").id) shouldBe listOf("Faves")
    }

    @Test
    fun `a version 1 file upgrades cleanly and its chapters survive`() = runTest {
        val store = FakeSyncFileStore(
            content = """
                {"version": 1, "chapters": [{"mangaId": 99, "url": "c1", "read": true,
                "lastPageRead": 4, "readAt": "2026-12-01T10:00:00Z"}]}
            """.trimIndent(),
        )
        val device = FakeLibraryDevice(
            store = store,
            installedSources = mapOf(SOURCE_ID to StubSource(SOURCE_ID, "en", "MangaDex")),
        )
        device.addBook(sourceId = SOURCE_ID, url = "fresh", title = "Fresh", favoriteAt = FAV)

        device.manager.syncNow() shouldBe SyncManager.Outcome.SUCCESS

        val written = decodeFile(store.content)
        written.version shouldBe 2
        written.chapters shouldBe listOf(
            SyncChapterEntry(99, "c1", read = true, lastPageRead = 4, readAt = "2026-12-01T10:00:00Z"),
        )
        written.manga.map { it.url } shouldBe listOf("fresh")
    }

    @Test
    fun `first sync on a fresh device is additive in both directions`() = runTest {
        val store = FakeSyncFileStore()
        val deviceA = FakeLibraryDevice(
            store = store,
            installedSources = mapOf(SOURCE_ID to StubSource(SOURCE_ID, "en", "MangaDex")),
        )
        deviceA.addBook(sourceId = SOURCE_ID, url = "one", title = "One", favoriteAt = FAV)
        deviceA.addBook(sourceId = SOURCE_ID, url = "two", title = "Two", favoriteAt = FAV)
        deviceA.manager.syncNow() shouldBe SyncManager.Outcome.SUCCESS

        val deviceB = FakeLibraryDevice(store = store)
        deviceB.manager.syncNow() shouldBe SyncManager.Outcome.SUCCESS
        deviceB.libraryBooks().map { it.url }.sorted() shouldBe listOf("one", "two")

        deviceA.manager.syncNow() shouldBe SyncManager.Outcome.SUCCESS
        deviceA.libraryBooks().map { it.url }.sorted() shouldBe listOf("one", "two")
        decodeFile(store.content).manga.map { it.url } shouldBe listOf("one", "two")
    }

    @Test
    fun `sync now ignores the failure backoff`() = runTest {
        val store = FakeSyncFileStore(writeSucceeds = false)
        val device = FakeLibraryDevice(
            store = store,
            installedSources = mapOf(SOURCE_ID to StubSource(SOURCE_ID, "en", "MangaDex")),
        )
        device.addBook(sourceId = SOURCE_ID, url = "one", title = "One", favoriteAt = FAV)
        device.nowMillisValue = T_SYNC

        device.manager.syncNow() shouldBe SyncManager.Outcome.FAILED

        // Inside the backoff window (past the open rate limit, well inside
        // five minutes), an automatic pass is still suppressed.
        device.nowMillisValue = T_SYNC + 31_000L
        device.manager.syncOnOpen() shouldBe null

        // The explicit Sync now pass runs anyway — and publishes the library.
        store.writeSucceeds = true
        device.manager.syncNow() shouldBe SyncManager.Outcome.SUCCESS
        decodeFile(store.content).manga.map { it.url } shouldBe listOf("one")
    }

    @Test
    fun `restored series survives a pre-restore deletion tombstone after reseed`() = runTest {
        // The other device deleted the series before the restore: the sync
        // file carries only its tombstone, newer than the series' own
        // membership clock.
        val tombstoneFile = SyncFileCodec.encode(
            SyncFileData(
                tombstones = listOf(
                    SyncTombstone(
                        kind = SyncTombstone.Kind.MANGA,
                        sourceId = SOURCE_ID,
                        url = "restored",
                        deletedAt = "2026-12-01T10:00:00Z",
                    ),
                ),
            ),
        )

        // The restoring device: the restore put the series back in the
        // library, and the restorer reseeded sync afterwards.
        val store = FakeSyncFileStore(content = tombstoneFile)
        val device = FakeLibraryDevice(
            store = store,
            installedSources = mapOf(SOURCE_ID to StubSource(SOURCE_ID, "en", "MangaDex")),
        )
        device.addBook(sourceId = SOURCE_ID, url = "restored", title = "Restored", favoriteAt = FAV)
        device.nowMillisValue = T_RESTORE
        device.manager.reseedAfterRestore()

        device.manager.syncNow() shouldBe SyncManager.Outcome.SUCCESS
        device.book(SOURCE_ID, "restored").favoriteAt shouldBe FAV
        val written = decodeFile(store.content)
        written.manga.map { it.url } shouldBe listOf("restored")
        written.tombstones shouldBe emptyList()

        // Control: same restored library, same file, NO reseed — the stale
        // tombstone silently re-deletes the series. This is the failure
        // the reseed (and Bryan's vote for it) exists to prevent.
        val controlStore = FakeSyncFileStore(content = tombstoneFile)
        val control = FakeLibraryDevice(
            store = controlStore,
            installedSources = mapOf(SOURCE_ID to StubSource(SOURCE_ID, "en", "MangaDex")),
        )
        control.addBook(sourceId = SOURCE_ID, url = "restored", title = "Restored", favoriteAt = FAV)
        control.manager.syncNow() shouldBe SyncManager.Outcome.SUCCESS
        control.book(SOURCE_ID, "restored").favoriteAt shouldBe null
    }

    // region Fixtures

    private fun decodeFile(content: String?): SyncFileData {
        val result = SyncFileCodec.decode(content)
        check(result is SyncFileCodec.ParseResult.Ok) { "Expected a parseable sync file, got $result" }
        return result.data
    }

    private class FakeSyncFileStore(
        var configured: Boolean = true,
        var unavailable: Boolean = false,
        var content: String? = null,
        var writeSucceeds: Boolean = true,
    ) : SyncFileStore {
        override suspend fun read(): SyncFileStore.ReadResult = when {
            !configured -> SyncFileStore.ReadResult.NoFolder
            unavailable -> SyncFileStore.ReadResult.Unavailable
            content == null -> SyncFileStore.ReadResult.NotFound
            else -> SyncFileStore.ReadResult.Content(content!!)
        }

        override suspend fun write(text: String): Boolean {
            if (!writeSucceeds) return false
            content = text
            return true
        }
    }

    private class FakeLibraryDevice(
        store: SyncFileStore,
        installedSources: Map<Long, StubSource> = emptyMap(),
        appScope: CoroutineScope = CoroutineScope(SupervisorJob()),
    ) {
        val mangaRows = mutableMapOf<Long, Manga>()
        val categoryRows = mutableMapOf<Long, Category>()
        val membership = mutableMapOf<Long, List<Long>>()
        private var nextMangaId = 1L
        private var nextCategoryId = 1L

        val stubSources = FakeStubSourceRepository()
        val publishedStore = InMemoryPublishedStore()
        var nowMillisValue: Long = T_SYNC

        val manager = SyncManager(
            chapterRepository = EmptyChapterRepository(),
            historyRepository = EmptyHistoryRepository(),
            mangaRepository = FakeMangaRepository(),
            categoryRepository = FakeCategoryRepository(),
            sourceManager = FakeSourceManager(installedSources),
            stubSourceRepository = stubSources,
            publishedStore = publishedStore,
            fileStore = store,
            preferences = SyncPreferences(InMemoryPreferenceStore()),
            appScope = appScope,
            layoutPreferences = emptyLayoutPreferences(),
        ).also { it.nowMillis = { nowMillisValue } }

        fun addCategory(name: String, flags: Long = 0): Category {
            val category = Category(
                id = nextCategoryId++,
                name = name,
                order = categoryRows.size.toLong(),
                flags = flags,
            )
            categoryRows[category.id] = category
            return category
        }

        fun addBook(
            sourceId: Long,
            url: String,
            title: String,
            favoriteAt: Long,
            categories: List<Category> = emptyList(),
            edits: MangaUserEdits = MangaUserEdits(),
        ): Manga {
            val row = Manga.create().copy(
                id = nextMangaId++,
                source = sourceId,
                url = url,
                title = edits.title ?: title,
                remoteTitle = title,
                author = edits.author,
                thumbnailUrl = "https://example.com/$url.jpg",
                favoriteAt = favoriteAt,
                initialized = true,
                userEdits = edits,
            )
            mangaRows[row.id] = row
            if (categories.isNotEmpty()) {
                membership[row.id] = categories.map { it.id }
            }
            return row
        }

        fun removeFromLibrary(mangaId: Long) {
            mangaRows[mangaId]?.let { mangaRows[mangaId] = it.copy(favoriteAt = null) }
        }

        fun renameCategory(category: Category, newName: String) {
            categoryRows[category.id] = category.copy(name = newName)
        }

        fun book(sourceId: Long, url: String): Manga =
            mangaRows.values.first { it.source == sourceId && it.url == url }

        fun libraryBooks(): List<Manga> = mangaRows.values.filter { it.favoriteAt != null }

        fun categoryByName(name: String): Category? = categoryRows.values.firstOrNull { it.name == name }

        fun categoriesOf(mangaId: Long): List<String> =
            membership[mangaId].orEmpty().mapNotNull { categoryRows[it]?.name }

        private inner class FakeMangaRepository : MangaRepository {
            override suspend fun getLibraryManga(): List<LibraryManga> =
                mangaRows.values.filter { it.favoriteAt != null }.map {
                    LibraryManga(
                        manga = it,
                        categories = membership[it.id].orEmpty(),
                        totalChapters = 0,
                        readCount = 0,
                        bookmarkCount = 0,
                        latestUpload = 0,
                        chapterFetchedAt = 0,
                        lastRead = 0,
                    )
                }

            override suspend fun getReadMangaNotInLibrary(): List<Manga> = emptyList()

            override suspend fun getMangaById(id: Long): Manga = mangaRows.getValue(id)
            override fun getMangaByIdAsFlow(id: Long): Flow<Manga> = throw UnsupportedOperationException()
            override suspend fun getMangaByUrlAndSourceId(url: String, sourceId: Long): Manga? =
                mangaRows.values.firstOrNull { it.url == url && it.source == sourceId }
            override fun getMangaByUrlAndSourceIdAsFlow(url: String, sourceId: Long): Flow<Manga?> =
                throw UnsupportedOperationException()
            override suspend fun getFavorites(): List<Manga> =
                mangaRows.values.filter { it.favoriteAt != null }
            override fun getLibraryMangaAsFlow(): Flow<List<LibraryManga>> =
                throw UnsupportedOperationException()
            override fun getFavoritesBySourceId(sourceId: Long): Flow<List<Manga>> =
                throw UnsupportedOperationException()
            override suspend fun getDuplicateLibraryManga(
                id: Long,
                title: String,
            ): List<MangaWithChapterCount> = throw UnsupportedOperationException()
            override suspend fun getUpcomingManga(
                statuses: Set<Long>,
                excludedCategories: List<Long>,
                includedCategories: List<Long>,
            ): Flow<List<Manga>> = throw UnsupportedOperationException()
            override suspend fun resetViewerFlags(): Boolean = throw UnsupportedOperationException()
            override suspend fun deleteNonLibraryManga(sourceIds: List<Long>, keepReadManga: Boolean) =
                throw UnsupportedOperationException()
            override suspend fun setMangaCategories(mangaId: Long, categoryIds: List<Long>) {
                membership[mangaId] = categoryIds
            }
            override suspend fun getExcludedScanlators(mangaId: Long): Set<String> =
                throw UnsupportedOperationException()
            override fun getExcludedScanlatorsAsFlow(mangaId: Long): Flow<Set<String>> =
                throw UnsupportedOperationException()
            override suspend fun setExcludedScanlators(mangaId: Long, excludedScanlators: Set<String>) =
                throw UnsupportedOperationException()
            override suspend fun update(update: MangaUpdate): Boolean {
                val row = mangaRows[update.id] ?: return false
                if (update.isSet(MangaUpdate::favoriteAt)) {
                    mangaRows[update.id] = row.copy(favoriteAt = update.favoriteAt)
                }
                return true
            }
            override suspend fun updateRemote(update: MangaRemoteUpdate): Boolean =
                throw UnsupportedOperationException()
            override suspend fun updateUserMetadata(id: Long, edits: MangaUserEdits): Boolean {
                val row = mangaRows[id] ?: return false
                mangaRows[id] = row.copy(
                    userEdits = edits,
                    title = edits.title ?: row.remoteTitle,
                    author = edits.author ?: row.remoteAuthor,
                    artist = edits.artist ?: row.remoteArtist,
                    description = edits.description ?: row.remoteDescription,
                    genre = edits.genre ?: row.remoteGenre,
                    status = edits.status ?: row.remoteStatus,
                )
                return true
            }
            override suspend fun removeFavoritesIfUnchanged(snapshots: List<Manga>) =
                removeFavoritesIfUnchangedInMemory(snapshots)

            override suspend fun updateFavoriteIfUnchanged(snapshot: Manga, favoriteAt: Long) =
                updateFavoriteIfUnchangedInMemory(snapshot, favoriteAt)

            override suspend fun updateAll(mangaUpdates: List<MangaUpdate>): Boolean =
                mangaUpdates.all { update(it) }
            override suspend fun insertNetworkManga(manga: List<Manga>): List<Manga> = manga.map {
                val stored = it.copy(id = nextMangaId++)
                mangaRows[stored.id] = stored
                stored
            }
        }

        private inner class FakeCategoryRepository : CategoryRepository {
            override suspend fun get(id: Long): Category? = categoryRows[id]
            override suspend fun getAll(): List<Category> = categoryRows.values.sortedBy { it.order }
            override fun getAllAsFlow(): Flow<List<Category>> = emptyFlow()
            override suspend fun getCategoriesByMangaId(mangaId: Long): List<Category> =
                membership[mangaId].orEmpty().mapNotNull { categoryRows[it] }
            override fun getCategoriesByMangaIdAsFlow(mangaId: Long): Flow<List<Category>> = emptyFlow()
            override suspend fun insert(category: NewCategory) {
                val id = nextCategoryId++
                categoryRows[id] = Category(
                    id = id,
                    name = category.name,
                    order = (categoryRows.values.maxOfOrNull { it.order } ?: -1L) + 1L,
                    flags = category.flags,
                )
            }
            override suspend fun insertAll(categories: List<NewCategory>) =
                categories.forEach { insert(it) }
            override suspend fun updateName(categoryId: Long, name: String) {
                categoryRows[categoryId]?.let { categoryRows[categoryId] = it.copy(name = name) }
            }
            override suspend fun updateFlags(categoryId: Long, flags: Long) {
                categoryRows[categoryId]?.let { categoryRows[categoryId] = it.copy(flags = flags) }
            }
            override suspend fun updateAllFlags(flags: Long) = Unit
            override suspend fun updateAllOrders(orderedIds: List<Long>) {
                orderedIds.forEachIndexed { index, id ->
                    categoryRows[id]?.let { categoryRows[id] = it.copy(order = index.toLong()) }
                }
            }
            override suspend fun delete(categoryId: Long) {
                categoryRows.remove(categoryId)
                membership.keys.toList().forEach { mangaId ->
                    membership[mangaId] = membership[mangaId].orEmpty() - categoryId
                }
            }
        }
    }

    private class EmptyChapterRepository : ChapterRepository {
        override suspend fun update(chapterUpdate: ChapterUpdate) = Unit
        override suspend fun applySyncUpdates(updates: List<Pair<Chapter, ChapterUpdate>>) =
            applySyncUpdatesInMemory(updates)

        override suspend fun updateAll(chapterUpdates: List<ChapterUpdate>) = Unit
        override suspend fun getChapterByMangaId(
            mangaId: Long,
            applyScanlatorFilter: Boolean,
        ): List<Chapter> = emptyList()
        override suspend fun getChapterById(id: Long): Chapter? = null
        override suspend fun getChapterByUrlAndMangaId(url: String, mangaId: Long): Chapter? = null
        override suspend fun updateFromRemote(
            removedIds: List<Long>,
            added: List<Chapter>,
            updated: List<ChapterRemoteUpdate>,
        ): List<Chapter> = throw UnsupportedOperationException()
        override suspend fun getChapterSummaryByMangaId(mangaId: Long): ChapterSummary =
            throw UnsupportedOperationException()
        override suspend fun getScanlatorsByMangaId(mangaId: Long): List<String> =
            throw UnsupportedOperationException()
        override fun getScanlatorsByMangaIdAsFlow(mangaId: Long): Flow<List<String>> =
            throw UnsupportedOperationException()
        override suspend fun getBookmarkedChaptersByMangaId(mangaId: Long): List<Chapter> =
            throw UnsupportedOperationException()
        override suspend fun getChapterByMangaIdAsFlow(
            mangaId: Long,
            applyScanlatorFilter: Boolean,
        ): Flow<List<Chapter>> = throw UnsupportedOperationException()
    }

    private class EmptyHistoryRepository : HistoryRepository {
        override suspend fun getHistoryByMangaId(mangaId: Long): List<History> = emptyList()
        override fun getHistory(query: String): Flow<List<HistoryWithRelations>> = emptyFlow()
        override suspend fun getLastHistory(): HistoryWithRelations? = null
        override suspend fun getTotalReadDuration(): Long = 0
        override suspend fun resetHistory(historyId: Long) = Unit
        override suspend fun resetHistoryByMangaId(mangaId: Long) = Unit
        override suspend fun deleteAllHistory(): Boolean = true
        override suspend fun deleteResetHistory() = Unit
        override suspend fun upsertHistory(historyUpdate: HistoryUpdate) = Unit
    }

    private companion object {
        const val SOURCE_ID = 5L
        const val FAV = 1_690_000_000_000L
        const val T_SYNC = 1_700_000_000_000L
        const val T_REMOVE = 1_700_000_500_000L
        const val T_RENAME = 1_700_000_900_000L

        /** After the 2026-12-01 tombstone in the reseed test. */
        const val T_RESTORE = 1_800_000_000_000L
    }
}
