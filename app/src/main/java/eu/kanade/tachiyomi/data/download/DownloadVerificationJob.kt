package eu.kanade.tachiyomi.data.download

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkerParameters
import dev.zacsweers.metro.Inject
import eu.kanade.tachiyomi.util.system.workManager
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import logcat.LogPriority
import mihon.app.di.AppGraph
import mihon.core.metro.metroGraph
import tachiyomi.core.common.util.system.logcat
import tachiyomi.domain.chapter.interactor.GetChaptersByMangaId
import tachiyomi.domain.manga.interactor.GetLibraryManga
import tachiyomi.domain.source.service.SourceManager
import java.util.concurrent.TimeUnit
import kotlin.time.Clock

/**
 * Smart Downloads (item 6): the deeper verification sweep. Runs about once a day,
 * only while the device is idle and charging, and re-checks every downloaded
 * chapter in the library where it sits: it still opens, its page count still
 * matches the count recorded when it was downloaded, and no page is empty.
 *
 * Results land in [DownloadHealthStore]; the only place they surface is the one
 * plain line on the series page. A chapter that predates health records gets its
 * observed count recorded as the baseline the first time it verifies clean.
 */
class DownloadVerificationJob(
    private val context: Context,
    workerParams: WorkerParameters,
) : CoroutineWorker(context, workerParams) {

    private val graph: AppGraph = context.metroGraph()

    @Inject private lateinit var downloadManager: DownloadManager

    @Inject private lateinit var provider: DownloadProvider

    @Inject private lateinit var verifier: DownloadVerifier

    @Inject private lateinit var healthStore: DownloadHealthStore

    @Inject private lateinit var getLibraryManga: GetLibraryManga

    @Inject private lateinit var getChaptersByMangaId: GetChaptersByMangaId

    @Inject private lateinit var sourceManager: SourceManager

    override suspend fun doWork(): Result {
        graph.inject(this)
        return withContext(Dispatchers.IO) {
            try {
                sweep()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // A partial sweep still counts; whatever was checked stays recorded
                // and the next run picks up the rest. Never retry in a loop.
                logcat(LogPriority.ERROR, e) { "Download verification sweep failed" }
            }
            Result.success()
        }
    }

    private suspend fun sweep() {
        for (libraryManga in getLibraryManga.await()) {
            val manga = libraryManga.manga
            val source = sourceManager.getOrStub(manga.source)
            val downloadedChapterIds = mutableSetOf<Long>()

            for (chapter in getChaptersByMangaId.await(manga.id)) {
                val isDownloaded = downloadManager.isChapterDownloaded(
                    chapter.name,
                    chapter.scanlator,
                    chapter.url,
                    manga.remoteTitle,
                    manga.source,
                )
                if (!isDownloaded) continue
                downloadedChapterIds += chapter.id

                val chapterFile = provider.findChapterDir(
                    chapter.name,
                    chapter.scanlator,
                    chapter.url,
                    manga.remoteTitle,
                    source,
                ) ?: continue

                val previous = healthStore.recordFor(chapter.id)
                val result = verifier.verify(chapterFile, previous?.expectedPages)
                healthStore.record(
                    DownloadHealthRecord(
                        mangaId = manga.id,
                        chapterId = chapter.id,
                        // Keep the baseline from download time. For older downloads,
                        // the first clean sweep becomes the baseline.
                        expectedPages = previous?.expectedPages
                            ?: result.pageCount?.takeUnless { result.broken },
                        broken = result.broken,
                        checkedAtMillis = Clock.System.now().toEpochMilliseconds(),
                    ),
                )
            }

            // Records for chapters this manga no longer has downloaded are stale:
            // the files are gone, and a future download gets checked when it finishes.
            val staleIds = healthStore.recordsForManga(manga.id)
                .map { it.chapterId }
                .filter { it !in downloadedChapterIds }
            healthStore.clear(staleIds)
        }
    }

    companion object {
        private const val TAG = "DownloadVerification"
        private const val WORK_NAME = "DownloadVerification-daily"

        fun setupTask(context: Context) {
            val constraints = Constraints.Builder()
                .setRequiresCharging(true)
                .setRequiresDeviceIdle(true)
                .build()
            val request = PeriodicWorkRequestBuilder<DownloadVerificationJob>(1, TimeUnit.DAYS)
                .addTag(TAG)
                .setConstraints(constraints)
                .build()
            context.workManager.enqueueUniquePeriodicWork(
                WORK_NAME,
                ExistingPeriodicWorkPolicy.KEEP,
                request,
            )
        }
    }
}
