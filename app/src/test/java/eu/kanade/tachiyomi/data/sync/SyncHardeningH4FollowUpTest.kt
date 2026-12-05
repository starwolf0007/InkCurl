package eu.kanade.tachiyomi.data.sync

import io.kotest.matchers.shouldBe
import java.time.Instant
import org.junit.jupiter.api.Test
import tachiyomi.domain.manga.model.MangaUserEdits

/**
 * Sync-hardening slice, Phase 2a (Claude): follow-up tests for H4.
 *
 * Phase 1's H4 tests assert only that a re-added book survives ONE merge.
 * A tempting fix passes them: compare the tombstone against the newest
 * favoriteAt but keep storing the merged (earliest) favoriteAt. That fix
 * loses the re-add on the very next pass, because the stored clock is the
 * pre-deletion one and the tombstone is still in the file. These tests pin
 * what the first-merge tests cannot see.
 *
 * Expected on personal-main 5b648d7 (the 2a fix is in): all six PASS. Run
 * against the pre-2a merger instead, the first two FAIL and the other four
 * PASS (they pin behaviour the fix must keep). Verified in a standalone
 * Kotlin harness (real SyncMerger.kt and entry files, stubbed annotations,
 * kotest and JUnit); NOT yet run under Gradle.
 */
class SyncHardeningH4FollowUpTest {

    @Test
    fun `H4 follow-up - the surviving entry carries the re-add time, not the pre-deletion time`() {
        val merged = merge(
            local = listOf(entry(READD)),
            remote = listOf(entry(ORIG)),
            tombstones = listOf(tombstone()),
        )

        merged.manga.single().favoriteAt shouldBe READD
    }

    @Test
    fun `H4 follow-up - a second pass over the merged result keeps the re-added book`() {
        val first = merge(
            local = listOf(entry(ORIG)),
            remote = listOf(entry(READD)),
            tombstones = listOf(tombstone()),
        )
        first.manga.map { it.key() } shouldBe listOf(KEY)

        // The other device's next pass: it applied the first result locally
        // and finds the same result (plus the still-present tombstone) in
        // the file it wrote.
        val second = merge(
            local = first.manga,
            remote = first.manga,
            tombstones = first.tombstones,
        )

        second.manga.map { it.key() } shouldBe listOf(KEY)
    }

    @Test
    fun `H4 follow-up - two post-deletion values merge to the earlier one`() {
        val merged = merge(
            local = listOf(entry(READD + DAY_MS)),
            remote = listOf(entry(READD)),
            tombstones = listOf(tombstone()),
        )

        merged.manga.single().favoriteAt shouldBe READD
    }

    @Test
    fun `H4 control - a favoriteAt exactly at the deletion instant stays deleted`() {
        val merged = merge(
            local = listOf(entry(DEL)),
            remote = listOf(entry(DEL)),
            tombstones = listOf(tombstone()),
        )

        merged.manga shouldBe emptyList()
    }

    @Test
    fun `H4 control - without a tombstone the merged clock is still the earliest favoriteAt`() {
        val merged = merge(
            local = listOf(entry(READD)),
            remote = listOf(entry(ORIG)),
        )

        merged.manga.single().favoriteAt shouldBe ORIG
    }

    @Test
    fun `H4 control - a book nobody re-added stays deleted and keeps its tombstone`() {
        val merged = merge(
            local = listOf(entry(ORIG)),
            remote = listOf(entry(ORIG)),
            tombstones = listOf(tombstone()),
        )

        merged.manga shouldBe emptyList()
        merged.tombstones shouldBe listOf(tombstone())
    }

    // region Fixtures

    private fun merge(
        local: List<SyncLibraryEntry> = emptyList(),
        remote: List<SyncLibraryEntry> = emptyList(),
        tombstones: List<SyncTombstone> = emptyList(),
    ): SyncMerger.LibraryMergeResult = SyncMerger.mergeLibrary(
        localManga = local,
        localCategories = emptyList(),
        remoteManga = remote,
        remoteCategories = emptyList(),
        remoteTombstones = tombstones,
        published = SyncPublishedState(),
        now = NOW,
    )

    private fun entry(favoriteAt: Long?): SyncLibraryEntry = SyncLibraryEntry(
        sourceId = 5,
        sourceName = "MangaDex",
        sourceLang = "en",
        url = "book-1",
        title = "Book",
        favoriteAt = favoriteAt,
        userEdits = MangaUserEdits(),
    )

    private fun tombstone(): SyncTombstone = SyncTombstone(
        kind = SyncTombstone.Kind.MANGA,
        sourceId = 5,
        url = "book-1",
        deletedAt = DEL_ISO,
    )

    private companion object {
        val KEY = SyncMangaKey(5, "book-1")
        val NOW: Instant = Instant.parse("2026-12-03T10:00:00Z")
        const val DAY_MS = 86_400_000L
        const val DEL_ISO = "2026-11-20T10:00:00Z"
        val ORIG: Long = Instant.parse("2026-11-01T10:00:00Z").toEpochMilli()
        val DEL: Long = Instant.parse(DEL_ISO).toEpochMilli()
        val READD: Long = Instant.parse("2026-12-01T10:00:00Z").toEpochMilli()
    }

    // endregion
}
