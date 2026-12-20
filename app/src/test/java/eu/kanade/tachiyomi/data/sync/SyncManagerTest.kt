package eu.kanade.tachiyomi.data.sync

import eu.kanade.tachiyomi.data.library.LayoutPreferenceStore
import eu.kanade.tachiyomi.data.library.LayoutPreferenceTransfer
import io.kotest.matchers.shouldBe
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import java.time.Instant
import java.util.Date
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import org.junit.jupiter.api.Test
import tachiyomi.domain.chapter.model.Chapter
import tachiyomi.domain.chapter.model.ChapterRemoteUpdate
import tachiyomi.domain.chapter.model.ChapterSummary
import tachiyomi.domain.chapter.model.ChapterUpdate
import tachiyomi.domain.chapter.repository.ChapterRepository
import tachiyomi.domain.family.FamilyModePreferences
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

/**
 * SyncManager against fake repositories and a fake file store — the closest
 * equivalent to a two-database round trip this codebase's test harness
 * supports (there is no SQLDelight test driver anywhere in the repo's
 * tests). Two independent "devices" (own repositories, own SyncManager)
 * share one fake Drive file; everything between the repository interface
 * boundary and the file — snapshot, codec, merge, apply, write-back — is
 * the real production code.
 */
class SyncManagerTest {

    @Test
    fun `layout preferences apply only after successful conditional publication`() = runTest {
        val key = LayoutPreferenceTransfer.BLOCK
        val layout = Json.parseToJsonElement(
            """{"version":1,"categories":{},"profiles":{"TabletLandscape":{"columns":5,"updatedAt":123}}}""",
        ) as JsonObject
        val store = FakeSyncFileStore(
            content = SyncFileCodec.encode(SyncFileData(unknownFields = mapOf(key to layout))),
            writeSucceeds = false,
        )
        val layoutPreferences = emptyLayoutPreferences()
        every { layoutPreferences.acceptsPortable(layout) } returns true
        coEvery { layoutPreferences.importLayout(layout) } returns Unit
        val device = FakeDevice(store, emptyList(), emptyList(), emptyList(), layoutPreferences = layoutPreferences)

        device.manager.syncNow() shouldBe SyncManager.Outcome.FAILED
        coVerify(exactly = 0) { layoutPreferences.importLayout(any(), any()) }

        store.writeSucceeds = true
        device.manager.syncNow() shouldBe SyncManager.Outcome.SUCCESS
        coVerify(exactly = 1) { layoutPreferences.importLayout(layout) }
        val published = SyncFileCodec.decode(checkNotNull(store.content)) as SyncFileCodec.ParseResult.Ok
        published.data.unknownFields[key] shouldBe layout
    }

    @Test
    fun `restricted sync requires folder approval and separate approval for Sync now`() = runTest {
        val store = FakeSyncFileStore()
        val device = FakeDevice(
            store = store,
            manga = listOf(manga(1).copy(source = 42L, favoriteAt = T1.toEpochMilli())),
            chapters = listOf(chapter(id = 11, mangaId = 1, url = "c1", read = true, page = 12)),
            histories = listOf(history(chapterId = 11, at = T2)),
        )
        val manager = device.manager
        val folder = "content://provider/tree/parent"
        device.familyPreferences.enabled.set(true)
        manager.setSyncFolder(folder)
        device.preferences.syncFolderUri.get() shouldBe ""

        // A folder configured before upgrade or restored from backup is not approved.
        device.preferences.syncFolderUri.set(folder)
        manager.syncOnLaunch() shouldBe SyncManager.Outcome.PARENT_AUTHORIZATION_REQUIRED
        manager.syncNow(parentAuthorized = true, expectedFolderUri = folder) shouldBe
            SyncManager.Outcome.PARENT_AUTHORIZATION_REQUIRED
        store.readCount shouldBe 0
        store.writeCount shouldBe 0

        manager.setSyncFolder(folder, parentAuthorized = true)
        manager.syncNow() shouldBe SyncManager.Outcome.PARENT_AUTHORIZATION_REQUIRED
        store.readCount shouldBe 0

        manager.syncNow(parentAuthorized = true, expectedFolderUri = folder) shouldBe SyncManager.Outcome.SUCCESS
        val published = SyncFileCodec.decode(store.content) as SyncFileCodec.ParseResult.Ok
        published.data.manga.map { it.title } shouldBe listOf("Manga 1")
        published.data.chapters.map { it.lastPageRead } shouldBe listOf(12L)
        manager.syncNow() shouldBe SyncManager.Outcome.PARENT_AUTHORIZATION_REQUIRED
        manager.syncOnLaunch() shouldBe SyncManager.Outcome.SUCCESS

        // A restored setting cannot redirect automatic sync or reuse a pending manual approval.
        device.preferences.syncFolderUri.set("content://provider/tree/other")
        manager.syncNow(parentAuthorized = true, expectedFolderUri = folder) shouldBe
            SyncManager.Outcome.PARENT_AUTHORIZATION_REQUIRED
        manager.syncOnLaunch() shouldBe SyncManager.Outcome.PARENT_AUTHORIZATION_REQUIRED
        store.writeCount shouldBe 2

        manager.setSyncFolder("")
        device.familyPreferences.approvedSyncFolder.get() shouldBe ""
    }

    // region Round trip

    @Test
    fun `round trip - progress written by device A lands on device B and merges back`() = runTest {
        val store = FakeSyncFileStore()

        val deviceA = FakeDevice(
            store = store,
            manga = listOf(manga(1)),
            chapters = listOf(
                chapter(id = 11, mangaId = 1, url = "c1", read = true, page = 12),
                chapter(id = 12, mangaId = 1, url = "c2", read = false, page = 3),
                chapter(id = 13, mangaId = 1, url = "c3"), // untouched: no progress, no history
            ),
            histories = listOf(history(chapterId = 11, at = T2), history(chapterId = 12, at = T2)),
        )

        deviceA.manager.syncNow() shouldBe SyncManager.Outcome.SUCCESS

        // The file holds exactly the two progressed chapters — never the untouched one.
        val afterA = decodeEntries(store.content)
        afterA.map { it.key() } shouldBe listOf(SyncKey(1, "c1"), SyncKey(1, "c2"))
        afterA[0] shouldBe SyncChapterEntry(1, "c1", read = true, lastPageRead = 12, readAt = T2_ISO)
        afterA[1] shouldBe SyncChapterEntry(1, "c2", read = false, lastPageRead = 3, readAt = T2_ISO)

        val deviceB = FakeDevice(
            store = store,
            manga = listOf(manga(1)),
            chapters = listOf(
                chapter(id = 21, mangaId = 1, url = "c1", read = false, page = 1),
                chapter(id = 22, mangaId = 1, url = "c2", read = true, page = 20),
                chapter(id = 24, mangaId = 1, url = "c4", read = true, page = 7),
            ),
            histories = listOf(
                history(chapterId = 21, at = T1),
                history(chapterId = 22, at = T1),
                history(chapterId = 24, at = T3),
            ),
        )

        deviceB.manager.syncNow() shouldBe SyncManager.Outcome.SUCCESS

        // A's newer read wins outright on c1.
        deviceB.chapter(21).read shouldBe true
        deviceB.chapter(21).lastPageRead shouldBe 12
        // On c2 A's clock is newer, so A's page wins — but B's read mark cannot regress.
        deviceB.chapter(22).read shouldBe true
        deviceB.chapter(22).lastPageRead shouldBe 3
        // B's own chapter is untouched by the merge.
        deviceB.chapter(24).read shouldBe true
        deviceB.chapter(24).lastPageRead shouldBe 7

        // First sync is additive: B's own progress was published, not wiped.
        val afterB = decodeEntries(store.content)
        afterB.map { it.key() } shouldBe listOf(SyncKey(1, "c1"), SyncKey(1, "c2"), SyncKey(1, "c4"))
        afterB.first { it.url == "c2" } shouldBe
            SyncChapterEntry(1, "c2", read = true, lastPageRead = 3, readAt = T2_ISO)
        afterB.first { it.url == "c4" } shouldBe
            SyncChapterEntry(1, "c4", read = true, lastPageRead = 7, readAt = T3_ISO)

        // A syncs again: it learns c2 became read, and the file keeps B's c4
        // even though A has no such chapter.
        deviceA.manager.syncNow() shouldBe SyncManager.Outcome.SUCCESS
        deviceA.chapter(12).read shouldBe true
        deviceA.chapter(12).lastPageRead shouldBe 3
        decodeEntries(store.content).map { it.key() } shouldBe
            listOf(SyncKey(1, "c1"), SyncKey(1, "c2"), SyncKey(1, "c4"))

        // And the whole system is idempotent once converged.
        val bUpdates = deviceB.chapterRepo.appliedUpdates.size
        deviceB.manager.syncNow() shouldBe SyncManager.Outcome.SUCCESS
        deviceB.chapterRepo.appliedUpdates.size shouldBe bUpdates
    }

    @Test
    fun `bookmarks publish, apply on the other device, and never clear`() = runTest {
        val store = FakeSyncFileStore()

        // Device A: c1 read and bookmarked; c2 read, not bookmarked.
        val deviceA = FakeDevice(
            store = store,
            manga = listOf(manga(1)),
            chapters = listOf(
                chapter(id = 11, mangaId = 1, url = "c1", read = true, page = 12, bookmark = true),
                chapter(id = 12, mangaId = 1, url = "c2", read = true, page = 4),
            ),
            histories = listOf(history(chapterId = 11, at = T2), history(chapterId = 12, at = T2)),
        )
        deviceA.manager.syncNow() shouldBe SyncManager.Outcome.SUCCESS

        // Publish carries the local bookmarks — including on c2, as false.
        val afterA = decodeEntries(store.content)
        afterA.first { it.url == "c1" }.bookmark shouldBe true
        afterA.first { it.url == "c2" }.bookmark shouldBe false

        // Device B: c1 untouched and unbookmarked; c2 bookmarked locally but
        // otherwise untouched (no read, no page, no history) — its bookmark
        // alone is syncable state, so B publishes it too.
        val deviceB = FakeDevice(
            store = store,
            manga = listOf(manga(1)),
            chapters = listOf(
                chapter(id = 21, mangaId = 1, url = "c1"),
                chapter(id = 22, mangaId = 1, url = "c2", bookmark = true),
            ),
            histories = emptyList(),
        )
        deviceB.manager.syncNow() shouldBe SyncManager.Outcome.SUCCESS

        // Apply set A's bookmark on B's c1...
        deviceB.chapter(21).bookmark shouldBe true
        // ...and B's own bookmark on c2 survived a merge whose other side
        // (A's published entry) said bookmark = false: applying an OR-merged
        // entry can set a bookmark, never clear one.
        deviceB.chapter(22).bookmark shouldBe true

        // The write-back keeps both bookmarks: c2's merged entry is A's
        // read state OR'd with B's bookmark. Since 2b the entry also
        // carries B's bookmarkUpdatedAt stamp; the stamp's exact value
        // comes from the manager's clock, so the expectation takes it
        // from the produced entry and separately requires it to be set.
        val afterB = decodeEntries(store.content)
        afterB.first { it.url == "c1" }.bookmark shouldBe true
        val c2AfterB = afterB.first { it.url == "c2" }
        (c2AfterB.bookmarkUpdatedAt != null) shouldBe true
        c2AfterB shouldBe
            SyncChapterEntry(
                1, "c2", read = true, lastPageRead = 4, readAt = T2_ISO, bookmark = true,
                bookmarkUpdatedAt = c2AfterB.bookmarkUpdatedAt,
            )

        // A syncs again and picks up the c2 bookmark B added.
        deviceA.manager.syncNow() shouldBe SyncManager.Outcome.SUCCESS
        deviceA.chapter(12).bookmark shouldBe true
    }

    @Test
    fun `manga id divergence still syncs by url`() = runTest {
        val store = FakeSyncFileStore()
        val deviceA = FakeDevice(
            store = store,
            manga = listOf(manga(1)),
            chapters = listOf(chapter(id = 11, mangaId = 1, url = "c1", read = true, page = 12)),
            histories = listOf(history(chapterId = 11, at = T2)),
        )
        deviceA.manager.syncNow() shouldBe SyncManager.Outcome.SUCCESS

        // Same library, but built independently on this device: the manga got id 7.
        val deviceB = FakeDevice(
            store = store,
            manga = listOf(manga(7)),
            chapters = listOf(chapter(id = 71, mangaId = 7, url = "c1", read = false, page = 1)),
            histories = listOf(history(chapterId = 71, at = T1)),
        )
        deviceB.manager.syncNow() shouldBe SyncManager.Outcome.SUCCESS

        deviceB.chapter(71).read shouldBe true
        deviceB.chapter(71).lastPageRead shouldBe 12
        // The write-back carries the chapter once, under this device's key —
        // no duplicate entries for the same chapter under two manga ids.
        val entries = decodeEntries(store.content)
        entries.count { it.url == "c1" } shouldBe 1
        entries.single { it.url == "c1" }.mangaId shouldBe 7
    }

    // endregion

    // region Degraded states

    @Test
    fun `no folder configured does nothing`() = runTest {
        val store = FakeSyncFileStore(configured = false)
        val device = progressedDevice(store)

        device.manager.syncNow() shouldBe SyncManager.Outcome.NOT_CONFIGURED
        store.writeCount shouldBe 0
        device.chapterRepo.appliedUpdates shouldBe emptyList()
    }

    @Test
    fun `unavailable folder leaves local data untouched`() = runTest {
        val store = FakeSyncFileStore(unavailable = true)
        val device = progressedDevice(store)

        device.manager.syncNow() shouldBe SyncManager.Outcome.FOLDER_UNAVAILABLE
        store.writeCount shouldBe 0
        device.chapterRepo.appliedUpdates shouldBe emptyList()
        device.chapter(11).lastPageRead shouldBe 12
    }

    @Test
    fun `corrupt file leaves local data and the file itself untouched`() = runTest {
        val store = FakeSyncFileStore(content = "{ this is not the sync file")
        val device = progressedDevice(store)

        device.manager.syncNow() shouldBe SyncManager.Outcome.FILE_CORRUPT
        store.content shouldBe "{ this is not the sync file"
        store.writeCount shouldBe 0
        device.chapterRepo.appliedUpdates shouldBe emptyList()
        device.chapter(11).read shouldBe true
        device.chapter(11).lastPageRead shouldBe 12
    }

    @Test
    fun `empty file is treated as fresh and healed with local progress`() = runTest {
        val store = FakeSyncFileStore(content = "")
        val device = progressedDevice(store)

        device.manager.syncNow() shouldBe SyncManager.Outcome.SUCCESS
        decodeEntries(store.content).map { it.key() } shouldBe listOf(SyncKey(1, "c1"))
    }

    @Test
    fun `missing file is created with local progress`() = runTest {
        val store = FakeSyncFileStore(content = null)
        val device = progressedDevice(store)

        device.manager.syncNow() shouldBe SyncManager.Outcome.SUCCESS
        decodeEntries(store.content) shouldBe listOf(
            SyncChapterEntry(1, "c1", read = true, lastPageRead = 12, readAt = T2_ISO),
        )
    }

    @Test
    fun `write failure reports FAILED and keeps local progress`() = runTest {
        val store = FakeSyncFileStore(writeSucceeds = false)
        val device = progressedDevice(store)

        device.manager.syncNow() shouldBe SyncManager.Outcome.FAILED
        device.chapter(11).read shouldBe true
        device.chapter(11).lastPageRead shouldBe 12
    }

    @Test
    fun `degraded notice is consumed once per incident`() = runTest {
        val store = FakeSyncFileStore(unavailable = true)
        val device = progressedDevice(store)

        device.manager.syncNow() shouldBe SyncManager.Outcome.FOLDER_UNAVAILABLE
        device.manager.consumeDegradedNotice() shouldBe true
        device.manager.consumeDegradedNotice() shouldBe false

        // Still broken: no second notice for the same incident.
        device.manager.syncNow() shouldBe SyncManager.Outcome.FOLDER_UNAVAILABLE
        device.manager.consumeDegradedNotice() shouldBe false

        // Recovery clears the slate; a later incident notifies again.
        store.unavailable = false
        device.manager.syncNow() shouldBe SyncManager.Outcome.SUCCESS
        store.unavailable = true
        device.manager.syncNow() shouldBe SyncManager.Outcome.FOLDER_UNAVAILABLE
        device.manager.consumeDegradedNotice() shouldBe true
    }

    @Test
    fun `write failure arms the degraded notice once`() = runTest {
        val store = FakeSyncFileStore(writeSucceeds = false)
        val device = progressedDevice(store)

        // FAILED used to be the silent outcome: no notice armed, nothing
        // shown. It must behave like the other degraded outcomes.
        device.manager.syncNow() shouldBe SyncManager.Outcome.FAILED
        device.manager.consumeDegradedNotice() shouldBe true
        device.manager.consumeDegradedNotice() shouldBe false
    }

    @Test
    fun `last outcome and time are recorded for the settings status line`() = runTest {
        var now = 1_700_000_000_000L
        val store = FakeSyncFileStore()
        val device = progressedDevice(store)
        device.manager.nowMillis = { now }

        device.manager.syncNow() shouldBe SyncManager.Outcome.SUCCESS
        device.preferences.lastSyncOutcome.get() shouldBe SyncManager.Outcome.SUCCESS.name
        device.preferences.lastSyncAt.get() shouldBe now

        store.writeSucceeds = false
        now += 60_000L
        device.manager.syncNow() shouldBe SyncManager.Outcome.FAILED
        device.preferences.lastSyncOutcome.get() shouldBe SyncManager.Outcome.FAILED.name
        device.preferences.lastSyncAt.get() shouldBe now
    }

    // endregion

    // region Failure backoff (trigger discipline)

    @Test
    fun `failure backoff suppresses automatic passes inside the window`() = runTest {
        var now = 1_700_000_000_000L
        val store = FakeSyncFileStore(writeSucceeds = false)
        val device = progressedDevice(store, appScope = backgroundScope)
        device.manager.nowMillis = { now }

        device.manager.syncNow() shouldBe SyncManager.Outcome.FAILED
        store.readCount shouldBe 1

        // Clean resume inside the window: no pass, no store IO at all.
        device.manager.syncOnOpen() shouldBe null
        store.readCount shouldBe 1

        // Reader progress inside the window: the debounce fires, but the
        // pass itself is suppressed.
        device.manager.onReaderProgressSaved()
        advanceTimeBy(10_001L)
        runCurrent()
        store.readCount shouldBe 1

        // Background flush inside the window: also suppressed.
        device.manager.onAppBackground()
        runCurrent()
        store.readCount shouldBe 1

        // Explicit passes ignore the backoff — they are how recovery proves itself.
        device.manager.syncNow() shouldBe SyncManager.Outcome.FAILED
        store.readCount shouldBe 2

        // After the window (5 min backoff + the 10 s debounce), the still
        // dirty state publishes again on resume.
        now += 5 * 60_000L + 10_001L
        device.manager.syncOnOpen() shouldBe SyncManager.Outcome.FAILED
        store.readCount shouldBe 3
    }

    @Test
    fun `success clears the failure backoff`() = runTest {
        var now = 1_700_000_000_000L
        val store = FakeSyncFileStore(writeSucceeds = false)
        val device = progressedDevice(store, appScope = backgroundScope)
        device.manager.nowMillis = { now }

        device.manager.syncNow() shouldBe SyncManager.Outcome.FAILED
        store.writeSucceeds = true
        device.manager.syncNow() shouldBe SyncManager.Outcome.SUCCESS
        val readsAfterRecovery = store.readCount

        // 31 s later: past the open rate limit but well inside what the
        // backoff window would have been — the resume runs, so the success
        // really did clear it.
        now += 31_000L
        device.manager.syncOnOpen() shouldBe SyncManager.Outcome.SUCCESS
        store.readCount shouldBe readsAfterRecovery + 1
    }

    @Test
    fun `folder change clears the failure backoff`() = runTest {
        var now = 1_700_000_000_000L
        val store = FakeSyncFileStore(writeSucceeds = false)
        val device = progressedDevice(store, appScope = backgroundScope)
        device.manager.nowMillis = { now }

        device.manager.syncNow() shouldBe SyncManager.Outcome.FAILED
        store.readCount shouldBe 1

        device.manager.onFolderChanged()

        // Immediately — deep inside the old backoff window — a resume runs.
        device.manager.syncOnOpen() shouldBe SyncManager.Outcome.FAILED
        store.readCount shouldBe 2
    }

    // endregion

    // region Fixtures

    private fun progressedDevice(
        store: FakeSyncFileStore,
        appScope: CoroutineScope = CoroutineScope(SupervisorJob()),
    ): FakeDevice = FakeDevice(
        store = store,
        manga = listOf(manga(1)),
        chapters = listOf(chapter(id = 11, mangaId = 1, url = "c1", read = true, page = 12)),
        histories = listOf(history(chapterId = 11, at = T2)),
        appScope = appScope,
    )

    private fun decodeEntries(content: String?): List<SyncChapterEntry> {
        val result = SyncFileCodec.decode(content)
        check(result is SyncFileCodec.ParseResult.Ok) { "Expected a parseable sync file, got $result" }
        return result.data.chapters
    }

    private fun manga(id: Long): Manga = Manga.create().copy(id = id, url = "manga-$id", title = "Manga $id")

    private fun chapter(
        id: Long,
        mangaId: Long,
        url: String,
        read: Boolean = false,
        page: Long = 0,
        bookmark: Boolean = false,
    ): Chapter = Chapter.create().copy(
        id = id,
        mangaId = mangaId,
        url = url,
        read = read,
        lastPageRead = page,
        bookmark = bookmark,
    )

    private fun history(chapterId: Long, at: Instant): History =
        History.create().copy(chapterId = chapterId, readAt = Date.from(at))

    private class FakeDevice(
        store: SyncFileStore,
        manga: List<Manga>,
        chapters: List<Chapter>,
        histories: List<History>,
        appScope: CoroutineScope = CoroutineScope(SupervisorJob()),
        layoutPreferences: LayoutPreferenceStore = emptyLayoutPreferences(),
    ) {
        val chapterRepo = FakeChapterRepository(chapters)
        private val historyRepo = FakeHistoryRepository(
            histories = histories,
            mangaIdByChapterId = chapters.associate { it.id to it.mangaId },
        )
        private val mangaRepo = FakeMangaRepository(manga)
        val preferences = SyncPreferences(InMemoryPreferenceStore())
        val familyPreferences = FamilyModePreferences(InMemoryPreferenceStore())
        val manager = SyncManager(
            chapterRepository = chapterRepo,
            historyRepository = historyRepo,
            mangaRepository = mangaRepo,
            categoryRepository = FakeCategoryRepository(),
            sourceManager = FakeSourceManager(),
            stubSourceRepository = FakeStubSourceRepository(),
            publishedStore = InMemoryPublishedStore(),
            fileStore = store,
            preferences = preferences,
            appScope = appScope,
            layoutPreferences = layoutPreferences,
            familyPreferences = familyPreferences,
        )

        fun chapter(id: Long): Chapter = chapterRepo.chapters.getValue(id)
    }

    private class FakeSyncFileStore(
        var configured: Boolean = true,
        var unavailable: Boolean = false,
        var content: String? = null,
        var writeSucceeds: Boolean = true,
    ) : SyncFileStore {
        var writeCount = 0
            private set
        var readCount = 0
            private set

        override suspend fun read(): SyncFileStore.ReadResult {
            readCount++
            return when {
                !configured -> SyncFileStore.ReadResult.NoFolder
                unavailable -> SyncFileStore.ReadResult.Unavailable
                content == null -> SyncFileStore.ReadResult.NotFound
                else -> SyncFileStore.ReadResult.Content(content!!)
            }
        }

        override suspend fun write(text: String): Boolean {
            writeCount++
            if (!writeSucceeds) return false
            content = text
            return true
        }
    }

    private class FakeChapterRepository(chapters: List<Chapter>) : ChapterRepository {
        val chapters: MutableMap<Long, Chapter> = chapters.associateBy { it.id }.toMutableMap()
        val appliedUpdates = mutableListOf<ChapterUpdate>()

        override suspend fun update(chapterUpdate: ChapterUpdate) = apply(chapterUpdate)

        override suspend fun updateAll(chapterUpdates: List<ChapterUpdate>) = chapterUpdates.forEach(::apply)

        private fun apply(update: ChapterUpdate) {
            appliedUpdates += update
            val current = chapters.getValue(update.id)
            chapters[update.id] = current.copy(
                read = update.read ?: current.read,
                bookmark = update.bookmark ?: current.bookmark,
                lastPageRead = update.lastPageRead ?: current.lastPageRead,
                dateFetch = update.dateFetch ?: current.dateFetch,
            )
        }

        override suspend fun getChapterByMangaId(mangaId: Long, applyScanlatorFilter: Boolean): List<Chapter> =
            chapters.values.filter { it.mangaId == mangaId }

        override suspend fun getChapterById(id: Long): Chapter? = chapters[id]

        override suspend fun getChapterByUrlAndMangaId(url: String, mangaId: Long): Chapter? =
            chapters.values.firstOrNull { it.url == url && it.mangaId == mangaId }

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

    private class FakeHistoryRepository(
        private val histories: List<History>,
        private val mangaIdByChapterId: Map<Long, Long>,
    ) : HistoryRepository {
        override suspend fun getHistoryByMangaId(mangaId: Long): List<History> =
            histories.filter { mangaIdByChapterId[it.chapterId] == mangaId }

        override fun getHistory(query: String): Flow<List<HistoryWithRelations>> = emptyFlow()
        override suspend fun getLastHistory(): HistoryWithRelations? = null
        override suspend fun getTotalReadDuration(): Long = 0
        override suspend fun resetHistory(historyId: Long) = Unit
        override suspend fun resetHistoryByMangaId(mangaId: Long) = Unit
        override suspend fun deleteAllHistory(): Boolean = true
        override suspend fun deleteResetHistory() = Unit
        override suspend fun upsertHistory(historyUpdate: HistoryUpdate) = Unit
    }

    private class FakeMangaRepository(
        private val library: List<Manga>,
        private val readOutsideLibrary: List<Manga> = emptyList(),
    ) : MangaRepository {
        override suspend fun getLibraryManga(): List<LibraryManga> = library.map {
            LibraryManga(
                manga = it,
                categories = emptyList(),
                totalChapters = 0,
                readCount = 0,
                bookmarkCount = 0,
                latestUpload = 0,
                chapterFetchedAt = 0,
                lastRead = 0,
            )
        }

        override suspend fun getReadMangaNotInLibrary(): List<Manga> = readOutsideLibrary

        override suspend fun getMangaById(id: Long): Manga = library.first { it.id == id }
        override fun getMangaByIdAsFlow(id: Long): Flow<Manga> = throw UnsupportedOperationException()
        override suspend fun getMangaByUrlAndSourceId(url: String, sourceId: Long): Manga? =
            throw UnsupportedOperationException()
        override fun getMangaByUrlAndSourceIdAsFlow(url: String, sourceId: Long): Flow<Manga?> =
            throw UnsupportedOperationException()
        override suspend fun getFavorites(): List<Manga> = library
        override fun getLibraryMangaAsFlow(): Flow<List<LibraryManga>> = throw UnsupportedOperationException()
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
        override suspend fun setMangaCategories(mangaId: Long, categoryIds: List<Long>) =
            throw UnsupportedOperationException()
        override suspend fun getExcludedScanlators(mangaId: Long): Set<String> =
            throw UnsupportedOperationException()
        override fun getExcludedScanlatorsAsFlow(mangaId: Long): Flow<Set<String>> =
            throw UnsupportedOperationException()
        override suspend fun setExcludedScanlators(mangaId: Long, excludedScanlators: Set<String>) =
            throw UnsupportedOperationException()
        override suspend fun update(update: MangaUpdate): Boolean = throw UnsupportedOperationException()
        override suspend fun updateRemote(update: MangaRemoteUpdate): Boolean =
            throw UnsupportedOperationException()
        override suspend fun updateUserMetadata(id: Long, edits: MangaUserEdits): Boolean =
            throw UnsupportedOperationException()
        override suspend fun updateAll(mangaUpdates: List<MangaUpdate>): Boolean =
            throw UnsupportedOperationException()
        override suspend fun insertNetworkManga(manga: List<Manga>): List<Manga> =
            throw UnsupportedOperationException()
    }

    private companion object {
        val T1: Instant = Instant.parse("2026-11-30T10:00:00Z")
        val T2: Instant = Instant.parse("2026-12-01T10:00:00Z")
        val T3: Instant = Instant.parse("2026-12-01T12:00:00Z")
        const val T2_ISO = "2026-12-01T10:00:00Z"
        const val T3_ISO = "2026-12-01T12:00:00Z"
    }
}

internal fun emptyLayoutPreferences(): LayoutPreferenceStore = mockk {
    coEvery { exportLayout() } returns null
}
