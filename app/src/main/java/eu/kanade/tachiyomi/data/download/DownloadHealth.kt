package eu.kanade.tachiyomi.data.download

import eu.kanade.tachiyomi.util.storage.DiskUtil
import kotlinx.serialization.Serializable
import tachiyomi.core.metadata.comicinfo.COMIC_INFO_FILE

/**
 * Smart Downloads (item 6): the recorded health of one downloaded chapter.
 *
 * Written when a download finishes (cheap check) and refreshed by the idle/charging
 * verification sweep. The series page reads these records to show its one plain
 * "a download is broken" line; nothing else consumes them.
 */
@Serializable
data class DownloadHealthRecord(
    val mangaId: Long,
    val chapterId: Long,
    /** Page count seen when the chapter was downloaded; null for downloads that predate health checks. */
    val expectedPages: Int?,
    val broken: Boolean,
    val checkedAtMillis: Long,
)

/** One way a downloaded chapter can fail verification. A chapter is broken if it has any problem. */
enum class DownloadHealthProblem {
    CANNOT_OPEN,
    NO_PAGES,
    PAGE_COUNT_MISMATCH,
    ZERO_BYTE_PAGE,
    FIRST_PAGE_UNDECODABLE,
    LAST_PAGE_UNDECODABLE,
}

/**
 * Whether a file inside a downloaded chapter counts as a page, mirroring the rule the
 * downloader itself uses to judge a finished download: ComicInfo and .nomedia are not
 * pages, partial .tmp files are not pages, and of a split tall page only the first
 * part (__001) counts.
 */
fun countsAsDownloadedPage(fileName: String): Boolean = when {
    fileName == COMIC_INFO_FILE -> false
    fileName == DiskUtil.NOMEDIA_FILE -> false
    fileName.endsWith(".tmp") -> false
    fileName.contains("__") && !fileName.endsWith("__001.jpg") -> false
    else -> true
}

/** How many of [fileNames] count as downloaded pages. See [countsAsDownloadedPage]. */
fun countDownloadedPages(fileNames: List<String>): Int = fileNames.count(::countsAsDownloadedPage)

/**
 * Judges one downloaded chapter from the facts the verifier collected.
 *
 * @param canOpen whether the chapter directory could be listed or the archive opened at all.
 * @param pageSizes sizes in bytes of the counted pages, in reading order.
 * @param firstPageDecodable whether the first page actually decoded; null when it could not be checked.
 * @param lastPageDecodable same for the last page.
 * @param expectedPages the page count recorded when the chapter was downloaded, or null when unknown
 * (older downloads), in which case the count cannot mismatch.
 */
fun assessDownloadHealth(
    canOpen: Boolean,
    pageSizes: List<Long>,
    firstPageDecodable: Boolean?,
    lastPageDecodable: Boolean?,
    expectedPages: Int?,
): Set<DownloadHealthProblem> {
    if (!canOpen) {
        return setOf(DownloadHealthProblem.CANNOT_OPEN)
    }
    if (pageSizes.isEmpty()) {
        return setOf(DownloadHealthProblem.NO_PAGES)
    }
    val problems = mutableSetOf<DownloadHealthProblem>()
    if (expectedPages != null && pageSizes.size != expectedPages) {
        problems += DownloadHealthProblem.PAGE_COUNT_MISMATCH
    }
    if (pageSizes.any { it <= 0L }) {
        problems += DownloadHealthProblem.ZERO_BYTE_PAGE
    }
    if (firstPageDecodable == false) {
        problems += DownloadHealthProblem.FIRST_PAGE_UNDECODABLE
    }
    if (lastPageDecodable == false) {
        problems += DownloadHealthProblem.LAST_PAGE_UNDECODABLE
    }
    return problems
}
