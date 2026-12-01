package eu.kanade.domain.keep

import dev.zacsweers.metro.Inject
import eu.kanade.tachiyomi.data.download.DownloadCache
import eu.kanade.tachiyomi.data.download.DownloadManager
import tachiyomi.domain.chapter.interactor.GetChaptersByMangaId
import tachiyomi.domain.chapter.service.getChapterSort
import tachiyomi.domain.download.service.DownloadPreferences
import tachiyomi.domain.library.service.KeepBehavior
import tachiyomi.domain.library.service.KeepPreferences
import tachiyomi.domain.manga.interactor.GetManga

/**
 * Applies the download half of a Keep choice: the one-time download that happens at the
 * moment a title is kept. Future chapters are handled by the existing auto-download
 * machinery (see FilterChaptersForDownload); this only enqueues chapters that already
 * exist and are unread and not yet downloaded.
 */
@Inject
class KeepDownloads(
    private val getManga: GetManga,
    private val getChaptersByMangaId: GetChaptersByMangaId,
    private val downloadManager: DownloadManager,
    private val downloadCache: DownloadCache,
    private val keepPreferences: KeepPreferences,
    private val downloadPreferences: DownloadPreferences,
) {

    /**
     * Records a choice made in the Keep sheet. A remembered default also writes to the
     * EXISTING auto-download preference ([DownloadPreferences.downloadNewChapters]) — the
     * sheet never creates a parallel download switch. A per-title choice is stored as an
     * override only; FilterChaptersForDownload honours it from there.
     */
    fun recordChoice(mangaId: Long, behavior: KeepBehavior, rememberDefault: Boolean) {
        if (rememberDefault) {
            keepPreferences.setDefaultBehavior(behavior)
            keepPreferences.clearOverride(mangaId)
            downloadPreferences.downloadNewChapters.set(behavior != KeepBehavior.JUST_KEEP)
        } else {
            keepPreferences.setOverride(mangaId, behavior)
        }
    }

    suspend fun downloadForBehavior(mangaId: Long, behavior: KeepBehavior) {
        if (behavior == KeepBehavior.JUST_KEEP) return

        val manga = getManga.await(mangaId) ?: return
        val unread = getChaptersByMangaId.await(mangaId, applyScanlatorFilter = true)
            .sortedWith(getChapterSort(manga, sortDescending = false))
            .filterNot { it.read }
            .filterNot { chapter ->
                downloadCache.isChapterDownloaded(
                    chapter.name,
                    chapter.scanlator,
                    chapter.url,
                    manga.remoteTitle,
                    manga.source,
                )
            }

        val toDownload = when (behavior) {
            KeepBehavior.DOWNLOAD_NEXT -> unread.take(NEXT_CHAPTERS_COUNT)
            KeepBehavior.DOWNLOAD_ALL -> unread
            KeepBehavior.JUST_KEEP -> emptyList()
        }
        if (toDownload.isNotEmpty()) {
            downloadManager.downloadChapters(manga, toDownload)
        }
    }

    companion object {
        const val NEXT_CHAPTERS_COUNT = 5
    }
}
