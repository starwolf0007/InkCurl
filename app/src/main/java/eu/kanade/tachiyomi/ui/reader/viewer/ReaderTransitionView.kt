package eu.kanade.tachiyomi.ui.reader.viewer

import android.content.Context
import android.util.AttributeSet
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.AbstractComposeView
import eu.kanade.presentation.reader.ChapterTransition
import eu.kanade.presentation.reader.nextChapterDownloadStatus
import eu.kanade.presentation.theme.TachiyomiTheme
import eu.kanade.tachiyomi.data.download.DownloadManager
import eu.kanade.tachiyomi.data.download.model.Download
import eu.kanade.tachiyomi.source.Source
import eu.kanade.tachiyomi.ui.reader.model.ChapterTransition
import eu.kanade.tachiyomi.ui.reader.model.ReaderChapter
import kotlinx.coroutines.flow.StateFlow
import tachiyomi.domain.manga.model.Manga
import tachiyomi.source.local.isLocal

class ReaderTransitionView @JvmOverloads constructor(context: Context, attrs: AttributeSet? = null) :
    AbstractComposeView(context, attrs) {

    private var data: Data? by mutableStateOf(null)

    init {
        layoutParams = LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT)
    }

    fun bind(
        transition: ChapterTransition,
        downloadManager: DownloadManager,
        manga: Manga?,
        source: Source?,
        onDownloadNextChapter: ((ReaderChapter) -> Unit)? = null,
    ) {
        data = if (manga != null && source != null) {
            val goingToChapter = transition.to?.chapter.takeUnless { manga.isLocal() }
            Data(
                transition = transition,
                currChapterDownloaded = transition.from.pageLoader?.isLocal == true,
                goingToChapterDownloaded = manga.isLocal() ||
                    goingToChapter?.let {
                        downloadManager.isChapterDownloaded(
                            chapterName = it.name,
                            chapterScanlator = it.scanlator,
                            chapterUrl = it.url,
                            mangaTitle = manga.remoteTitle,
                            sourceId = manga.source,
                        )
                    } ?: false,
                isGoingToChapterOnDisk = goingToChapter?.let {
                    {
                        downloadManager.isChapterDownloadedOnDisk(
                            chapterName = it.name,
                            chapterScanlator = it.scanlator,
                            chapterUrl = it.url,
                            mangaTitle = manga.remoteTitle,
                            source = source,
                        )
                    }
                },
                queueState = downloadManager.queueState,
                goingToChapterId = transition.to?.chapter?.id,
                onDownloadNextChapter = onDownloadNextChapter,
            )
        } else {
            null
        }
    }

    @Composable
    override fun Content() {
        data?.let {
            val queue by it.queueState.collectAsState()
            val queuedDownload = queue.find { download -> download.chapter.id == it.goingToChapterId }
            val queuedStatus by produceState(queuedDownload?.status, queuedDownload) {
                queuedDownload?.let { download ->
                    download.statusFlow.collect { status -> value = status }
                }
            }
            val queuedProgress by produceState(queuedDownload?.progress ?: 0, queuedDownload) {
                queuedDownload?.let { download ->
                    download.progressFlow.collect { progress -> value = progress }
                }
            }
            var goingToChapterDownloaded by remember(it) { mutableStateOf(it.goingToChapterDownloaded) }
            // The on-disk check must not be one-shot: when a download of the going-to chapter
            // finishes, Downloader removes its DOWNLOADED entry from the queue, so the queued
            // entry disappearing (or reaching DOWNLOADED) is the signal to check the disk
            // again and latch the downloaded flag instead of flipping back to not downloaded.
            LaunchedEffect(it, queuedDownload, queuedStatus) {
                if (!goingToChapterDownloaded &&
                    (queuedDownload == null || queuedStatus == Download.State.DOWNLOADED)
                ) {
                    it.isGoingToChapterOnDisk?.let { isOnDisk ->
                        if (isOnDisk()) goingToChapterDownloaded = true
                    }
                }
            }
            val nextChapterStatus = if (it.transition is ChapterTransition.Next && it.transition.to != null) {
                nextChapterDownloadStatus(
                    isDownloaded = goingToChapterDownloaded,
                    queuedState = queuedStatus,
                    progress = queuedProgress / 100f,
                )
            } else {
                null
            }
            TachiyomiTheme {
                CompositionLocalProvider(
                    LocalTextStyle provides MaterialTheme.typography.bodySmall,
                    LocalContentColor provides MaterialTheme.colorScheme.onBackground,
                ) {
                    ChapterTransition(
                        transition = it.transition,
                        currChapterDownloaded = it.currChapterDownloaded,
                        goingToChapterDownloaded = goingToChapterDownloaded,
                        nextChapterStatus = nextChapterStatus,
                        onDownloadNextChapter = {
                            val toChapter = it.transition.to
                            if (toChapter != null) {
                                it.onDownloadNextChapter?.invoke(toChapter)
                            }
                        },
                    )
                }
            }
        }
    }

    private data class Data(
        val transition: ChapterTransition,
        val currChapterDownloaded: Boolean,
        val goingToChapterDownloaded: Boolean,
        val isGoingToChapterOnDisk: (suspend () -> Boolean)?,
        val queueState: StateFlow<List<Download>>,
        val goingToChapterId: Long?,
        val onDownloadNextChapter: ((ReaderChapter) -> Unit)?,
    )
}
