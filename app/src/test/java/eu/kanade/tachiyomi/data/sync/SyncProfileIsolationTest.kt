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
                    categoryRepository = FakeCategoryRepository(),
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

                // 1. Bryan's profile (ungated) syncs to Bryan's Drive folder with both books.
                gate.isEnabled() shouldBe false
                manager.syncNow() shouldBe SyncManager.Outcome.SUCCESS
                provider.decoded(BRYAN_TREE).manga.map { it.url }.toSet() shouldBe setOf("/approved", "/parent-only")
                provider.hasTree(PATRICK_TREE) shouldBe false

                // 2. Switch to Patrick's profile (gated): syncs ONLY to Patrick's Drive folder,
                //    carrying ONLY Patrick's approved title (never Bryan's unapproved title).
                activeProfileFlow.value = PATRICK_ID
                manager.onProfileChanged()
                withTimeout(5_000) {
                    while (!gate.isEnabled()) {
                        delay(10)
                    }
                }
                manager.syncNow() shouldBe SyncManager.Outcome.SUCCESS
                provider.decoded(PATRICK_TREE).manga.map { it.url } shouldBe listOf("/approved")
                // Bryan's folder and published record remain untouched.
                provider.decoded(BRYAN_TREE).manga.map { it.url }.toSet() shouldBe setOf("/approved", "/parent-only")
                publishedStore.load(ReaderProfile.DEFAULT_PROFILE_ID).folderUri shouldBe BRYAN_TREE
                publishedStore.load(PATRICK_ID).folderUri shouldBe PATRICK_TREE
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
        private val books: MutableMap<Long, Manga> = initial.associateBy { it.id }.toMutableMap()
        override suspend fun getLibraryManga(): List<LibraryManga> =
            books.values.filter { it.favoriteAt != null }.map { manga ->
                LibraryManga(manga, emptyList(), 0, 0, 0, 0, 0, 0)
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
        override suspend fun setMangaCategories(mangaId: Long, categoryIds: List<Long>) = Unit
        override suspend fun getExcludedScanlators(mangaId: Long): Set<String> = emptySet()
        override fun getExcludedScanlatorsAsFlow(mangaId: Long): Flow<Set<String>> = emptyFlow()
        override suspend fun setExcludedScanlators(mangaId: Long, excludedScanlators: Set<String>) = Unit
        override suspend fun update(update: MangaUpdate): Boolean = true
        override suspend fun updateRemote(update: MangaRemoteUpdate): Boolean = false
        override suspend fun updateUserMetadata(id: Long, edits: MangaUserEdits): Boolean = true
        override suspend fun updateAll(mangaUpdates: List<MangaUpdate>): Boolean = true
        override suspend fun insertNetworkManga(manga: List<Manga>): List<Manga> = manga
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
        const val PATRICK_ID = "profile_patrick"
        const val BRYAN_TREE = "tree://bryan-drive-folder"
        const val PATRICK_TREE = "tree://patrick-drive-folder"
        const val SAFE_SOURCE_ID = 100L
        const val OTHER_SOURCE_ID = 200L
        const val FAV = 1_764_540_000_000L
    }
}
