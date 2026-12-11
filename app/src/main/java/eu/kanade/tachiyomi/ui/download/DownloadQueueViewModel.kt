package eu.kanade.tachiyomi.ui.download

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.ContributesIntoMap
import dev.zacsweers.metro.Inject
import dev.zacsweers.metrox.viewmodel.ViewModelKey
import eu.kanade.tachiyomi.data.download.DownloadManager
import eu.kanade.tachiyomi.data.download.model.Download
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds

@OptIn(FlowPreview::class)
@Inject
@ViewModelKey
@ContributesIntoMap(AppScope::class)
class DownloadQueueViewModel(
    private val downloadManager: DownloadManager,
) : ViewModel() {

    private data class ProgressSnapshot(
        val status: Download.State,
        val downloadedImages: Int,
        val totalPages: Int,
        val progressFraction: Float,
    )

    private val progressSnapshots = MutableStateFlow<Map<Long, ProgressSnapshot>>(emptyMap())
    private val completedBySource = MutableStateFlow<Map<Long, Int>>(emptyMap())
    private val sourceNamesById = MutableStateFlow<Map<Long, String>>(emptyMap())
    private val raceViewEnabled = MutableStateFlow(true)
    private val progressTick = MutableStateFlow(0L)

    val isDownloaderRunning: StateFlow<Boolean> = downloadManager.isDownloaderRunning
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5.seconds), false)

    val uiState: StateFlow<DownloadQueueUiState> = combine(
        downloadManager.queueState,
        progressSnapshots,
        completedBySource,
        isDownloaderRunning,
        raceViewEnabled,
    ) { downloads, snapshots, completed, running, raceEnabled ->
        val rows = downloads.map { download ->
            val snapshot = snapshots[download.chapter.id] ?: download.toSnapshot()
            DownloadRow(
                chapterId = download.chapter.id,
                mangaId = download.manga.id,
                sourceId = download.source.id,
                sourceName = download.source.name,
                mangaTitle = download.manga.title,
                chapterName = download.chapter.name,
                chapterNumber = download.chapter.chapterNumber,
                dateUpload = download.chapter.dateUpload,
                status = snapshot.status,
                downloadedImages = snapshot.downloadedImages,
                totalPages = snapshot.totalPages,
                progressFraction = snapshot.progressFraction,
            )
        }

        val groups = DownloadQueueOperations.groupRows(rows)
        val raceEntries = DownloadQueueOperations.buildRaceEntries(
            groups = groups,
            completedBySource = completed,
            sourceNamesById = sourceNamesById.value,
            isDownloaderRunning = running,
        )

        DownloadQueueUiState(
            groups = groups,
            totalCount = rows.size,
            raceEntries = raceEntries,
            isMultiSourceRaceEligible = raceEntries.size >= 2,
            isRaceViewEnabled = raceEnabled,
        )
    }
        .flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5.seconds), DownloadQueueUiState())

    init {
        observeQueueLifecycle()
        observeLiveProgress()
    }

    private fun observeQueueLifecycle() {
        viewModelScope.launch {
            downloadManager.queueState.collect { downloads ->
                if (downloads.isEmpty()) {
                    progressSnapshots.value = emptyMap()
                    completedBySource.value = emptyMap()
                } else {
                    val activeIds = downloads.mapTo(HashSet()) { it.chapter.id }
                    progressSnapshots.update { current ->
                        current.filterKeys { it in activeIds }
                    }
                    sourceNamesById.update { current ->
                        current + downloads.associate { it.source.id to it.source.name }
                    }
                }
            }
        }
    }

    private fun observeLiveProgress() {
        val pendingUpdates = mutableMapOf<Long, ProgressSnapshot>()

        viewModelScope.launch {
            merge(
                downloadManager.statusFlow(),
                downloadManager.progressFlow(),
            ).collect { download ->
                sourceNamesById.update { it + (download.source.id to download.source.name) }
                if (download.status == Download.State.DOWNLOADED) {
                    completedBySource.update { current ->
                        val nextCount = (current[download.source.id] ?: 0) + 1
                        current + (download.source.id to nextCount)
                    }
                }
                synchronized(pendingUpdates) {
                    pendingUpdates[download.chapter.id] = download.toSnapshot()
                }
                progressTick.update { it + 1L }
            }
        }

        // Preserve 50ms debounce to prevent Compose recomposition thrash on 6 GB TCL devices.
        viewModelScope.launch {
            progressTick
                .debounce(50.milliseconds)
                .collect {
                    val flushed = synchronized(pendingUpdates) {
                        if (pendingUpdates.isEmpty()) return@synchronized emptyMap()
                        val copy = HashMap(pendingUpdates)
                        pendingUpdates.clear()
                        copy
                    }
                    if (flushed.isNotEmpty()) {
                        progressSnapshots.update { current -> current + flushed }
                    }
                }
        }
    }

    fun toggleRaceView(enabled: Boolean) {
        raceViewEnabled.value = enabled
    }

    fun startDownloads() {
        downloadManager.startDownloads()
    }

    fun pauseDownloads() {
        viewModelScope.launch { downloadManager.pauseDownloads() }
    }

    fun clearQueue() {
        completedBySource.value = emptyMap()
        viewModelScope.launch { downloadManager.clearQueue() }
    }

    fun moveToTop(chapterId: Long) {
        val newOrder = DownloadQueueOperations.moveRowToTop(uiState.value.groups, chapterId)
        reorderByChapterIds(newOrder)
    }

    fun moveToBottom(chapterId: Long) {
        val newOrder = DownloadQueueOperations.moveRowToBottom(uiState.value.groups, chapterId)
        reorderByChapterIds(newOrder)
    }

    fun moveSeriesToTop(mangaId: Long) {
        val newOrder = DownloadQueueOperations.moveSeriesToTop(uiState.value.groups, mangaId)
        reorderByChapterIds(newOrder)
    }

    fun moveSeriesToBottom(mangaId: Long) {
        val newOrder = DownloadQueueOperations.moveSeriesToBottom(uiState.value.groups, mangaId)
        reorderByChapterIds(newOrder)
    }

    fun reorderGroup(sourceId: Long, fromIndex: Int, toIndex: Int) {
        val newOrder = DownloadQueueOperations.reorderWithinGroup(
            groups = uiState.value.groups,
            sourceId = sourceId,
            fromIndex = fromIndex,
            toIndex = toIndex,
        )
        reorderByChapterIds(newOrder)
    }

    fun commitGroupOrder(groups: List<DownloadGroup>) {
        val newOrder = groups.flatMap { group -> group.items.map { it.chapterId } }
        reorderByChapterIds(newOrder)
    }

    fun <R : Comparable<R>> reorderQueue(selector: (DownloadRow) -> R, reverse: Boolean = false) {
        val newOrder = DownloadQueueOperations.sortWithinGroups(
            groups = uiState.value.groups,
            reverse = reverse,
            selector = selector,
        )
        reorderByChapterIds(newOrder)
    }

    fun cancel(chapterId: Long) {
        val target = downloadManager.queueState.value.firstOrNull { it.chapter.id == chapterId } ?: return
        viewModelScope.launch { downloadManager.cancelQueuedDownloads(listOf(target)) }
    }

    fun cancelSeries(mangaId: Long) {
        val targets = downloadManager.queueState.value.filter { it.manga.id == mangaId }
        if (targets.isNotEmpty()) {
            viewModelScope.launch { downloadManager.cancelQueuedDownloads(targets) }
        }
    }

    private fun reorderByChapterIds(chapterIds: List<Long>) {
        val byId = downloadManager.queueState.value.associateBy { it.chapter.id }
        val orderedDownloads = chapterIds.mapNotNull { byId[it] }
        if (orderedDownloads.isNotEmpty()) {
            viewModelScope.launch { downloadManager.reorderQueue(orderedDownloads) }
        }
    }

    private fun Download.toSnapshot(): ProgressSnapshot {
        val pageCount = pages?.size ?: 0
        val fraction = if (pageCount > 0) {
            (totalProgress.toFloat() / (pageCount * 100f)).coerceIn(0f, 1f)
        } else {
            0f
        }
        return ProgressSnapshot(
            status = status,
            downloadedImages = downloadedImages,
            totalPages = pageCount,
            progressFraction = fraction,
        )
    }
}
