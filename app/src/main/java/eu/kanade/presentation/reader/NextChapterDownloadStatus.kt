package eu.kanade.presentation.reader

import eu.kanade.tachiyomi.data.download.model.Download

/**
 * Plain download status of the chapter a transition page is going to, so the end of a
 * chapter can say whether the next one is ready instead of swiping into a spinner.
 */
sealed interface NextChapterDownloadStatus {
    data object Downloaded : NextChapterDownloadStatus

    data class Downloading(val progressPercent: Int) : NextChapterDownloadStatus

    data object Queued : NextChapterDownloadStatus

    data object NotDownloaded : NextChapterDownloadStatus
}

/**
 * Whether a transition page offers its stay-and-download action for this status: only a
 * chapter that is not downloaded (including one whose download failed, which the mapper
 * folds into [NextChapterDownloadStatus.NotDownloaded]) can be downloaded from here.
 * Shared by every transition surface so they offer the action under the same condition.
 */
fun NextChapterDownloadStatus.offersDownloadAction(): Boolean =
    this is NextChapterDownloadStatus.NotDownloaded

/**
 * Derives the [NextChapterDownloadStatus] from the on-disk/cache [isDownloaded] flag and the
 * chapter's entry in the download queue, if any.
 *
 * [progress] is a fraction in the 0..1 range (clamped before use). A queued download that
 * failed ([Download.State.ERROR]) counts as [NextChapterDownloadStatus.NotDownloaded] so the
 * UI can offer the download again as a retry.
 */
fun nextChapterDownloadStatus(
    isDownloaded: Boolean,
    queuedState: Download.State?,
    progress: Float,
): NextChapterDownloadStatus {
    if (isDownloaded) return NextChapterDownloadStatus.Downloaded
    return when (queuedState) {
        Download.State.DOWNLOADING -> NextChapterDownloadStatus.Downloading(
            progressPercent = (progress * 100).toInt().coerceIn(0, 100),
        )
        Download.State.QUEUE -> NextChapterDownloadStatus.Queued
        Download.State.DOWNLOADED -> NextChapterDownloadStatus.Downloaded
        Download.State.ERROR,
        Download.State.NOT_DOWNLOADED,
        null,
        -> NextChapterDownloadStatus.NotDownloaded
    }
}
