package eu.kanade.tachiyomi.data.sync

import io.kotest.matchers.shouldBe
import java.time.Instant
import org.junit.jupiter.api.Test

/**
 * Sync-hardening slice, Phase 2b (Claude): the pure tests for the two
 * per-item clocks — `bookmarkUpdatedAt` (chapter bookmarks) and
 * `categoriesUpdatedAt` (a book's category set, H5).
 *
 * Authored from a standalone Kotlin harness (real SyncMerger.kt and the two
 * entry files, stubbed serialization annotations and MangaUserEdits); NOT yet
 * run under Gradle. They need the 2b patch to compile (new fields and
 * SyncMerger.stampBookmarks); at 2a the behaviour they pin is the bug: a
 * removal made on one device is merged back by OR / union on the next pass.
 */
class SyncHardeningStampTest {

    // region bookmarkUpdatedAt — chapter merge

    @Test
    fun `bookmark - an un-bookmark with the newer clock beats the other side's bookmark`() {
        val merged = SyncMerger.mergeEntry(chapter(bm = false, at = T1), chapter(bm = true, at = T0))

        merged.bookmark shouldBe false
        merged.bookmarkUpdatedAt shouldBe T1
    }

    @Test
    fun `bookmark - a clocked clear beats a legacy bookmark with no clock`() {
        SyncMerger.mergeEntry(chapter(bm = false, at = T1), chapter(bm = true)).bookmark shouldBe false
    }

    @Test
    fun `bookmark control - no clocks anywhere merges by OR, as before`() {
        SyncMerger.mergeEntry(chapter(bm = true), chapter(bm = false)).bookmark shouldBe true
        SyncMerger.mergeEntry(chapter(bm = false), chapter(bm = true)).bookmark shouldBe true
        SyncMerger.mergeEntry(chapter(), chapter()).bookmark shouldBe false
    }

    @Test
    fun `bookmark - the newer clock wins in either direction and a tie keeps OR`() {
        SyncMerger.mergeEntry(chapter(bm = true, at = T1), chapter(bm = false, at = T0)).bookmark shouldBe true
        SyncMerger.mergeEntry(chapter(bm = true, at = T0), chapter(bm = false, at = T1)).bookmark shouldBe false
        SyncMerger.mergeEntry(chapter(bm = true, at = T1), chapter(bm = false, at = T1)).bookmark shouldBe true
    }

    @Test
    fun `bookmark control - the read and page winner is still chosen by readAt`() {
        val local = chapter(read = true, page = 9, readAt = T1, bm = false, at = T0)
        val remote = chapter(read = false, page = 2, readAt = T0, bm = true, at = T1)

        val merged = SyncMerger.mergeEntry(local, remote)

        merged.read shouldBe true
        merged.lastPageRead shouldBe 9L
        merged.bookmark shouldBe true
        merged.bookmarkUpdatedAt shouldBe T1
    }

    // endregion

    // region bookmark stamping

    @Test
    fun `stamp - a bookmark never published is stamped now`() {
        SyncMerger.stampBookmarks(listOf(chapter(bm = true)), SyncPublishedState(), NOW)
            .single().bookmarkUpdatedAt shouldBe NOW.toString()
    }

    @Test
    fun `stamp - an unchanged bookmark keeps its published clock`() {
        val published = SyncPublishedState(bookmarks = listOf(PublishedBookmark(1, "c1", true, T0)))

        SyncMerger.stampBookmarks(listOf(chapter(bm = true)), published, NOW)
            .single().bookmarkUpdatedAt shouldBe T0
    }

    @Test
    fun `stamp - a cleared bookmark is stamped now`() {
        val published = SyncPublishedState(bookmarks = listOf(PublishedBookmark(1, "c1", true, T0)))

        val stamped = SyncMerger.stampBookmarks(listOf(chapter(bm = false)), published, NOW).single()

        stamped.bookmark shouldBe false
        stamped.bookmarkUpdatedAt shouldBe NOW.toString()
    }

    @Test
    fun `stamp - the new clock is strictly later than the one it supersedes`() {
        val published = SyncPublishedState(
            bookmarks = listOf(PublishedBookmark(1, "c1", true, NOW.toString())),
        )

        SyncMerger.stampBookmarks(listOf(chapter(bm = false)), published, NOW)
            .single().bookmarkUpdatedAt shouldBe NOW.plusMillis(1).toString()
    }

    @Test
    fun `stamp control - a never-published non-bookmark stays unstamped`() {
        SyncMerger.stampBookmarks(listOf(chapter(read = true)), SyncPublishedState(), NOW)
            .single().bookmarkUpdatedAt shouldBe null
    }

    // endregion

    // region H5 — per-book categories

    @Test
    fun `H5 - a removal made here is not undone by the stale file membership`() {
        val merged = library(
            local = listOf(book(emptyList())),
            remote = listOf(book(listOf("C"))),
            published = published(listOf("C")),
        ).manga.single()

        merged.categories shouldBe emptyList()
        merged.categoriesUpdatedAt shouldBe NOW.toString()
    }

    @Test
    fun `H5 - a removal clocked on the other device wins over an unchanged local set`() {
        library(
            local = listOf(book(listOf("C"))),
            remote = listOf(book(emptyList(), T1)),
            published = published(listOf("C")),
        ).manga.single().categories shouldBe emptyList()
    }

    @Test
    fun `H5 control - a book never published here merges additively even against a clocked file`() {
        library(
            local = listOf(book(listOf("D"))),
            remote = listOf(book(listOf("C"), T1)),
            published = SyncPublishedState(),
        ).manga.single().categories.sorted() shouldBe listOf("C", "D")
    }

    @Test
    fun `H5 - both changed - the newer clock wins the whole set and a tie unions`() {
        library(
            local = listOf(book(listOf("D"), T1)),
            remote = listOf(book(listOf("C"), T0)),
            published = published(listOf("C"), T0),
        ).manga.single().categories shouldBe listOf("D")
        library(
            local = listOf(book(listOf("D"), T0)),
            remote = listOf(book(listOf("C"), T1)),
            published = published(listOf("D"), T0),
        ).manga.single().categories shouldBe listOf("C")
        library(
            local = listOf(book(listOf("D"), T1)),
            remote = listOf(book(listOf("C"), T1)),
            published = published(listOf("D"), T1),
        ).manga.single().categories.sorted() shouldBe listOf("C", "D")
    }

    @Test
    fun `H5 control - neither side clocked and the book published merges by union, as before`() {
        library(
            local = listOf(book(listOf("C"))),
            remote = listOf(book(listOf("D"))),
            published = published(listOf("C")),
        ).manga.single().categories.sorted() shouldBe listOf("C", "D")
    }

    @Test
    fun `H5 - an unchanged local set keeps its published clock so the other device's newer edit can win`() {
        library(
            local = listOf(book(listOf("C"))),
            remote = listOf(book(emptyList(), T1)),
            published = published(listOf("C"), T0),
        ).manga.single().categories shouldBe emptyList()
    }

    @Test
    fun `H5 control - a category that did not survive the category merge is still pruned`() {
        library(
            local = listOf(book(emptyList())),
            remote = listOf(book(listOf("GONE"), T1)),
            published = published(emptyList()),
            categories = listOf("C"),
        ).manga.single().categories shouldBe emptyList()
    }

    @Test
    fun `H5 - a second pass over the merged result changes nothing`() {
        val first = library(
            local = listOf(book(emptyList())),
            remote = listOf(book(listOf("C"))),
            published = published(listOf("C")),
        ).manga.single()

        val second = library(
            local = listOf(first),
            remote = listOf(first),
            published = published(first.categories, first.categoriesUpdatedAt),
        ).manga.single()

        second.categories shouldBe first.categories
        second.categoriesUpdatedAt shouldBe first.categoriesUpdatedAt
    }

    // endregion

    // region Fixtures

    private fun chapter(
        read: Boolean = false,
        page: Long = 0,
        readAt: String? = null,
        bm: Boolean = false,
        at: String? = null,
    ) = SyncChapterEntry(1, "c1", read, page, readAt, bm, at)

    private fun book(categories: List<String>, at: String? = null) = SyncLibraryEntry(
        sourceId = 5,
        sourceName = "MangaDex",
        sourceLang = "en",
        url = "b",
        title = "Book",
        favoriteAt = 1L,
        categories = categories,
        categoriesUpdatedAt = at,
    )

    private fun library(
        local: List<SyncLibraryEntry>,
        remote: List<SyncLibraryEntry>,
        published: SyncPublishedState,
        categories: List<String> = listOf("C", "D"),
    ): SyncMerger.LibraryMergeResult = SyncMerger.mergeLibrary(
        localManga = local,
        localCategories = categories.map { SyncCategoryEntry(it, 0, 0) },
        remoteManga = remote,
        remoteCategories = categories.map { SyncCategoryEntry(it, 0, 0, T0) },
        remoteTombstones = emptyList(),
        published = published,
        now = NOW,
    )

    private fun published(categories: List<String>, at: String? = null) = SyncPublishedState(
        mangaKeys = setOf(SyncMangaKey(5, "b")),
        categories = mapOf(
            "C" to SyncCategoryEntry("C", 0, 0, T0),
            "D" to SyncCategoryEntry("D", 0, 0, T0),
        ),
        bookCategories = listOf(PublishedBookCategories(5, "b", categories, at)),
    )

    private companion object {
        const val T0 = "2026-12-01T10:00:00Z"
        const val T1 = "2026-12-02T10:00:00Z"
        val NOW: Instant = Instant.parse("2026-12-03T10:00:00Z")
    }

    // endregion
}
