package eu.kanade.tachiyomi.data.sync

import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.parallel.Execution
import org.junit.jupiter.api.parallel.ExecutionMode

/**
 * The S1 merge rules, exactly as briefed: newer readAt wins (both fields from
 * the winner), a tie goes to the higher page, read never regresses, and
 * chapters on only one side are carried as-is.
 */
@Execution(ExecutionMode.CONCURRENT)
class SyncMergerTest {

    private fun entry(
        mangaId: Long = 1,
        url: String = "chapter-1",
        read: Boolean = false,
        page: Long = 0,
        readAt: String? = null,
        bookmark: Boolean = false,
    ) = SyncChapterEntry(
        mangaId = mangaId,
        url = url,
        read = read,
        lastPageRead = page,
        readAt = readAt,
        bookmark = bookmark,
    )

    @Test
    fun `newer remote read wins`() {
        val local = entry(read = false, page = 3, readAt = T1)
        val remote = entry(read = true, page = 9, readAt = T2)

        val merged = SyncMerger.mergeEntry(local, remote)

        merged shouldBe entry(read = true, page = 9, readAt = T2)
    }

    @Test
    fun `newer local read wins`() {
        val local = entry(read = true, page = 14, readAt = T2)
        val remote = entry(read = false, page = 2, readAt = T1)

        val merged = SyncMerger.mergeEntry(local, remote)

        merged shouldBe entry(read = true, page = 14, readAt = T2)
    }

    @Test
    fun `tie on readAt goes to the higher page`() {
        val lower = entry(read = true, page = 4, readAt = T1)
        val higher = entry(read = true, page = 11, readAt = T1)

        SyncMerger.mergeEntry(lower, higher).lastPageRead shouldBe 11
        SyncMerger.mergeEntry(higher, lower).lastPageRead shouldBe 11
    }

    @Test
    fun `both missing readAt goes to the higher page`() {
        val lower = entry(page = 2, readAt = null)
        val higher = entry(page = 6, readAt = null)

        SyncMerger.mergeEntry(lower, higher).lastPageRead shouldBe 6
        SyncMerger.mergeEntry(higher, lower).lastPageRead shouldBe 6
    }

    @Test
    fun `a real timestamp always beats a missing one`() {
        val noClock = entry(read = true, page = 99, readAt = null)
        val clocked = entry(read = false, page = 1, readAt = T1)

        val merged = SyncMerger.mergeEntry(noClock, clocked)

        // The clocked entry wins on recency despite the lower page;
        // read still cannot regress.
        merged.lastPageRead shouldBe 1
        merged.readAt shouldBe T1
        merged.read shouldBe true
    }

    @Test
    fun `malformed readAt counts as missing`() {
        val malformed = entry(page = 7, readAt = "not-a-date")
        val clocked = entry(page = 1, readAt = T1)

        SyncMerger.mergeEntry(malformed, clocked).lastPageRead shouldBe 1
    }

    @Test
    fun `read never regresses when the winner is unread`() {
        val winner = entry(read = false, page = 5, readAt = T2)
        val loser = entry(read = true, page = 8, readAt = T1)

        val merged = SyncMerger.mergeEntry(winner, loser)

        merged.read shouldBe true
        merged.lastPageRead shouldBe 5
        merged.readAt shouldBe T2
    }

    @Test
    fun `read never regresses on a tie`() {
        val local = entry(read = false, page = 10, readAt = T1)
        val remote = entry(read = true, page = 2, readAt = T1)

        val merged = SyncMerger.mergeEntry(local, remote)

        merged.read shouldBe true
        merged.lastPageRead shouldBe 10
    }

    @Test
    fun `bookmark merges by OR - either side bookmarked wins`() {
        SyncMerger.mergeEntry(
            entry(bookmark = true, readAt = T1),
            entry(bookmark = false, readAt = T1),
        ).bookmark shouldBe true
        SyncMerger.mergeEntry(
            entry(bookmark = false, readAt = T1),
            entry(bookmark = true, readAt = T1),
        ).bookmark shouldBe true
        SyncMerger.mergeEntry(
            entry(bookmark = false, readAt = T1),
            entry(bookmark = false, readAt = T1),
        ).bookmark shouldBe false
    }

    @Test
    fun `bookmark never regresses when the winner is unbookmarked`() {
        // The newer read wins the entry, but the loser's bookmark survives:
        // un-bookmarking does not propagate (the documented trade-off).
        val winner = entry(read = true, page = 9, readAt = T2, bookmark = false)
        val loser = entry(read = false, page = 2, readAt = T1, bookmark = true)

        val merged = SyncMerger.mergeEntry(winner, loser)

        merged.bookmark shouldBe true
        merged.read shouldBe true
        merged.lastPageRead shouldBe 9
        merged.readAt shouldBe T2
    }

    @Test
    fun `chapters on only one side are carried as-is`() {
        val onlyLocal = entry(url = "a", read = true, page = 3, readAt = T1)
        val onlyRemote = entry(url = "b", read = false, page = 8, readAt = T2)

        val merged = SyncMerger.merge(listOf(onlyLocal), listOf(onlyRemote))

        merged shouldBe listOf(onlyLocal, onlyRemote)
    }

    @Test
    fun `merge unions overlapping sets and sorts deterministically`() {
        val local = listOf(
            entry(mangaId = 2, url = "x", page = 1, readAt = T1),
            entry(mangaId = 1, url = "y", read = true, page = 5, readAt = T2),
        )
        val remote = listOf(
            entry(mangaId = 1, url = "y", read = false, page = 3, readAt = T1),
            entry(mangaId = 1, url = "a", page = 2, readAt = T1),
        )

        val merged = SyncMerger.merge(local, remote)

        merged.map { it.key() } shouldBe listOf(
            SyncKey(1, "a"),
            SyncKey(1, "y"),
            SyncKey(2, "x"),
        )
        // The overlapping chapter resolved by the rules: local is newer.
        merged[1] shouldBe entry(mangaId = 1, url = "y", read = true, page = 5, readAt = T2)
    }

    @Test
    fun `merging with an empty side returns the other side`() {
        val entries = listOf(entry(page = 4, readAt = T1))

        SyncMerger.merge(entries, emptyList()) shouldBe entries
        SyncMerger.merge(emptyList(), entries) shouldBe entries
        SyncMerger.merge(emptyList(), emptyList()) shouldBe emptyList()
    }

    private companion object {
        const val T1 = "2026-11-30T10:00:00Z"
        const val T2 = "2026-12-01T10:00:00Z"
    }
}
