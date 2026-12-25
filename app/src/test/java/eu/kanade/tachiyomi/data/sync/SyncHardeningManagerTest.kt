package eu.kanade.tachiyomi.data.sync

import io.kotest.matchers.collections.shouldContain
import io.kotest.matchers.shouldBe
import java.time.Instant
import java.util.Date
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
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

/**
 * Sync-hardening slice, Phase 1 (test-first): the SyncManager-level tests.
 *
 * Written against Lemmy's H2 regression brief (accepted as brief #9; its
 * T1–T4 are the acceptance tests for the folder-switch work), Claude's
 * claim plan (fake-store interleavings for H2/H3), and the pinned slice
 * items H1, H3, H5 and bookmarkUpdatedAt. The harness follows the brief:
 * the real SyncManager/SyncMerger over a folder-aware fake store (per-tree
 * byte maps plus an operation ledger), mutable fake repositories, a fake
 * clock, and CompletableDeferred barriers — no sleeps.
 *
 * Expected status at the pre-fix commit: the tests named for a defect
 * FAIL; the ones marked "control" PASS and pin behaviour the fix must not
 * break (legitimate tombstones, the H1 self-heal, category additions
 * travelling, the clear winning when it lands last).
 */
class SyncHardeningManagerTest {

    // region H1 — legacy (v1.8.13) writer simulation

    @Test
    fun `H1 control - a legacy write that stripped the bookmark field self-heals on the next pass`() = runTest {
        val store = FolderAwareFileStore()
        // The file as a v1.8.13 device leaves it after merging a file that
        // carried bookmarks: its SyncChapterEntry (read at the v1.8.13 tag)
        // has no bookmark field at all, so the field is simply absent from
        // its write. Local data was never at risk; the guarantee pinned
        // here is that the field comes back on this device's next pass.
        store.contents["A"] = legacyFileText(
            chapters = listOf(
                LegacyChapterEntry(mangaId = 1, url = "c1", read = true, lastPageRead = 12, readAt = T2_ISO),
            ),
        )
        val device = HardeningDevice(
            store = store,
            books = listOf(book(id = 1, favoriteAt = FAV)),
            chapters = listOf(
                chapter(id = 11, mangaId = 1, url = "c1", read = true, page = 12, bookmark = true),
            ),
            histories = listOf(history(chapterId = 11, at = T2)),
            appScope = backgroundScope,
        )

        device.manager.syncNow() shouldBe SyncManager.Outcome.SUCCESS

        store.decoded("A").chapters.single { it.url == "c1" }.bookmark shouldBe true
        device.chapterRepo.chapters.getValue(11).bookmark shouldBe true
    }

    // endregion

    // region bookmarkUpdatedAt — un-bookmarking must propagate

    @Test
    fun `bookmarkUpdatedAt - un-bookmarking propagates to the other device`() = runTest {
        val store = FolderAwareFileStore()
        val deviceA = HardeningDevice(
            store = store,
            books = listOf(book(id = 1, favoriteAt = FAV)),
            chapters = listOf(chapter(id = 11, mangaId = 1, url = "c1", bookmark = true)),
            appScope = backgroundScope,
        )
        deviceA.manager.syncNow() shouldBe SyncManager.Outcome.SUCCESS
        store.decoded("A").chapters.single { it.url == "c1" }.bookmark shouldBe true

        val deviceB = HardeningDevice(
            store = store,
            books = listOf(book(id = 1, favoriteAt = FAV)),
            chapters = listOf(chapter(id = 21, mangaId = 1, url = "c1")),
            appScope = backgroundScope,
        )
        deviceB.manager.syncNow() shouldBe SyncManager.Outcome.SUCCESS
        deviceB.chapterRepo.chapters.getValue(21).bookmark shouldBe true

        // A un-bookmarks. Today bookmarks merge by OR and an un-bookmarked
        // chapter carries no syncable state at all, so A's own next pass
        // silently re-bookmarks it from the file — the removal can never
        // propagate. With a bookmark clock (bookmarkUpdatedAt) the removal
        // is publishable state and the newer side wins.
        deviceA.chapterRepo.chapters[11] =
            deviceA.chapterRepo.chapters.getValue(11).copy(bookmark = false)
        deviceA.manager.syncNow() shouldBe SyncManager.Outcome.SUCCESS

        deviceA.chapterRepo.chapters.getValue(11).bookmark shouldBe false
        store.decoded("A").chapters.single { it.url == "c1" }.bookmark shouldBe false

        deviceB.manager.syncNow() shouldBe SyncManager.Outcome.SUCCESS
        deviceB.chapterRepo.chapters.getValue(21).bookmark shouldBe false
    }

    // endregion

    // region H2 / T1 — folder switch between read and write

    @Test
    fun `T1 - a pass paused at write cannot write into the folder picked mid-pass`() = runTest {
        val store = FolderAwareFileStore()
        val cEntry = SyncCategoryEntry("C", order = 0, flags = 0, updatedAt = T0_ISO)
        store.seed(
            "B",
            SyncFileData(
                manga = listOf(
                    libraryEntry(url = "x", favoriteAt = FAV),
                    libraryEntry(url = "b-only", favoriteAt = FAV),
                ),
                categories = listOf(cEntry),
            ),
        )
        store.seed("A", SyncFileData(manga = listOf(libraryEntry(url = "a-only", favoriteAt = FAV))))
        val bTextBefore = store.contents["B"]

        // This device's published record belongs to folder A: it published
        // X and C there, and has since removed both locally.
        val published = InMemoryPublishedStore(
            SyncPublishedState(
                mangaKeys = setOf(SyncMangaKey(5, "x")),
                categories = mapOf("C" to cEntry),
            ),
        )
        val device = HardeningDevice(store = store, publishedStore = published, appScope = backgroundScope)
        device.manager.nowMillis = { NOW_MS }

        // Park the A pass at its write — after its read and merge, before
        // the write resolves which folder it lands in (the production
        // store reads the picked-folder preference when the write runs).
        val gate = CompletableDeferred<Unit>()
        store.nextWriteGate = gate
        store.nextWriteEntered = CompletableDeferred()
        val pass = async { device.manager.syncNow() }
        store.nextWriteEntered!!.await()

        // The user picks folder B mid-pass; the settings flow also fires
        // the folder-changed hook (which clears the published record on
        // the app scope, outside the manager mutex).
        store.currentFolder = "B"
        device.manager.onFolderChanged()
        runCurrent()

        gate.complete(Unit)
        pass.await()

        // The stale pass must not have touched folder B at all: no write
        // there, and B's bytes are exactly what they were.
        store.contents["B"] shouldBe bTextBefore
        store.ledger.filter { it.second == "write" }.map { it.first } shouldBe listOf("A")

        // An explicit pass in B now. Per the brief: it reads B, preserves
        // X, C and the B-only marker, and produces zero A-derived
        // tombstones. (The A-only book was legitimately applied to the
        // shared local library by the completed A pass, so it may appear;
        // provenance and unearned deletions are what is asserted.)
        device.manager.syncNow()
        val bFile = store.decoded("B")
        bFile.manga.map { it.url } shouldContain "x"
        bFile.manga.map { it.url } shouldContain "b-only"
        bFile.categories.map { it.name } shouldContain "C"
        bFile.tombstones.none { it.url == "x" } shouldBe true
        bFile.tombstones.none { it.kind == SyncTombstone.Kind.CATEGORY && it.name == "C" } shouldBe true
    }

    // endregion

    // region H2 / T2 — published-record clear/save race

    @Test
    fun `T2 - a stale save landing after the folder-change clear does not resurrect the old record`() = runTest {
        val store = FolderAwareFileStore()
        val published = GatedPublishedStore(SyncPublishedState())
        val device = HardeningDevice(
            store = store,
            books = listOf(book(id = 1, url = "x", favoriteAt = FAV)),
            publishedStore = published,
            appScope = backgroundScope,
        )

        // Park the pass between its successful write and the published save.
        val gate = CompletableDeferred<Unit>()
        published.nextSaveGate = gate
        published.nextSaveEntered = CompletableDeferred()
        val pass = async { device.manager.syncNow() }
        published.nextSaveEntered!!.await()

        // The folder-change clear runs now — first, as in the unfixed
        // ordering the brief forces. The record is empty at this point.
        device.manager.onFolderChanged()
        runCurrent()
        published.state shouldBe SyncPublishedState()

        gate.complete(Unit)
        pass.await()

        // The stale save must not resurrect folder A's record over the clear.
        published.load() shouldBe SyncPublishedState()

        // And the resurrected record must not mint deletions in folder B:
        // with the book removed locally, a B pass must gain no tombstone.
        device.mangaRepo.books[1] = device.mangaRepo.books.getValue(1).copy(favoriteAt = null)
        store.currentFolder = "B"
        device.manager.syncNow()
        store.decoded("B").tombstones shouldBe emptyList()
    }

    @Test
    fun `T2 control - a save that lands before the folder-change clear is still wiped`() = runTest {
        val store = FolderAwareFileStore()
        val published = InMemoryPublishedStore()
        val device = HardeningDevice(
            store = store,
            books = listOf(book(id = 1, url = "x", favoriteAt = FAV)),
            publishedStore = published,
            appScope = backgroundScope,
        )

        device.manager.syncNow() shouldBe SyncManager.Outcome.SUCCESS
        published.state.mangaKeys shouldBe setOf(SyncMangaKey(5, "x"))

        device.manager.onFolderChanged()
        runCurrent()

        published.state shouldBe SyncPublishedState()
    }

    // endregion

    // region H2 / T4 — legacy record, restart, restore authority

    @Test
    fun `T4 - a legacy published record from folder A mints nothing in folder B and its reseed authority does not reach B`() =
        runTest {
            val store = FolderAwareFileStore()
            store.currentFolder = "B"
            // Folder B's file holds a genuine B tombstone for Z: B deleted
            // Z long ago, and this device's stale local copy of Z predates
            // the deletion, so the tombstone should win here.
            store.seed(
                "B",
                SyncFileData(
                    tombstones = listOf(
                        SyncTombstone(SyncTombstone.Kind.MANGA, sourceId = 5, url = "z", deletedAt = T_OLD_ISO),
                    ),
                ),
            )
            // The published record is an unbound legacy record from the
            // folder-A era: it names X and C (neither present locally) and
            // carries the authoritativeAt stamp of a restore reseed done
            // under folder A — after B's tombstone was recorded.
            val published = InMemoryPublishedStore(
                SyncPublishedState(
                    mangaKeys = setOf(SyncMangaKey(5, "x")),
                    categories = mapOf("C" to SyncCategoryEntry("C", 0, 0, T0_ISO)),
                    authoritativeAt = RESEED_ISO,
                ),
            )
            val device = HardeningDevice(
                store = store,
                books = listOf(book(id = 1, url = "z", favoriteAt = FAV_STALE)),
                publishedStore = published,
                appScope = backgroundScope,
            )
            // Process restart: a fresh manager over the same stores.
            val manager = device.newManager()
            manager.nowMillis = { NOW_MS }
            manager.syncNow()

            val bFile = store.decoded("B")
            // No tombstone may be minted in B from A's record.
            bFile.tombstones.none { it.url == "x" } shouldBe true
            bFile.tombstones.none {
                it.kind == SyncTombstone.Kind.CATEGORY && it.name == "C"
            } shouldBe true
            // B's genuine tombstone is not superseded by A's reseed
            // authority: it survives, and Z is removed.
            bFile.tombstones.any { it.url == "z" } shouldBe true
            bFile.manga.none { it.url == "z" } shouldBe true
        }

    @Test
    fun `T4 control - a failed write does not advance the published record`() = runTest {
        val store = FolderAwareFileStore()
        store.failWritesFor += "A"
        val initial = SyncPublishedState(mangaKeys = setOf(SyncMangaKey(5, "k1")))
        val published = InMemoryPublishedStore(initial)
        val device = HardeningDevice(
            store = store,
            books = listOf(
                book(id = 1, url = "k1", favoriteAt = FAV),
                book(id = 2, url = "k2", favoriteAt = FAV),
            ),
            publishedStore = published,
            appScope = backgroundScope,
        )

        device.manager.syncNow() shouldBe SyncManager.Outcome.FAILED
        published.state shouldBe initial
    }

    @Test
    fun `T4 control - a same-folder removal still mints a legitimate tombstone`() = runTest {
        val store = FolderAwareFileStore()
        val device = HardeningDevice(
            store = store,
            books = listOf(book(id = 1, url = "x", favoriteAt = FAV)),
            appScope = backgroundScope,
        )

        device.manager.syncNow() shouldBe SyncManager.Outcome.SUCCESS
        store.decoded("A").manga.map { it.url } shouldBe listOf("x")

        device.mangaRepo.books[1] = device.mangaRepo.books.getValue(1).copy(favoriteAt = null)
        device.manager.syncNow() shouldBe SyncManager.Outcome.SUCCESS

        val file = store.decoded("A")
        file.manga shouldBe emptyList()
        file.tombstones.size shouldBe 1
        file.tombstones.single().url shouldBe "x"
    }

    // endregion

    // region H3 — overwrite-before-read tombstone resurrection

    @Test
    fun `H3 - a stale pass cannot resurrect a book the other device deleted while it was in flight`() = runTest {
        val store = FolderAwareFileStore()
        val deviceA = HardeningDevice(
            store = store,
            books = listOf(book(id = 1, url = "x", favoriteAt = FAV)),
            appScope = backgroundScope,
        )
        val deviceB = HardeningDevice(
            store = store,
            books = listOf(book(id = 1, url = "x", favoriteAt = FAV)),
            appScope = backgroundScope,
        )
        deviceA.manager.nowMillis = { NOW_MS }
        deviceB.manager.nowMillis = { NOW_MS }

        // Converged start: both devices have published X to the shared file.
        deviceA.manager.syncNow() shouldBe SyncManager.Outcome.SUCCESS
        deviceB.manager.syncNow() shouldBe SyncManager.Outcome.SUCCESS
        store.decoded("A").manga.map { it.url } shouldBe listOf("x")

        // A's next pass reads the file, then parks at its write.
        val gate = CompletableDeferred<Unit>()
        store.nextWriteGate = gate
        store.nextWriteEntered = CompletableDeferred()
        val stalePass = async { deviceA.manager.syncNow() }
        store.nextWriteEntered!!.await()

        // While A is in flight, B removes X and completes its own pass:
        // the file now carries B's tombstone and no live entry for X.
        deviceB.mangaRepo.books[1] = deviceB.mangaRepo.books.getValue(1).copy(favoriteAt = null)
        deviceB.manager.syncNow() shouldBe SyncManager.Outcome.SUCCESS
        val afterB = store.decoded("A")
        afterB.manga.none { it.url == "x" } shouldBe true
        afterB.tombstones.any { it.url == "x" } shouldBe true

        // A's stale write lands last. It was merged from a read taken
        // before B's deletion existed, so at HEAD it clobbers the whole
        // file: X is live again and the tombstone is gone — the deletion
        // is resurrected away. The write must not silently overwrite a
        // file that changed under the pass.
        gate.complete(Unit)
        stalePass.await()

        val final = store.decoded("A")
        final.tombstones.any { it.url == "x" } shouldBe true
        final.manga.none { it.url == "x" } shouldBe true
    }

    @Test
    fun `H3 control - one transient conflict is absorbed by a re-read and the pass succeeds`() = runTest {
        val store = FolderAwareFileStore()
        val device = HardeningDevice(
            store = store,
            books = listOf(book(id = 1, url = "x", favoriteAt = FAV)),
            appScope = backgroundScope,
        )
        device.manager.nowMillis = { NOW_MS }
        store.forcedConflicts = 1

        device.manager.syncNow() shouldBe SyncManager.Outcome.SUCCESS

        // Read, conflicting write, read again, landing write.
        store.ledger.map { it.second } shouldBe listOf("read", "conflict", "read", "write")
        store.decoded("A").manga.map { it.url } shouldBe listOf("x")
    }

    @Test
    fun `H3 - a file that keeps changing stops after the bounded retries and leaves the published record alone`() =
        runTest {
            val store = FolderAwareFileStore()
            val published = GatedPublishedStore(SyncPublishedState())
            val device = HardeningDevice(
                store = store,
                books = listOf(book(id = 1, url = "x", favoriteAt = FAV)),
                publishedStore = published,
                appScope = backgroundScope,
            )
            device.manager.nowMillis = { NOW_MS }
            store.forcedConflicts = Int.MAX_VALUE

            device.manager.syncNow() shouldBe SyncManager.Outcome.FAILED

            // Three attempts, each a read and a refused write; nothing landed.
            store.ledger.map { it.second } shouldBe
                listOf("read", "conflict", "read", "conflict", "read", "conflict")
            store.contents["A"] shouldBe null
            published.state shouldBe SyncPublishedState()
        }

    // endregion

    // region H5 — per-book category removal

    @Test
    fun `H5 - removing a book from a category is not undone by the next pass`() = runTest {
        val store = FolderAwareFileStore()
        val device = HardeningDevice(
            store = store,
            books = listOf(book(id = 1, url = "x", favoriteAt = FAV)),
            categories = listOf(Category(1, "C", order = 0, flags = 0)),
            membership = mapOf(1L to setOf(1L)),
            appScope = backgroundScope,
        )

        device.manager.syncNow() shouldBe SyncManager.Outcome.SUCCESS
        store.decoded("A").manga.single { it.url == "x" }.categories shouldBe listOf("C")

        // The user removes the book from C. The category itself stays;
        // only the per-book membership goes. At HEAD the merge unions the
        // book's categories from both sides, so the stale file membership
        // wins and the removal is silently undone on the very next pass.
        device.mangaRepo.setMangaCategories(1, emptyList())
        device.manager.syncNow() shouldBe SyncManager.Outcome.SUCCESS

        val file = store.decoded("A")
        file.manga.single { it.url == "x" }.categories shouldBe emptyList()
        file.categories.map { it.name } shouldBe listOf("C")
    }

    @Test
    fun `H5 control - a category another device adds a book to still travels`() = runTest {
        val store = FolderAwareFileStore()
        val deviceA = HardeningDevice(
            store = store,
            books = listOf(book(id = 1, url = "x", favoriteAt = FAV)),
            categories = listOf(Category(1, "C", order = 0, flags = 0)),
            appScope = backgroundScope,
        )
        val deviceB = HardeningDevice(
            store = store,
            books = listOf(book(id = 1, url = "x", favoriteAt = FAV)),
            categories = listOf(Category(1, "C", order = 0, flags = 0)),
            appScope = backgroundScope,
        )
        deviceA.manager.syncNow() shouldBe SyncManager.Outcome.SUCCESS
        deviceB.manager.syncNow() shouldBe SyncManager.Outcome.SUCCESS

        deviceB.mangaRepo.setMangaCategories(1, listOf(1L))
        deviceB.manager.syncNow() shouldBe SyncManager.Outcome.SUCCESS
        deviceA.manager.syncNow() shouldBe SyncManager.Outcome.SUCCESS

        deviceA.categoryRepo.getCategoriesByMangaId(1).map { it.name } shouldBe listOf("C")
        store.decoded("A").manga.single { it.url == "x" }.categories shouldBe listOf("C")
    }

    // endregion

    // region Fixtures

    private fun book(id: Long, url: String = "manga-$id", favoriteAt: Long? = null): Manga =
        Manga.create().copy(id = id, source = 5L, url = url, title = "Book $url", favoriteAt = favoriteAt)

    private fun libraryEntry(url: String, favoriteAt: Long?): SyncLibraryEntry = SyncLibraryEntry(
        sourceId = 5,
        sourceName = "MangaDex",
        sourceLang = "en",
        url = url,
        title = "Book $url",
        favoriteAt = favoriteAt,
    )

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

    private fun legacyFileText(chapters: List<LegacyChapterEntry>): String =
        Json { prettyPrint = true }.encodeToString(
            LegacyFileData.serializer(),
            LegacyFileData(chapters = chapters),
        )

    /**
     * One fake device: the real [SyncManager] over mutable fake
     * repositories, a folder-aware store and a published store.
     * [newManager] builds a fresh manager over the same stores — the
     * process-restart shape T4 asks for.
     */
    private class HardeningDevice(
        store: FolderAwareFileStore,
        books: List<Manga> = emptyList(),
        chapters: List<Chapter> = emptyList(),
        histories: List<History> = emptyList(),
        categories: List<Category> = emptyList(),
        membership: Map<Long, Set<Long>> = emptyMap(),
        publishedStore: SyncPublishedStore = InMemoryPublishedStore(),
        private val appScope: CoroutineScope,
    ) {
        private val store: FolderAwareFileStore = store
        private val publishedStore: SyncPublishedStore = publishedStore

        val membershipMap: MutableMap<Long, MutableSet<Long>> =
            membership.mapValues { it.value.toMutableSet() }.toMutableMap()
        val mangaRepo = StatefulMangaRepository(books, membershipMap)
        val categoryRepo = StatefulCategoryRepository(categories, membershipMap)
        val chapterRepo = FakeChapterRepository(chapters)
        private val historyRepo = FakeHistoryRepository(
            histories = histories,
            mangaIdByChapterId = chapters.associate { it.id to it.mangaId },
        )
        val preferences = SyncPreferences(InMemoryPreferenceStore())

        val manager: SyncManager = newManager()

        fun newManager(): SyncManager = SyncManager(
            chapterRepository = chapterRepo,
            historyRepository = historyRepo,
            mangaRepository = mangaRepo,
            categoryRepository = categoryRepo,
            sourceManager = FakeSourceManager(),
            stubSourceRepository = FakeStubSourceRepository(),
            publishedStore = publishedStore,
            fileStore = store,
            preferences = preferences,
            appScope = appScope,
            layoutPreferences = emptyLayoutPreferences(),
        )
    }

    /**
     * A [SyncFileStore] with one byte map per folder, an operation ledger
     * and a one-shot write gate. Reads and standalone writes resolve
     * [currentFolder] when they run; a conditional write is bound to the
     * folder of the most recent read, mirroring [SafSyncFileStore]'s H2
     * binding — the gate still parks it until the test releases it, but a
     * folder picked while it is parked cannot redirect it.
     */
    private class FolderAwareFileStore : SyncFileStore {
        val contents = mutableMapOf<String, String?>()
        var currentFolder: String = "A"

        /** The folder of the most recent read: a conditional write is bound to it (H2). */
        private var readFolder: String? = null
        val ledger = mutableListOf<Pair<String, String>>()
        val failWritesFor = mutableSetOf<String>()
        var nextWriteGate: CompletableDeferred<Unit>? = null
        var nextWriteEntered: CompletableDeferred<Unit>? = null

        /** Forces this many conditional writes to report a conflict, whatever the file holds. */
        var forcedConflicts = 0

        fun seed(folder: String, data: SyncFileData) {
            contents[folder] = SyncFileCodec.encode(data)
        }

        fun decoded(folder: String): SyncFileData {
            val text = contents[folder] ?: error("No file in folder $folder")
            val result = SyncFileCodec.decode(text)
            check(result is SyncFileCodec.ParseResult.Ok) { "Unparseable file in folder $folder: $result" }
            return result.data
        }

        override suspend fun read(): SyncFileStore.ReadResult {
            ledger += currentFolder to "read"
            readFolder = currentFolder
            val content = contents[currentFolder]
            return if (content == null) {
                SyncFileStore.ReadResult.NotFound
            } else {
                SyncFileStore.ReadResult.Content(content)
            }
        }

        override suspend fun write(text: String): Boolean {
            awaitGate()
            val folder = currentFolder
            ledger += folder to "write"
            if (folder in failWritesFor) return false
            contents[folder] = text
            return true
        }

        /**
         * The precondition is checked when the write LANDS — after the
         * gate — against the folder the pass read from, mirroring
         * [SafSyncFileStore], which re-reads the file right before it
         * writes, in the folder its expected read came from.
         */
        override suspend fun writeIfUnchanged(
            text: String,
            expected: SyncFileStore.ReadResult,
        ): SyncFileStore.WriteResult {
            awaitGate()
            val folder = readFolder ?: currentFolder
            val current = contents[folder]?.let { SyncFileStore.ReadResult.Content(it) }
                ?: SyncFileStore.ReadResult.NotFound
            if (forcedConflicts > 0) {
                forcedConflicts--
                ledger += folder to "conflict"
                return SyncFileStore.WriteResult.Conflict
            }
            if (current != expected) {
                ledger += folder to "conflict"
                return SyncFileStore.WriteResult.Conflict
            }
            ledger += folder to "write"
            if (folder in failWritesFor) return SyncFileStore.WriteResult.Failed
            contents[folder] = text
            return SyncFileStore.WriteResult.Written
        }

        private suspend fun awaitGate() {
            val gate = nextWriteGate
            if (gate != null) {
                nextWriteGate = null
                nextWriteEntered?.complete(Unit)
                gate.await()
            }
        }
    }

    /** An [InMemoryPublishedStore] whose next save can be parked on a gate. */
    private class GatedPublishedStore(
        initial: SyncPublishedState,
    ) : SyncPublishedStore {
        var state: SyncPublishedState = initial
            private set
        var nextSaveGate: CompletableDeferred<Unit>? = null
        var nextSaveEntered: CompletableDeferred<Unit>? = null

        override suspend fun load(): SyncPublishedState = state

        override suspend fun save(state: SyncPublishedState) {
            val gate = nextSaveGate
            if (gate != null) {
                nextSaveGate = null
                nextSaveEntered?.complete(Unit)
                gate.await()
            }
            this.state = state
        }

        override suspend fun clear() {
            state = SyncPublishedState()
        }
    }

    private class StatefulMangaRepository(
        initialBooks: List<Manga>,
        private val membership: MutableMap<Long, MutableSet<Long>>,
    ) : MangaRepository {
        val books: MutableMap<Long, Manga> = initialBooks.associateBy { it.id }.toMutableMap()
        private var nextId = (initialBooks.maxOfOrNull { it.id } ?: 0L) + 1

        override suspend fun getLibraryManga(): List<LibraryManga> =
            books.values.filter { it.favoriteAt != null }.map { manga ->
                LibraryManga(
                    manga = manga,
                    categories = membership[manga.id].orEmpty().sorted(),
                    totalChapters = 0,
                    readCount = 0,
                    bookmarkCount = 0,
                    latestUpload = 0,
                    chapterFetchedAt = 0,
                    lastRead = 0,
                )
            }

        override suspend fun getReadMangaNotInLibrary(): List<Manga> = emptyList()

        override suspend fun getMangaById(id: Long): Manga = books.getValue(id)

        override fun getMangaByIdAsFlow(id: Long): Flow<Manga> = throw UnsupportedOperationException()

        override suspend fun getMangaByUrlAndSourceId(url: String, sourceId: Long): Manga? =
            books.values.firstOrNull { it.url == url && it.source == sourceId }

        override fun getMangaByUrlAndSourceIdAsFlow(url: String, sourceId: Long): Flow<Manga?> =
            throw UnsupportedOperationException()

        override suspend fun getFavorites(): List<Manga> = books.values.filter { it.favoriteAt != null }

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

        override suspend fun setMangaCategories(mangaId: Long, categoryIds: List<Long>) {
            membership[mangaId] = categoryIds.toMutableSet()
        }

        override suspend fun getExcludedScanlators(mangaId: Long): Set<String> = emptySet()

        override fun getExcludedScanlatorsAsFlow(mangaId: Long): Flow<Set<String>> =
            throw UnsupportedOperationException()

        override suspend fun setExcludedScanlators(mangaId: Long, excludedScanlators: Set<String>) = Unit

        override suspend fun update(update: MangaUpdate): Boolean {
            val current = books[update.id] ?: return false
            if (update.isSet(MangaUpdate::favoriteAt)) {
                books[update.id] = current.copy(favoriteAt = update.favoriteAt)
            }
            return true
        }

        override suspend fun updateRemote(update: MangaRemoteUpdate): Boolean =
            throw UnsupportedOperationException()

        override suspend fun updateUserMetadata(id: Long, edits: MangaUserEdits): Boolean {
            val current = books[id] ?: return false
            books[id] = current.copy(userEdits = edits)
            return true
        }

        override suspend fun removeFavoritesIfUnchanged(snapshots: List<Manga>) =

            removeFavoritesIfUnchangedInMemory(snapshots)

        override suspend fun updateFavoriteIfUnchanged(snapshot: Manga, favoriteAt: Long) =
            updateFavoriteIfUnchangedInMemory(snapshot, favoriteAt)


        override suspend fun updateAll(mangaUpdates: List<MangaUpdate>): Boolean {
            mangaUpdates.forEach { update(it) }
            return true
        }

        override suspend fun insertNetworkManga(manga: List<Manga>): List<Manga> = manga.map { entry ->
            val withId = if (entry.id == 0L) entry.copy(id = nextId++) else entry
            books[withId.id] = withId
            withId
        }
    }

    private class StatefulCategoryRepository(
        initial: List<Category>,
        private val membership: MutableMap<Long, MutableSet<Long>>,
    ) : CategoryRepository {
        val categories: MutableMap<Long, Category> = initial.associateBy { it.id }.toMutableMap()
        private var nextId = (initial.maxOfOrNull { it.id } ?: 0L) + 1

        override suspend fun get(id: Long): Category? = categories[id]

        override suspend fun getAll(): List<Category> = categories.values.toList()

        override fun getAllAsFlow(): Flow<List<Category>> = emptyFlow()

        override suspend fun getCategoriesByMangaId(mangaId: Long): List<Category> =
            membership[mangaId].orEmpty().mapNotNull { categories[it] }

        override fun getCategoriesByMangaIdAsFlow(mangaId: Long): Flow<List<Category>> = emptyFlow()

        override suspend fun insert(category: NewCategory) = insertAll(listOf(category))

        override suspend fun insertAll(categories: List<NewCategory>) {
            categories.forEach { new ->
                val id = nextId++
                this.categories[id] = Category(
                    id = id,
                    name = new.name,
                    order = this.categories.size.toLong(),
                    flags = new.flags,
                )
            }
        }

        override suspend fun updateName(categoryId: Long, name: String) {
            categories[categoryId]?.let { categories[categoryId] = it.copy(name = name) }
        }

        override suspend fun updateFlags(categoryId: Long, flags: Long) {
            categories[categoryId]?.let { categories[categoryId] = it.copy(flags = flags) }
        }

        override suspend fun updateAllFlags(flags: Long) {
            categories.keys.toList().forEach { updateFlags(it, flags) }
        }

        override suspend fun updateAllOrders(orderedIds: List<Long>) {
            orderedIds.forEachIndexed { index, id ->
                categories[id]?.let { categories[id] = it.copy(order = index.toLong()) }
            }
        }

        override suspend fun delete(categoryId: Long) {
            categories.remove(categoryId)
            membership.values.forEach { it.remove(categoryId) }
        }
    }

    private class FakeChapterRepository(chapters: List<Chapter>) : ChapterRepository {
        val chapters: MutableMap<Long, Chapter> = chapters.associateBy { it.id }.toMutableMap()
        val appliedUpdates = mutableListOf<ChapterUpdate>()

        override suspend fun update(chapterUpdate: ChapterUpdate) = apply(chapterUpdate)

        override suspend fun applySyncUpdates(updates: List<Pair<Chapter, ChapterUpdate>>) =

            applySyncUpdatesInMemory(updates)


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

    private companion object {
        val T2: Instant = Instant.parse("2026-12-01T10:00:00Z")
        const val T2_ISO = "2026-12-01T10:00:00Z"
        const val T0_ISO = "2026-10-01T10:00:00Z"
        const val T_OLD_ISO = "2026-11-20T10:00:00Z"
        const val RESEED_ISO = "2026-12-02T10:00:00Z"

        /** A membership clock (epoch millis) before the T4 reseed stamp. */
        val FAV: Long = Instant.parse("2026-11-20T10:00:00Z").toEpochMilli()

        /** A membership clock older than folder B's genuine tombstone. */
        val FAV_STALE: Long = Instant.parse("2026-11-01T10:00:00Z").toEpochMilli()

        val NOW_MS: Long = Instant.parse("2026-12-03T10:00:00Z").toEpochMilli()
    }

    // endregion
}

/**
 * The v1.8.13 sync file shape, mirrored from the tag: its chapter entry
 * has no `bookmark` field, so a 1.8.13 write drops the field from the
 * shared file while keeping everything it knows about.
 */
@Serializable
data class LegacyChapterEntry(
    val mangaId: Long,
    val url: String,
    val read: Boolean,
    val lastPageRead: Long,
    val readAt: String?,
)

@Serializable
data class LegacyFileData(
    val version: Int = 2,
    val chapters: List<LegacyChapterEntry> = emptyList(),
    val manga: List<SyncLibraryEntry> = emptyList(),
    val categories: List<SyncCategoryEntry> = emptyList(),
    val tombstones: List<SyncTombstone> = emptyList(),
)
