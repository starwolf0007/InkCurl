package eu.kanade.tachiyomi.data.sync

import io.kotest.matchers.shouldBe
import java.time.Instant
import org.junit.jupiter.api.Test
import tachiyomi.domain.manga.model.MangaUserEdits

/**
 * Sync-hardening slice, Phase 1 (test-first): the pure merge tests.
 *
 * H4 — tombstone vs earliest favoriteAt on re-add. [SyncMerger.mergeLibrary]
 * merges two membership entries by taking the *earlier* `favoriteAt`, and
 * only then compares the result against the tombstone. A book that was
 * removed and later re-added therefore loses to its own deletion whenever
 * the other copy of the entry still carries the original (pre-deletion)
 * favoriteAt: the re-add — the newest membership event — is erased by the
 * min() before the tombstone comparison ever sees it. The tombstone must be
 * compared against the most recent (re-)add, not the earliest.
 *
 * These tests are written against the pinned behaviour and are expected to
 * FAIL until the fix lands; the one control test pins the behaviour that
 * must not change (a book nobody re-added stays deleted).
 */
class SyncHardeningMergerTest {

    @Test
    fun `H4 - local re-add beats a tombstone when the file entry carries the original favoriteAt`() {
        val merged = merge(
            localManga = listOf(entry(favoriteAt = READD)),
            remoteManga = listOf(entry(favoriteAt = ORIG)),
            remoteTombstones = listOf(mangaTombstone(deletedAt = DEL_ISO)),
        )

        merged.manga.map { it.key() } shouldBe listOf(KEY)
    }

    @Test
    fun `H4 - remote re-add beats a tombstone when the local entry carries the original favoriteAt`() {
        val merged = merge(
            localManga = listOf(entry(favoriteAt = ORIG)),
            remoteManga = listOf(entry(favoriteAt = READD)),
            remoteTombstones = listOf(mangaTombstone(deletedAt = DEL_ISO)),
        )

        merged.manga.map { it.key() } shouldBe listOf(KEY)
    }

    @Test
    fun `H4 control - a book nobody re-added stays deleted`() {
        val merged = merge(
            localManga = listOf(entry(favoriteAt = ORIG)),
            remoteManga = listOf(entry(favoriteAt = ORIG)),
            remoteTombstones = listOf(mangaTombstone(deletedAt = DEL_ISO)),
        )

        merged.manga shouldBe emptyList()
        merged.tombstones shouldBe listOf(mangaTombstone(deletedAt = DEL_ISO))
    }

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

    private fun entry(
        sourceId: Long = 5,
        url: String = "book-1",
        favoriteAt: Long? = null,
        categories: List<String> = emptyList(),
    ): SyncLibraryEntry = SyncLibraryEntry(
        sourceId = sourceId,
        sourceName = "MangaDex",
        sourceLang = "en",
        url = url,
        title = "Book",
        favoriteAt = favoriteAt,
        categories = categories,
        userEdits = MangaUserEdits(),
    )

    private fun mangaTombstone(deletedAt: String): SyncTombstone = SyncTombstone(
        kind = SyncTombstone.Kind.MANGA,
        sourceId = 5,
        url = "book-1",
        deletedAt = deletedAt,
    )

    private companion object {
        val KEY = SyncMangaKey(5, "book-1")
        val NOW: Instant = Instant.parse("2026-12-03T10:00:00Z")

        /** The original add: before the deletion. */
        val ORIG: Long = Instant.parse("2026-11-01T10:00:00Z").toEpochMilli()

        /** The deletion: after the original add, before the re-add. */
        const val DEL_ISO = "2026-11-20T10:00:00Z"

        /** The re-add: after the deletion. */
        val READD: Long = Instant.parse("2026-12-01T10:00:00Z").toEpochMilli()
    }
}
