package eu.kanade.tachiyomi.data.sync

import android.content.Context
import eu.kanade.domain.family.FamilyModeGate
import eu.kanade.tachiyomi.data.profile.ReaderProfile
import eu.kanade.tachiyomi.data.profile.ReaderProfileStore
import eu.kanade.tachiyomi.extension.ExtensionManager
import eu.kanade.tachiyomi.extension.model.Extension
import io.kotest.matchers.shouldBe
import io.mockk.every
import io.mockk.mockk
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.nio.file.Files
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.delay
import mihon.domain.extension.model.ContentWarning
import org.junit.jupiter.api.Test
import tachiyomi.domain.category.model.Category
import tachiyomi.domain.category.repository.CategoryRepository
import tachiyomi.domain.chapter.model.Chapter
import tachiyomi.domain.chapter.model.ChapterRemoteUpdate
import tachiyomi.domain.chapter.model.ChapterSummary
import tachiyomi.domain.chapter.model.ChapterUpdate
import tachiyomi.domain.chapter.repository.ChapterRepository
import tachiyomi.domain.family.FamilyModePreferences
import tachiyomi.domain.family.SourceClassification
import tachiyomi.domain.history.model.History
import tachiyomi.domain.history.model.HistoryUpdate
import tachiyomi.domain.history.model.HistoryWithRelations
import tachiyomi.domain.history.repository.HistoryRepository
import tachiyomi.domain.library.model.LibraryManga
import tachiyomi.domain.manga.interactor.GetManga
import tachiyomi.domain.manga.model.Manga
import tachiyomi.domain.manga.model.MangaRemoteUpdate
import tachiyomi.domain.manga.model.MangaUpdate
import tachiyomi.domain.manga.model.MangaUserEdits
import tachiyomi.domain.manga.model.MangaWithChapterCount
import tachiyomi.domain.manga.repository.MangaRepository
import tachiyomi.domain.source.model.StubSource

/**
 * Verifies per-profile Google Drive folder separation for Family Mode:
 * - Default profile keeps legacy sync preference keys and published file name.
 * - Non-default (e.g. Patrick's) profile gets isolated preference keys, Drive
 *   folder URI, and published state file.
 * - Switching profiles syncs each profile to its own Drive folder without
 *   cross-contaminating files or tombstones.
 * - When the active profile is gated by [FamilyModeGate], unapproved titles
 *   never leak into the gated profile's Drive sync file.
 */
class SyncProfileIsolationTest {

    @Test
    fun `SyncPreferences isolates folder URI and status per profile while keeping default legacy keys`() {
        val prefs = SyncPreferences(InMemoryPreferenceStore())

        prefs.syncFolderUriFor(ReaderProfile.DEFAULT_PROFILE_ID).key() shouldBe "sync_folder_uri"
        prefs.syncFolderUriFor(PATRICK_ID).key() shouldBe "sync_folder_uri_$PATRICK_ID"
        prefs.syncFileUriFor(PATRICK_ID).key() shouldBe "sync_file_uri_$PATRICK_ID"
        prefs.lastSyncOutcomeFor(PATRICK_ID).key() shouldBe "sync_last_outcome_$PATRICK_ID"
        prefs.lastSyncAtFor(PATRICK_ID).key() shouldBe "sync_last_sync_at_$PATRICK_ID"

        prefs.syncFolderUriFor(ReaderProfile.DEFAULT_PROFILE_ID).set(BRYAN_TREE)
        prefs.syncFolderUriFor(PATRICK_ID).set(PATRICK_TREE)

        prefs.syncFolderUri.get() shouldBe BRYAN_TREE
        prefs.syncFolderUriFor(PATRICK_ID).get() shouldBe PATRICK_TREE
    }

    @Test
    fun `FileSyncPublishedStore isolates published records per profile on disk`() = runTest {
        val tempDir = Files.createTempDirectory("sync-profile-published").toFile()
        try {
            val context = mockk<Context> {
                every { filesDir } returns tempDir
            }
            val store = FileSyncPublishedStore(context)

            val bryanState = SyncPublishedState(
                mangaKeys = setOf(SyncMangaKey(5L, "bryan-book")),
                folderUri = BRYAN_TREE,
            )
            val patrickState = SyncPublishedState(
                mangaKeys = setOf(SyncMangaKey(5L, "patrick-book")),
                folderUri = PATRICK_TREE,
            )

            store.save(bryanState, ReaderProfile.DEFAULT_PROFILE_ID)
            store.save(patrickState, PATRICK_ID)

            File(tempDir, "inkcurl-sync-published.json").exists() shouldBe true
            File(tempDir, "inkcurl-sync-published_$PATRICK_ID.json").exists() shouldBe true

            // Cold restart verifies both profiles reload independently.
            val restarted = FileSyncPublishedStore(context)
            restarted.load(ReaderProfile.DEFAULT_PROFILE_ID) shouldBe bryanState
            restarted.load(PATRICK_ID) shouldBe patrickState

            // Clearing Patrick's folder leaves Bryan's published record untouched.
            restarted.clear(PATRICK_ID)
            restarted.load(PATRICK_ID) shouldBe SyncPublishedState()
            restarted.load(ReaderProfile.DEFAULT_PROFILE_ID) shouldBe bryanState
        } finally {
            tempDir.deleteRecursively()
        }
    }

    @Test
    fun `switching profiles syncs to separate Drive folders and keeps unapproved titles out of Patrick folder`(): Unit =
        runBlocking {
            withProfileFixture { f ->
                f.gate.isEnabled() shouldBe false
                f.manager.syncNow() shouldBe SyncManager.Outcome.SUCCESS
                f.provider.decoded(BRYAN_TREE).manga.map { it.url }.toSet() shouldBe setOf("/approved", "/parent-only")
                f.provider.hasTree(PATRICK_TREE) shouldBe false

                f.switchTo(PATRICK_ID)
                // No wait for the asynchronous gate combine: the pass uses the child policy.
                f.manager.syncNow() shouldBe SyncManager.Outcome.SUCCESS
                f.provider.decoded(PATRICK_TREE).manga.map { it.url } shouldBe listOf("/approved")
                f.provider.decoded(BRYAN_TREE).manga.map { it.url }.toSet() shouldBe setOf("/approved", "/parent-only")
                f.publishedStore.load(ReaderProfile.DEFAULT_PROFILE_ID).folderUri shouldBe BRYAN_TREE
                f.publishedStore.load(PATRICK_ID).folderUri shouldBe PATRICK_TREE
            }
        }

    @Test
    fun `old profile pass aborts if profile switches while local snapshot is loading`(): Unit = runBlocking {
        withProfileFixture { f ->
            f.mangaRepo.beforeLibraryRead = { f.switchTo(PATRICK_ID) }
            f.manager.syncNow() shouldBe SyncManager.Outcome.FAILED
            f.provider.hasTree(BRYAN_TREE) shouldBe false
            f.provider.hasTree(PATRICK_TREE) shouldBe false
            f.manager.syncNow() shouldBe SyncManager.Outcome.SUCCESS
            f.provider.decoded(PATRICK_TREE).manga.map { it.url } shouldBe listOf("/approved")
        }
    }

    @Test
    fun `explicit SAF session target cannot follow active profile into another folder`() = runTest {
        val provider = MultiTreeProvider()
        val prefs = SyncPreferences(InMemoryPreferenceStore()).apply {
            syncFolderUriFor(ReaderProfile.DEFAULT_PROFILE_ID).set(BRYAN_TREE)
            syncFolderUriFor(PATRICK_ID).set(PATRICK_TREE)
        }
        var active = ReaderProfile.DEFAULT_PROFILE_ID
        val file = SafSyncFileStore(prefs, provider) { active }
        val original = SyncFileCodec.encode(SyncFileData())
        file.write(original) shouldBe true
        active = PATRICK_ID
        val read = file.readForProfile(ReaderProfile.DEFAULT_PROFILE_ID, BRYAN_TREE)
        read shouldBe SyncFileStore.ReadResult.Content(original)
        file.writeIfUnchangedForProfile(ReaderProfile.DEFAULT_PROFILE_ID, BRYAN_TREE, original, read) shouldBe
            SyncFileStore.WriteResult.Written
        provider.hasTree(PATRICK_TREE) shouldBe false
    }

    @Test
    fun `hidden existing favorite is neither inserted nor deprived of its categories`(): Unit = runBlocking {
        withProfileFixture { f ->
            f.switchTo(PATRICK_ID)
            val remote = SyncFileData(
                manga = listOf(
                    SyncLibraryEntry(
                        sourceId = OTHER_SOURCE_ID,
                        sourceName = "Remote source",
                        sourceLang = "en",
                        url = "/parent-only",
                        title = "Existing remote entry",
                        favoriteAt = FAV,
                    ),
                ),
            )
            f.fileStore.write(SyncFileCodec.encode(remote)) shouldBe true
            f.manager.syncNow() shouldBe SyncManager.Outcome.SUCCESS
            f.mangaRepo.insertCalls shouldBe 0
            f.mangaRepo.categories[2L] shouldBe setOf(KEEP_CATEGORY.id)
            f.mangaRepo.books.getValue(2L).favoriteAt shouldBe FAV
            // Preserve opaque remote state without exporting the hidden local title.
            f.provider.decoded(PATRICK_TREE).manga.single { it.url == "/parent-only" }.title shouldBe "Existing remote entry"
        }
    }

    @Test
    fun `revoking title approval does not mint a tombstone but genuine removal still does`(): Unit = runBlocking {
        withProfileFixture { f ->
            f.switchTo(PATRICK_ID)
            f.manager.syncNow() shouldBe SyncManager.Outcome.SUCCESS
            f.familyPrefs.approvedTitleIds.set(emptySet())
            f.manager.syncNow() shouldBe SyncManager.Outcome.SUCCESS
            f.provider.decoded(PATRICK_TREE).tombstones.any { it.url == "/approved" } shouldBe false
            f.mangaRepo.books.getValue(1L).favoriteAt shouldBe FAV

            // A real removal while still hidden must retain deletion propagation.
            f.mangaRepo.books[1L] = f.mangaRepo.books.getValue(1L).copy(favoriteAt = null)
            f.manager.syncNow() shouldBe SyncManager.Outcome.SUCCESS
            f.provider.decoded(PATRICK_TREE).tombstones.any { it.url == "/approved" } shouldBe true
        }
    }

    private data class ProfileFixture(
        val provider: MultiTreeProvider,
        val mangaRepo: SimpleMangaRepository,
        val activeProfileFlow: MutableStateFlow<String>,
        val familyPrefs: FamilyModePreferences,
        val gate: FamilyModeGate,
        val publishedStore: FileSyncPublishedStore,
        val fileStore: SafSyncFileStore,
        val manager: SyncManager,
    ) {
        fun switchTo(id: String) {
            activeProfileFlow.value = id
            manager.onProfileChanged()
        }
    }

    private suspend fun withProfileFixture(block: suspend (ProfileFixture) -> Unit) {
        val tempDir = Files.createTempDirectory("sync-profile-manager").toFile()
        val testAppScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        try {
            val context = mockk<Context> {
                every { filesDir } returns tempDir
            }
            val provider = MultiTreeProvider()
            val syncPrefs = SyncPreferences(InMemoryPreferenceStore()).apply {
                syncFolderUriFor(ReaderProfile.DEFAULT_PROFILE_ID).set(BRYAN_TREE)
                syncFolderUriFor(PATRICK_ID).set(PATRICK_TREE)
            }

            val approvedBook = Manga.create().copy(
                id = 1L,
                source = SAFE_SOURCE_ID,
                url = "/approved",
                title = "Kid Approved Series",
                genre = listOf("Adventure"),
                description = "Great adventure.",
                favoriteAt = FAV,
            )
            val parentOnlyBook = Manga.create().copy(
                id = 2L,
                source = OTHER_SOURCE_ID,
                url = "/parent-only",
                title = "Parent Only Series",
                genre = listOf("Action"),
                description = "Not in Patrick's approved set.",
                favoriteAt = FAV,
            )
            val mangaRepo = SimpleMangaRepository(listOf(approvedBook, parentOnlyBook))
            mangaRepo.categories[2L] = setOf(KEEP_CATEGORY.id)

            val activeProfileFlow = MutableStateFlow(ReaderProfile.DEFAULT_PROFILE_ID)
            val profileStore = mockk<ReaderProfileStore> {
                every { activeProfileIdFlow } returns activeProfileFlow
            }
            val familyPrefs = FamilyModePreferences(InMemoryPreferenceStore()).apply {
                enabled.set(true)
                approvedTitleIds.set(setOf(approvedBook.id))
                gatedProfileIds.set(setOf(PATRICK_ID))
            }
            val extensionManager = mockk<ExtensionManager> {
                every { loadedExtensionsFlow } returns MutableStateFlow(
                    listOf(
                        Extension.Loaded(
                            name = "Safe Ext",
                            pkgName = "eu.test.safe",
                            versionName = "1.0",
                            versionCode = 1,
                            libVersion = 1.0,
                            lang = "en",
                            contentWarning = ContentWarning.SAFE,
                            isShared = false,
                            signatures = emptyList(),
                            pkgFactory = null,
                            sources = listOf(StubSource(id = SAFE_SOURCE_ID, lang = "en", name = "Safe")),
                            icon = null,
                        ),
                    ),
                )
            }
            val gate = FamilyModeGate(
                preferences = familyPrefs,
                extensionManager = extensionManager,
                getManga = GetManga(mangaRepo),
                profileStore = profileStore,
            )
            withTimeout(5_000) {
                while (gate.classificationOf(SAFE_SOURCE_ID) != SourceClassification.SAFE) {
                    delay(10)
                }
            }

            val publishedStore = FileSyncPublishedStore(context)
            val fileStore = SafSyncFileStore(
                preferences = syncPrefs,
                provider = provider,
                activeProfileId = { activeProfileFlow.value },
            )
            val manager = SyncManager(
                chapterRepository = EmptyChapterRepository(),
                historyRepository = EmptyHistoryRepository(),
                mangaRepository = mangaRepo,
                categoryRepository = object : CategoryRepository by FakeCategoryRepository(listOf(KEEP_CATEGORY)) {
                    override suspend fun getCategoriesByMangaId(mangaId: Long): List<Category> =
                        listOf(KEEP_CATEGORY).filter { it.id in mangaRepo.categories[mangaId].orEmpty() }
                },
                sourceManager = FakeSourceManager(),
                stubSourceRepository = FakeStubSourceRepository(),
                publishedStore = publishedStore,
                fileStore = fileStore,
                preferences = syncPrefs,
                appScope = testAppScope,
                layoutPreferences = emptyLayoutPreferences(),
                activeProfileId = { activeProfileFlow.value },
                familyModeGate = gate,
            )


            block(ProfileFixture(provider, mangaRepo, activeProfileFlow, familyPrefs, gate, publishedStore, fileStore, manager))
        } finally {
            testAppScope.cancel()
            tempDir.deleteRecursively()
        }
    }

    private class MultiTreeProvider : SyncDocumentProvider {
        class Item(
            val tree: String,
            val uri: String,
            val displayName: String,
            val mimeType: String,
            val lastModified: Long,
            var bytes: ByteArray = ByteArray(0),
        ) {
            fun toDocument(): SyncDocumentProvider.Document =
                SyncDocumentProvider.Document(uri, displayName, mimeType, lastModified)
        }

        private val items = mutableListOf<Item>()
        private var nextId = 1
        private var clock = 1_000L

        fun hasTree(tree: String): Boolean = items.any { it.tree == tree }

        fun decoded(tree: String): SyncFileData {
            val item = items.firstOrNull { it.tree == tree } ?: error("No file in $tree")
            val parsed = SyncFileCodec.decode(item.bytes.decodeToString())
            check(parsed is SyncFileCodec.ParseResult.Ok) { "Decode failed: $parsed" }
            return parsed.data
        }

        override fun queryTreeRoot(treeUri: String): SyncDocumentProvider.Document? =
            SyncDocumentProvider.Document(treeUri, "root", SyncDocumentProvider.MIME_TYPE_DIR, 0)

        override fun listChildren(treeUri: String): List<SyncDocumentProvider.Document> =
            items.filter { it.tree == treeUri }.map { it.toDocument() }

        override fun createDocument(treeUri: String, mimeType: String, displayName: String): String {
            val item = Item(
                tree = treeUri,
                uri = "doc://${nextId++}",
                displayName = displayName,
                mimeType = mimeType,
                lastModified = ++clock,
            )
            items += item
            return item.uri
        }

        override fun queryDocument(documentUri: String): SyncDocumentProvider.Document? =
            items.firstOrNull { it.uri == documentUri }?.toDocument()

        override fun isDocumentInTree(treeUri: String, documentUri: String): Boolean =
            items.any { it.tree == treeUri && it.uri == documentUri }

        override fun openInputStream(documentUri: String): InputStream? =
            items.firstOrNull { it.uri == documentUri }?.let { ByteArrayInputStream(it.bytes) }

        override fun openOutputStream(documentUri: String): OutputStream? {
            val item = items.firstOrNull { it.uri == documentUri } ?: return null
            return object : ByteArrayOutputStream() {
                override fun close() {
                    item.bytes = toByteArray()
                    super.close()
                }
            }
        }

        override fun deleteDocument(documentUri: String): Boolean =
            items.removeAll { it.uri == documentUri }
    }

    private class SimpleMangaRepository(initial: List<Manga>) : MangaRepository {
        val books: MutableMap<Long, Manga> = initial.associateBy { it.id }.toMutableMap()
        val categories = mutableMapOf<Long, Set<Long>>()
        var insertCalls = 0
        var beforeLibraryRead: (() -> Unit)? = null

        override suspend fun getLibraryManga(): List<LibraryManga> {
            val snapshot = books.values.filter { it.favoriteAt != null }.map { manga ->
                LibraryManga(manga, categories[manga.id].orEmpty().toList(), 0, 0, 0, 0, 0, 0)
            }
            val callback = beforeLibraryRead
            beforeLibraryRead = null
            callback?.invoke()
            return snapshot
        }
        override suspend fun getReadMangaNotInLibrary(): List<Manga> = emptyList()
        override suspend fun getMangaById(id: Long): Manga = books.getValue(id)
        override fun getMangaByIdAsFlow(id: Long): Flow<Manga> = emptyFlow()
        override suspend fun getMangaByUrlAndSourceId(url: String, sourceId: Long): Manga? = null
        override fun getMangaByUrlAndSourceIdAsFlow(url: String, sourceId: Long): Flow<Manga?> = emptyFlow()
        override suspend fun getFavorites(): List<Manga> = books.values.filter { it.favoriteAt != null }
        override fun getLibraryMangaAsFlow(): Flow<List<LibraryManga>> = emptyFlow()
        override fun getFavoritesBySourceId(sourceId: Long): Flow<List<Manga>> = emptyFlow()
        override suspend fun getDuplicateLibraryManga(id: Long, title: String): List<MangaWithChapterCount> = emptyList()
        override suspend fun getUpcomingManga(
            statuses: Set<Long>,
            excludedCategories: List<Long>,
            includedCategories: List<Long>,
        ): Flow<List<Manga>> = emptyFlow()
        override suspend fun resetViewerFlags(): Boolean = false
        override suspend fun deleteNonLibraryManga(sourceIds: List<Long>, keepReadManga: Boolean) = Unit
        override suspend fun setMangaCategories(mangaId: Long, categoryIds: List<Long>) {
            categories[mangaId] = categoryIds.toSet()
        }
        override suspend fun getExcludedScanlators(mangaId: Long): Set<String> = emptySet()
        override fun getExcludedScanlatorsAsFlow(mangaId: Long): Flow<Set<String>> = emptyFlow()
        override suspend fun setExcludedScanlators(mangaId: Long, excludedScanlators: Set<String>) = Unit
        override suspend fun update(update: MangaUpdate): Boolean {
            val existing = books[update.id] ?: return false
            if (update.isSet(MangaUpdate::favoriteAt)) books[update.id] = existing.copy(favoriteAt = update.favoriteAt)
            return true
        }
        override suspend fun updateRemote(update: MangaRemoteUpdate): Boolean = false
        override suspend fun updateUserMetadata(id: Long, edits: MangaUserEdits): Boolean = true
        override suspend fun updateAll(mangaUpdates: List<MangaUpdate>): Boolean = mangaUpdates.all { update(it) }
        override suspend fun insertNetworkManga(manga: List<Manga>): List<Manga> {
            insertCalls += manga.size
            return manga
        }
    }

    private class EmptyChapterRepository : ChapterRepository {
        override suspend fun update(chapterUpdate: ChapterUpdate) = Unit
        override suspend fun updateAll(chapterUpdates: List<ChapterUpdate>) = Unit
        override suspend fun updateFromRemote(
            removedIds: List<Long>,
            added: List<Chapter>,
            updated: List<ChapterRemoteUpdate>,
        ): List<Chapter> = emptyList()
        override suspend fun getChapterByMangaId(mangaId: Long, applyFilter: Boolean): List<Chapter> = emptyList()
        override suspend fun getScanlatorsByMangaId(mangaId: Long): List<String> = emptyList()
        override fun getScanlatorsByMangaIdAsFlow(mangaId: Long): Flow<List<String>> = emptyFlow()
        override suspend fun getBookmarkedChaptersByMangaId(mangaId: Long): List<Chapter> = emptyList()
        override suspend fun getChapterById(id: Long): Chapter? = null
        override suspend fun getChapterByMangaIdAsFlow(mangaId: Long, applyScanlatorFilter: Boolean): Flow<List<Chapter>> = emptyFlow()
        override suspend fun getChapterByUrlAndMangaId(url: String, mangaId: Long): Chapter? = null
        override suspend fun getChapterSummaryByMangaId(mangaId: Long): ChapterSummary =
            throw UnsupportedOperationException()
    }

    private class EmptyHistoryRepository : HistoryRepository {
        override fun getHistory(query: String): Flow<List<HistoryWithRelations>> = emptyFlow()
        override suspend fun getLastHistory(): HistoryWithRelations? = null
        override suspend fun getTotalReadDuration(): Long = 0L
        override suspend fun getHistoryByMangaId(mangaId: Long): List<History> = emptyList()
        override suspend fun resetHistory(historyId: Long) = Unit
        override suspend fun resetHistoryByMangaId(mangaId: Long) = Unit
        override suspend fun deleteAllHistory(): Boolean = false
        override suspend fun deleteResetHistory() = Unit
        override suspend fun upsertHistory(historyUpdate: HistoryUpdate) = Unit
    }

    private companion object {
        val KEEP_CATEGORY = Category(77L, "Keep", 0L, 0L)
        const val PATRICK_ID = "profile_patrick"
        const val BRYAN_TREE = "tree://bryan-drive-folder"
        const val PATRICK_TREE = "tree://patrick-drive-folder"
        const val SAFE_SOURCE_ID = 100L
        const val OTHER_SOURCE_ID = 200L
        const val FAV = 1_764_540_000_000L
    }
}
