package eu.kanade.tachiyomi.ui.download

import eu.kanade.tachiyomi.data.download.model.Download
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.parallel.Execution
import org.junit.jupiter.api.parallel.ExecutionMode

@Execution(ExecutionMode.CONCURRENT)
class DownloadQueueViewModelTest {

    private fun row(
        chapterId: Long,
        mangaId: Long = 100L,
        sourceId: Long = 1L,
        sourceName: String = "Source $sourceId",
        mangaTitle: String = "Series $mangaId",
        chapterName: String = "Ch. $chapterId",
        chapterNumber: Double = chapterId.toDouble(),
        dateUpload: Long = chapterId * 1_000L,
        status: Download.State = Download.State.QUEUE,
        downloadedImages: Int = 0,
        totalPages: Int = 10,
        progressFraction: Float = 0f,
    ): DownloadRow = DownloadRow(
        chapterId = chapterId,
        mangaId = mangaId,
        sourceId = sourceId,
        sourceName = sourceName,
        mangaTitle = mangaTitle,
        chapterName = chapterName,
        chapterNumber = chapterNumber,
        dateUpload = dateUpload,
        status = status,
        downloadedImages = downloadedImages,
        totalPages = totalPages,
        progressFraction = progressFraction,
    )

    @Test
    fun `groupRows groups by source while preserving appearance order`() {
        val groups = DownloadQueueOperations.groupRows(
            listOf(
                row(chapterId = 1L, sourceId = 10L, sourceName = "Alpha"),
                row(chapterId = 2L, sourceId = 20L, sourceName = "Beta"),
                row(chapterId = 3L, sourceId = 10L, sourceName = "Alpha"),
            ),
        )

        groups.map { it.sourceId } shouldContainExactly listOf(10L, 20L)
        groups[0].items.map { it.chapterId } shouldContainExactly listOf(1L, 3L)
        groups[1].items.map { it.chapterId } shouldContainExactly listOf(2L)
    }

    @Test
    fun `moveRowToTop and moveRowToBottom only reorder within the target source group`() {
        val groups = DownloadQueueOperations.groupRows(
            listOf(
                row(chapterId = 1L, sourceId = 10L),
                row(chapterId = 2L, sourceId = 10L),
                row(chapterId = 3L, sourceId = 10L),
                row(chapterId = 4L, sourceId = 20L),
                row(chapterId = 5L, sourceId = 20L),
            ),
        )

        DownloadQueueOperations.moveRowToTop(groups, chapterId = 3L) shouldContainExactly
            listOf(3L, 1L, 2L, 4L, 5L)

        DownloadQueueOperations.moveRowToBottom(groups, chapterId = 1L) shouldContainExactly
            listOf(2L, 3L, 1L, 4L, 5L)
    }

    @Test
    fun `moveSeriesToTop and moveSeriesToBottom partition all chapters for the series`() {
        val groups = DownloadQueueOperations.groupRows(
            listOf(
                row(chapterId = 1L, mangaId = 100L, sourceId = 10L),
                row(chapterId = 2L, mangaId = 200L, sourceId = 10L),
                row(chapterId = 3L, mangaId = 100L, sourceId = 10L),
                row(chapterId = 4L, mangaId = 200L, sourceId = 20L),
            ),
        )

        DownloadQueueOperations.moveSeriesToTop(groups, mangaId = 200L) shouldContainExactly
            listOf(2L, 4L, 1L, 3L)

        DownloadQueueOperations.moveSeriesToBottom(groups, mangaId = 100L) shouldContainExactly
            listOf(2L, 4L, 1L, 3L)
    }

    @Test
    fun `reorderWithinGroup moves an item inside its source group without affecting other groups`() {
        val groups = DownloadQueueOperations.groupRows(
            listOf(
                row(chapterId = 1L, sourceId = 10L),
                row(chapterId = 2L, sourceId = 10L),
                row(chapterId = 3L, sourceId = 10L),
                row(chapterId = 4L, sourceId = 20L),
            ),
        )

        DownloadQueueOperations.reorderWithinGroup(
            groups = groups,
            sourceId = 10L,
            fromIndex = 2,
            toIndex = 0,
        ) shouldContainExactly listOf(3L, 1L, 2L, 4L)
    }

    @Test
    fun `sortWithinGroups sorts by upload date and chapter number in both directions per source`() {
        val groups = DownloadQueueOperations.groupRows(
            listOf(
                row(chapterId = 1L, sourceId = 10L, chapterNumber = 3.0, dateUpload = 100L),
                row(chapterId = 2L, sourceId = 10L, chapterNumber = 1.0, dateUpload = 300L),
                row(chapterId = 3L, sourceId = 10L, chapterNumber = 2.0, dateUpload = 200L),
                row(chapterId = 4L, sourceId = 20L, chapterNumber = 10.0, dateUpload = 50L),
                row(chapterId = 5L, sourceId = 20L, chapterNumber = 5.0, dateUpload = 500L),
            ),
        )

        DownloadQueueOperations.sortWithinGroups(groups, reverse = true) { it.dateUpload } shouldContainExactly
            listOf(2L, 3L, 1L, 5L, 4L)

        DownloadQueueOperations.sortWithinGroups(groups, reverse = false) { it.dateUpload } shouldContainExactly
            listOf(1L, 3L, 2L, 4L, 5L)

        DownloadQueueOperations.sortWithinGroups(groups, reverse = false) { it.chapterNumber } shouldContainExactly
            listOf(2L, 3L, 1L, 5L, 4L)

        DownloadQueueOperations.sortWithinGroups(groups, reverse = true) { it.chapterNumber } shouldContainExactly
            listOf(1L, 3L, 2L, 4L, 5L)
    }

    @Test
    fun `chapterIdsForSeries returns only chapters belonging to the target manga`() {
        val groups = DownloadQueueOperations.groupRows(
            listOf(
                row(chapterId = 1L, mangaId = 100L, sourceId = 10L),
                row(chapterId = 2L, mangaId = 200L, sourceId = 10L),
                row(chapterId = 3L, mangaId = 100L, sourceId = 20L),
            ),
        )

        DownloadQueueOperations.chapterIdsForSeries(groups, mangaId = 100L) shouldContainExactly
            listOf(1L, 3L)
    }

    @Test
    fun `race view ranks faster source ahead and promotes completed chapters to first place`() {
        val groups = DownloadQueueOperations.groupRows(
            listOf(
                row(
                    chapterId = 1L,
                    sourceId = 10L,
                    sourceName = "SlowSource",
                    status = Download.State.DOWNLOADING,
                    downloadedImages = 2,
                    totalPages = 10,
                    progressFraction = 0.20f,
                ),
                row(
                    chapterId = 2L,
                    sourceId = 20L,
                    sourceName = "FastSource",
                    status = Download.State.DOWNLOADING,
                    downloadedImages = 7,
                    totalPages = 10,
                    progressFraction = 0.75f,
                ),
                row(
                    chapterId = 3L,
                    sourceId = 30L,
                    sourceName = "FinisherSource",
                    status = Download.State.DOWNLOADING,
                    downloadedImages = 1,
                    totalPages = 10,
                    progressFraction = 0.10f,
                ),
            ),
        )

        val entries = DownloadQueueOperations.buildRaceEntries(
            groups = groups,
            completedBySource = mapOf(30L to 1),
            sourceNamesById = mapOf(10L to "SlowSource", 20L to "FastSource", 30L to "FinisherSource"),
            isDownloaderRunning = true,
        )

        entries.map { it.sourceId } shouldContainExactly listOf(30L, 20L, 10L)
        entries[0].rank shouldBe 1
        entries[0].isLeader shouldBe true
        entries[0].completedCount shouldBe 1
        entries[1].rank shouldBe 2
        entries[1].isLeader shouldBe false
        entries[1].activeProgressPercent shouldBe 75
        entries[2].rank shouldBe 3
    }

    @Test
    fun `race view stays inactive when paused or when only one source is queued`() {
        val multiSourcePaused = DownloadQueueOperations.groupRows(
            listOf(
                row(chapterId = 1L, sourceId = 10L, status = Download.State.QUEUE),
                row(chapterId = 2L, sourceId = 20L, status = Download.State.QUEUE),
            ),
        )
        DownloadQueueOperations.buildRaceEntries(
            groups = multiSourcePaused,
            completedBySource = emptyMap(),
            sourceNamesById = emptyMap(),
            isDownloaderRunning = false,
        ).shouldBeEmpty()

        val singleSourceRunning = DownloadQueueOperations.groupRows(
            listOf(
                row(chapterId = 1L, sourceId = 10L, status = Download.State.DOWNLOADING, progressFraction = 0.5f),
                row(chapterId = 2L, sourceId = 10L, status = Download.State.QUEUE),
            ),
        )
        DownloadQueueOperations.buildRaceEntries(
            groups = singleSourceRunning,
            completedBySource = emptyMap(),
            sourceNamesById = emptyMap(),
            isDownloaderRunning = true,
        ).shouldBeEmpty()
    }

    @Test
    fun `rowKey round-trips sourceId and chapterId cleanly`() {
        val key = DownloadRow.rowKey(sourceId = 42L, chapterId = 9001L)
        DownloadRow.parseRowKey(key) shouldBe (42L to 9001L)
        DownloadRow.parseRowKey("header-42") shouldBe null
        DownloadRow.parseRowKey("race-42") shouldBe null
    }
}
