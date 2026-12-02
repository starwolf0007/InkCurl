package eu.kanade.tachiyomi.data.sync

import io.kotest.matchers.shouldBe
import java.time.Instant
import org.junit.jupiter.api.Test
import tachiyomi.domain.category.model.Category
import tachiyomi.domain.manga.model.MangaUserEdits

/**
 * The S2 library merge engine, tested as pure functions: membership,
 * tombstones, categories and the locked metadata layer. The rules are
 * Brief S2's — first sync is additive, tombstones are minted only from
 * the published record, and a removal must never resurrect.
 */
class SyncLibraryMergerTest {

    @Test
    fun `book added on one side appears in the merged state`() {
        val merged = merge(
            remoteManga = listOf(entry(favoriteAt = FAV)),
        )

        merged.manga shouldBe listOf(entry(favoriteAt = FAV))
        merged.tombstones shouldBe emptyList()
    }

    @Test
    fun `first sync is additive - an empty local library deletes nothing`() {
        val merged = merge(
            remoteManga = listOf(entry(url = "a", favoriteAt = FAV), entry(url = "b", favoriteAt = FAV)),
            remoteCategories = listOf(category("Shonen", updatedAt = T1_ISO)),
        )

        merged.manga.map { it.url } shouldBe listOf("a", "b")
        merged.categories.map { it.name } shouldBe listOf("Shonen")
        merged.tombstones shouldBe emptyList()
    }

    @Test
    fun `first sync is additive - a full local library publishes everything`() {
        val merged = merge(
            localManga = listOf(entry(url = "a", favoriteAt = FAV), entry(url = "b", favoriteAt = FAV)),
        )

        merged.manga.map { it.url } shouldBe listOf("a", "b")
        merged.tombstones shouldBe emptyList()
    }

    @Test
    fun `removal mints a tombstone and drops the entry`() {
        val merged = merge(
            remoteManga = listOf(entry(favoriteAt = FAV)),
            published = published(mangaKeys = setOf(KEY)),
        )

        merged.manga shouldBe emptyList()
        merged.tombstones shouldBe listOf(
            SyncTombstone(SyncTombstone.Kind.MANGA, sourceId = 5, url = "book-1", deletedAt = NOW_ISO),
        )
    }

    @Test
    fun `a removal stays removed on the next pass`() {
        val first = merge(
            remoteManga = listOf(entry(favoriteAt = FAV)),
            published = published(mangaKeys = setOf(KEY)),
        )
        // The writer's published record advances to what it actually wrote.
        val second = merge(
            remoteTombstones = first.tombstones,
            published = SyncPublishedState(
                mangaKeys = first.manga.map { it.key() }.toSet(),
                categories = first.categories.associateBy { it.name },
            ),
        )

        second.manga shouldBe emptyList()
        second.tombstones shouldBe first.tombstones
    }

    @Test
    fun `tombstone is never minted for a book the device never published`() {
        val merged = merge(
            remoteManga = listOf(entry(favoriteAt = FAV)),
            published = SyncPublishedState(),
        )

        merged.manga shouldBe listOf(entry(favoriteAt = FAV))
        merged.tombstones shouldBe emptyList()
    }

    @Test
    fun `re-adding a book after its removal beats the tombstone`() {
        val merged = merge(
            localManga = listOf(entry(favoriteAt = FAV_AFTER_TOMBSTONE)),
            remoteTombstones = listOf(
                SyncTombstone(SyncTombstone.Kind.MANGA, sourceId = 5, url = "book-1", deletedAt = T1_ISO),
            ),
        )

        merged.manga shouldBe listOf(entry(favoriteAt = FAV_AFTER_TOMBSTONE))
    }

    @Test
    fun `merged membership takes the earlier favoriteAt`() {
        val merged = merge(
            localManga = listOf(entry(favoriteAt = FAV_LATER)),
            remoteManga = listOf(entry(favoriteAt = FAV)),
        )

        merged.manga.single().favoriteAt shouldBe FAV
    }

    @Test
    fun `category rename travels and books stay in the renamed category`() {
        val merged = merge(
            localManga = listOf(entry(favoriteAt = FAV, categories = listOf("Shonen (done)"))),
            localCategories = listOf(category("Shonen (done)")),
            remoteManga = listOf(entry(favoriteAt = FAV, categories = listOf("Shonen"))),
            remoteCategories = listOf(category("Shonen", updatedAt = T1_ISO)),
            published = published(
                categories = mapOf("Shonen" to category("Shonen", updatedAt = T1_ISO)),
            ),
        )

        merged.categories.map { it.name } shouldBe listOf("Shonen (done)")
        merged.manga.single().categories shouldBe listOf("Shonen (done)")
        merged.tombstones shouldBe listOf(
            SyncTombstone(SyncTombstone.Kind.CATEGORY, name = "Shonen", deletedAt = NOW_ISO),
        )
    }

    @Test
    fun `renaming on both devices to different names produces two categories`() {
        val merged = merge(
            localCategories = listOf(category("Done")),
            remoteCategories = listOf(category("Finished", updatedAt = T1_ISO)),
            remoteTombstones = listOf(
                SyncTombstone(SyncTombstone.Kind.CATEGORY, name = "Shonen", deletedAt = T1_ISO),
            ),
            published = published(
                categories = mapOf("Shonen" to category("Shonen", updatedAt = T0_ISO)),
            ),
        )

        merged.categories.map { it.name } shouldBe listOf("Done", "Finished")
    }

    @Test
    fun `category tombstone beats a stale entry, and a re-created category beats the tombstone`() {
        val stale = merge(
            remoteCategories = listOf(category("Old", updatedAt = T1_ISO)),
            remoteTombstones = listOf(
                SyncTombstone(SyncTombstone.Kind.CATEGORY, name = "Old", deletedAt = T2_ISO),
            ),
        )
        stale.categories shouldBe emptyList()

        // Re-created locally after the deletion: stamped now, which is
        // newer than the tombstone, so the entry wins.
        val recreated = merge(
            localCategories = listOf(category("Old")),
            remoteTombstones = listOf(
                SyncTombstone(SyncTombstone.Kind.CATEGORY, name = "Old", deletedAt = T2_ISO),
            ),
        )
        recreated.categories.map { it.name } shouldBe listOf("Old")
    }

    @Test
    fun `deleting a category prunes it from books`() {
        val merged = merge(
            remoteManga = listOf(entry(favoriteAt = FAV, categories = listOf("Shonen"))),
            remoteCategories = listOf(category("Shonen", updatedAt = T1_ISO)),
            published = published(
                categories = mapOf("Shonen" to category("Shonen", updatedAt = T1_ISO)),
            ),
        )

        merged.categories shouldBe emptyList()
        merged.manga.single().categories shouldBe emptyList()
    }

    @Test
    fun `hidden category flag travels with the winning entry`() {
        val merged = merge(
            localCategories = listOf(category("Secret", flags = 0)),
            remoteCategories = listOf(
                category("Secret", flags = Category.HIDDEN_FLAG, updatedAt = T2_ISO),
            ),
            published = published(
                categories = mapOf("Secret" to category("Secret", flags = 0, updatedAt = T1_ISO)),
            ),
        )

        merged.categories.single().flags shouldBe Category.HIDDEN_FLAG
    }

    @Test
    fun `local metadata lock survives the other side's different lock`() {
        val merged = merge(
            localManga = listOf(entry(favoriteAt = FAV, edits = MangaUserEdits(title = "Mine"))),
            remoteManga = listOf(entry(favoriteAt = FAV, edits = MangaUserEdits(title = "Theirs"))),
        )

        merged.manga.single().userEdits.title shouldBe "Mine"
    }

    @Test
    fun `metadata lock fills a field the local side never set, and dismissals union`() {
        val merged = merge(
            localManga = listOf(
                entry(favoriteAt = FAV, edits = MangaUserEdits(dismissedSuggestions = "author:aa")),
            ),
            remoteManga = listOf(
                entry(
                    favoriteAt = FAV,
                    edits = MangaUserEdits(
                        author = "Corrected Author",
                        dismissedSuggestions = "title:bb",
                    ),
                ),
            ),
        )

        val edits = merged.manga.single().userEdits
        edits.author shouldBe "Corrected Author"
        edits.dismissedHashes() shouldBe mapOf("author" to "aa", "title" to "bb")
    }

    @Test
    fun `book categories are the union of both sides`() {
        val merged = merge(
            localManga = listOf(entry(favoriteAt = FAV, categories = listOf("A"))),
            localCategories = listOf(category("A")),
            remoteManga = listOf(entry(favoriteAt = FAV, categories = listOf("B"))),
            remoteCategories = listOf(category("B", updatedAt = T1_ISO)),
        )

        merged.manga.single().categories shouldBe listOf("A", "B")
    }

    // region Restore reseed (Bryan's Dec 2 vote: add the safeguards)

    @Test
    fun `a tombstone newer than a stale local entry removes it when there is no reseed`() {
        val merged = merge(
            localManga = listOf(entry(favoriteAt = FAV)),
            remoteTombstones = listOf(
                SyncTombstone(SyncTombstone.Kind.MANGA, sourceId = 5, url = "book-1", deletedAt = TOMBSTONE_ISO),
            ),
        )

        merged.manga shouldBe emptyList()
        merged.tombstones.size shouldBe 1
    }

    @Test
    fun `reseed - a restored series survives a pre-restore tombstone and the tombstone is dropped`() {
        val merged = merge(
            localManga = listOf(entry(favoriteAt = FAV)),
            remoteTombstones = listOf(
                SyncTombstone(SyncTombstone.Kind.MANGA, sourceId = 5, url = "book-1", deletedAt = TOMBSTONE_ISO),
            ),
            published = SyncPublishedState(authoritativeAt = NOW_ISO),
        )

        merged.manga shouldBe listOf(entry(favoriteAt = FAV))
        merged.tombstones shouldBe emptyList()
    }

    @Test
    fun `reseed - a restored category survives a pre-restore tombstone`() {
        val merged = merge(
            localCategories = listOf(category("Kept")),
            remoteTombstones = listOf(
                SyncTombstone(SyncTombstone.Kind.CATEGORY, name = "Kept", deletedAt = TOMBSTONE_ISO),
            ),
            published = SyncPublishedState(
                categories = mapOf("Kept" to category("Kept", updatedAt = T1_ISO)),
                authoritativeAt = NOW_ISO,
            ),
        )

        merged.categories.map { it.name } shouldBe listOf("Kept")
        merged.tombstones shouldBe emptyList()
    }

    @Test
    fun `reseed does not resurrect a book the restore did not bring back`() {
        val merged = merge(
            remoteManga = listOf(entry(favoriteAt = FAV)),
            remoteTombstones = listOf(
                SyncTombstone(SyncTombstone.Kind.MANGA, sourceId = 5, url = "book-1", deletedAt = TOMBSTONE_ISO),
            ),
            published = SyncPublishedState(authoritativeAt = NOW_ISO),
        )

        merged.manga shouldBe emptyList()
        merged.tombstones.size shouldBe 1
    }

    // endregion

    // region Fixtures

    private fun merge(
        localManga: List<SyncLibraryEntry> = emptyList(),
        localCategories: List<SyncCategoryEntry> = emptyList(),
        remoteManga: List<SyncLibraryEntry> = emptyList(),
        remoteCategories: List<SyncCategoryEntry> = emptyList(),
        remoteTombstones: List<SyncTombstone> = emptyList(),
        published: SyncPublishedState = SyncPublishedState(),
        now: Instant = NOW,
    ): SyncMerger.LibraryMergeResult = SyncMerger.mergeLibrary(
        localManga = localManga,
        localCategories = localCategories,
        remoteManga = remoteManga,
        remoteCategories = remoteCategories,
        remoteTombstones = remoteTombstones,
        published = published,
        now = now,
    )

    private fun published(
        mangaKeys: Set<SyncMangaKey> = emptySet(),
        categories: Map<String, SyncCategoryEntry> = emptyMap(),
    ): SyncPublishedState = SyncPublishedState(mangaKeys = mangaKeys, categories = categories)

    private fun entry(
        sourceId: Long = 5,
        url: String = "book-1",
        title: String = "Book",
        favoriteAt: Long? = null,
        categories: List<String> = emptyList(),
        edits: MangaUserEdits = MangaUserEdits(),
    ): SyncLibraryEntry = SyncLibraryEntry(
        sourceId = sourceId,
        sourceName = "MangaDex",
        sourceLang = "en",
        url = url,
        title = title,
        favoriteAt = favoriteAt,
        categories = categories,
        userEdits = edits,
    )

    private fun category(
        name: String,
        order: Long = 0,
        flags: Long = 0,
        updatedAt: String = "",
    ): SyncCategoryEntry = SyncCategoryEntry(name = name, order = order, flags = flags, updatedAt = updatedAt)

    private companion object {
        val KEY = SyncMangaKey(5, "book-1")
        val NOW: Instant = Instant.parse("2026-12-02T10:00:00Z")
        const val NOW_ISO = "2026-12-02T10:00:00Z"
        const val T0_ISO = "2026-10-01T10:00:00Z"
        const val T1_ISO = "2026-11-01T10:00:00Z"
        const val T2_ISO = "2026-11-15T10:00:00Z"

        /** A deletion recorded after [FAV] but before the reseed at [NOW]. */
        const val TOMBSTONE_ISO = "2026-11-28T10:00:00Z"

        /** A membership clock (epoch millis) comfortably before [NOW]. */
        val FAV: Long = Instant.parse("2026-11-20T10:00:00Z").toEpochMilli()

        /** A membership clock after the T1 tombstone but before [NOW]. */
        val FAV_AFTER_TOMBSTONE: Long = Instant.parse("2026-11-10T10:00:00Z").toEpochMilli()
        val FAV_LATER: Long = Instant.parse("2026-11-25T10:00:00Z").toEpochMilli()
    }
}
