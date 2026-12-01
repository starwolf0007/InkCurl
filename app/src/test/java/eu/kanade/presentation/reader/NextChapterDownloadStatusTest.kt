package eu.kanade.presentation.reader

import eu.kanade.tachiyomi.data.download.model.Download
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.parallel.Execution
import org.junit.jupiter.api.parallel.ExecutionMode

@Execution(ExecutionMode.CONCURRENT)
class NextChapterDownloadStatusTest {

    @Test
    fun `Downloaded on disk wins over any queue state`() {
        nextChapterDownloadStatus(isDownloaded = true, queuedState = null, progress = 0f) shouldBe
            NextChapterDownloadStatus.Downloaded
        nextChapterDownloadStatus(isDownloaded = true, queuedState = Download.State.QUEUE, progress = 0f) shouldBe
            NextChapterDownloadStatus.Downloaded
        nextChapterDownloadStatus(isDownloaded = true, queuedState = Download.State.DOWNLOADING, progress = 0.5f) shouldBe
            NextChapterDownloadStatus.Downloaded
        nextChapterDownloadStatus(isDownloaded = true, queuedState = Download.State.ERROR, progress = 0f) shouldBe
            NextChapterDownloadStatus.Downloaded
    }

    @Test
    fun `Downloading reports the progress as a whole percent`() {
        nextChapterDownloadStatus(isDownloaded = false, queuedState = Download.State.DOWNLOADING, progress = 0f) shouldBe
            NextChapterDownloadStatus.Downloading(0)
        nextChapterDownloadStatus(isDownloaded = false, queuedState = Download.State.DOWNLOADING, progress = 0.42f) shouldBe
            NextChapterDownloadStatus.Downloading(42)
        nextChapterDownloadStatus(isDownloaded = false, queuedState = Download.State.DOWNLOADING, progress = 0.999f) shouldBe
            NextChapterDownloadStatus.Downloading(99)
        nextChapterDownloadStatus(isDownloaded = false, queuedState = Download.State.DOWNLOADING, progress = 1f) shouldBe
            NextChapterDownloadStatus.Downloading(100)
    }

    @Test
    fun `Downloading clamps out of range progress`() {
        nextChapterDownloadStatus(isDownloaded = false, queuedState = Download.State.DOWNLOADING, progress = -0.5f) shouldBe
            NextChapterDownloadStatus.Downloading(0)
        nextChapterDownloadStatus(isDownloaded = false, queuedState = Download.State.DOWNLOADING, progress = 1.5f) shouldBe
            NextChapterDownloadStatus.Downloading(100)
    }

    @Test
    fun `Queued in the download queue`() {
        nextChapterDownloadStatus(isDownloaded = false, queuedState = Download.State.QUEUE, progress = 0f) shouldBe
            NextChapterDownloadStatus.Queued
    }

    @Test
    fun `Queue entry marked downloaded counts as downloaded`() {
        nextChapterDownloadStatus(isDownloaded = false, queuedState = Download.State.DOWNLOADED, progress = 1f) shouldBe
            NextChapterDownloadStatus.Downloaded
    }

    @Test
    fun `Only the not downloaded status offers the download action`() {
        NextChapterDownloadStatus.NotDownloaded.offersDownloadAction() shouldBe true
        NextChapterDownloadStatus.Downloaded.offersDownloadAction() shouldBe false
        NextChapterDownloadStatus.Downloading(42).offersDownloadAction() shouldBe false
        NextChapterDownloadStatus.Queued.offersDownloadAction() shouldBe false
    }

    @Test
    fun `Missing, not downloaded and failed downloads count as not downloaded`() {
        nextChapterDownloadStatus(isDownloaded = false, queuedState = null, progress = 0f) shouldBe
            NextChapterDownloadStatus.NotDownloaded
        nextChapterDownloadStatus(isDownloaded = false, queuedState = Download.State.NOT_DOWNLOADED, progress = 0f) shouldBe
            NextChapterDownloadStatus.NotDownloaded
        nextChapterDownloadStatus(isDownloaded = false, queuedState = Download.State.ERROR, progress = 0f) shouldBe
            NextChapterDownloadStatus.NotDownloaded
    }
}
