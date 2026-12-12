package eu.kanade.tachiyomi.ui.download

import eu.kanade.tachiyomi.data.download.model.Download

data class DownloadRow(
    val chapterId: Long,
    val mangaId: Long,
    val sourceId: Long,
    val sourceName: String,
    val mangaTitle: String,
    val chapterName: String,
    val chapterNumber: Double,
    val dateUpload: Long,
    val status: Download.State,
    val downloadedImages: Int,
    val totalPages: Int,
    val progressFraction: Float,
) {
    val progressPercent: Int
        get() = (progressFraction * 100f).toInt().coerceIn(0, 100)

    val progressLabel: String
        get() = if (totalPages > 0) "$downloadedImages/$totalPages" else ""

    val key: String
        get() = rowKey(sourceId, chapterId)

    companion object {
        fun rowKey(sourceId: Long, chapterId: Long): String = "row-$sourceId-$chapterId"

        fun parseRowKey(key: Any?): Pair<Long, Long>? {
            val raw = key as? String ?: return null
            if (!raw.startsWith("row-")) return null
            val parts = raw.split("-")
            if (parts.size != 3) return null
            val sourceId = parts[1].toLongOrNull() ?: return null
            val chapterId = parts[2].toLongOrNull() ?: return null
            return sourceId to chapterId
        }
    }
}

data class DownloadGroup(
    val sourceId: Long,
    val sourceName: String,
    val items: List<DownloadRow>,
) {
    val headerKey: String
        get() = "header-$sourceId"
}

data class SourceRaceEntry(
    val sourceId: Long,
    val sourceName: String,
    val rank: Int,
    val activeMangaTitle: String?,
    val activeChapterName: String?,
    val activeProgressFraction: Float,
    val activeProgressPercent: Int,
    val activeDownloadedImages: Int,
    val activeTotalPages: Int,
    val completedCount: Int,
    val remainingCount: Int,
    val isDownloading: Boolean,
    val isLeader: Boolean,
) {
    val key: String
        get() = "race-$sourceId"
}

data class DownloadQueueUiState(
    val groups: List<DownloadGroup> = emptyList(),
    val totalCount: Int = 0,
    val raceEntries: List<SourceRaceEntry> = emptyList(),
    val isMultiSourceRaceEligible: Boolean = false,
    val isRaceViewEnabled: Boolean = true,
) {
    val showRaceView: Boolean
        get() = isMultiSourceRaceEligible && isRaceViewEnabled
}

internal object DownloadQueueOperations {

    fun groupRows(rows: List<DownloadRow>): List<DownloadGroup> {
        if (rows.isEmpty()) return emptyList()
        val grouped = LinkedHashMap<Long, MutableList<DownloadRow>>()
        for (row in rows) {
            grouped.getOrPut(row.sourceId) { mutableListOf() }.add(row)
        }
        return grouped.map { (sourceId, items) ->
            DownloadGroup(
                sourceId = sourceId,
                sourceName = items.first().sourceName,
                items = items,
            )
        }
    }

    fun moveRowToTop(groups: List<DownloadGroup>, chapterId: Long): List<Long> {
        return groups.flatMap { group ->
            val targetIndex = group.items.indexOfFirst { it.chapterId == chapterId }
            if (targetIndex <= 0) {
                group.items.map { it.chapterId }
            } else {
                val reordered = group.items.toMutableList()
                val item = reordered.removeAt(targetIndex)
                reordered.add(0, item)
                reordered.map { it.chapterId }
            }
        }
    }

    fun moveRowToBottom(groups: List<DownloadGroup>, chapterId: Long): List<Long> {
        return groups.flatMap { group ->
            val targetIndex = group.items.indexOfFirst { it.chapterId == chapterId }
            if (targetIndex == -1 || targetIndex == group.items.lastIndex) {
                group.items.map { it.chapterId }
            } else {
                val reordered = group.items.toMutableList()
                val item = reordered.removeAt(targetIndex)
                reordered.add(item)
                reordered.map { it.chapterId }
            }
        }
    }

    fun moveSeriesToTop(groups: List<DownloadGroup>, mangaId: Long): List<Long> {
        val allRows = groups.flatMap { it.items }
        val (selected, others) = allRows.partition { it.mangaId == mangaId }
        return (selected + others).map { it.chapterId }
    }

    fun moveSeriesToBottom(groups: List<DownloadGroup>, mangaId: Long): List<Long> {
        val allRows = groups.flatMap { it.items }
        val (selected, others) = allRows.partition { it.mangaId == mangaId }
        return (others + selected).map { it.chapterId }
    }

    fun reorderWithinGroup(
        groups: List<DownloadGroup>,
        sourceId: Long,
        fromIndex: Int,
        toIndex: Int,
    ): List<Long> {
        return groups.flatMap { group ->
            if (group.sourceId != sourceId ||
                fromIndex !in group.items.indices ||
                toIndex !in group.items.indices ||
                fromIndex == toIndex
            ) {
                group.items.map { it.chapterId }
            } else {
                val reordered = group.items.toMutableList()
                val moved = reordered.removeAt(fromIndex)
                reordered.add(toIndex, moved)
                reordered.map { it.chapterId }
            }
        }
    }

    fun <R : Comparable<R>> sortWithinGroups(
        groups: List<DownloadGroup>,
        reverse: Boolean = false,
        selector: (DownloadRow) -> R,
    ): List<Long> {
        return groups.flatMap { group ->
            val sorted = group.items.sortedBy(selector)
            (if (reverse) sorted.reversed() else sorted).map { it.chapterId }
        }
    }

    fun chapterIdsForSeries(groups: List<DownloadGroup>, mangaId: Long): List<Long> {
        return groups.flatMap { it.items }
            .filter { it.mangaId == mangaId }
            .map { it.chapterId }
    }

    fun buildRaceEntries(
        groups: List<DownloadGroup>,
        completedBySource: Map<Long, Int>,
        sourceNamesById: Map<Long, String>,
        isDownloaderRunning: Boolean,
    ): List<SourceRaceEntry> {
        val anyDownloading = groups.any { group ->
            group.items.any { it.status == Download.State.DOWNLOADING }
        }
        if (!isDownloaderRunning && !anyDownloading) {
            return emptyList()
        }

        val groupBySourceId = groups.associateBy { it.sourceId }
        val groupOrder = groups.mapIndexed { idx, group -> group.sourceId to idx }.toMap()
        val competingSourceIds = LinkedHashSet<Long>().apply {
            groups.forEach { add(it.sourceId) }
            completedBySource.entries
                .filter { it.value > 0 }
                .forEach { add(it.key) }
        }

        if (competingSourceIds.size < 2) {
            return emptyList()
        }

        data class Candidate(
            val sourceId: Long,
            val sourceName: String,
            val activeRow: DownloadRow?,
            val completedCount: Int,
            val remainingCount: Int,
            val isDownloading: Boolean,
            val progressFraction: Float,
            val downloadedImages: Int,
            val totalPages: Int,
            val tieBreaker: Int,
        )

        val candidates = competingSourceIds.map { sourceId ->
            val group = groupBySourceId[sourceId]
            val items = group?.items.orEmpty()
            val activeRow = items.firstOrNull { it.status == Download.State.DOWNLOADING }
                ?: items.firstOrNull()
            val isDownloading = activeRow?.status == Download.State.DOWNLOADING
            val completed = completedBySource[sourceId] ?: 0
            val progressFraction = when {
                activeRow != null -> activeRow.progressFraction.coerceIn(0f, 1f)
                completed > 0 -> 1f
                else -> 0f
            }
            Candidate(
                sourceId = sourceId,
                sourceName = group?.sourceName ?: sourceNamesById[sourceId].orEmpty(),
                activeRow = activeRow,
                completedCount = completed,
                remainingCount = items.size,
                isDownloading = isDownloading,
                progressFraction = progressFraction,
                downloadedImages = activeRow?.downloadedImages ?: 0,
                totalPages = activeRow?.totalPages ?: 0,
                tieBreaker = groupOrder[sourceId] ?: Int.MAX_VALUE,
            )
        }

        val ranked = candidates.sortedWith(
            compareByDescending<Candidate> { it.completedCount }
                .thenByDescending { it.progressFraction }
                .thenByDescending { if (it.isDownloading) 1 else 0 }
                .thenByDescending { it.downloadedImages }
                .thenBy { it.tieBreaker }
                .thenBy { it.sourceId },
        )

        return ranked.mapIndexed { index, candidate ->
            val hasMomentum = candidate.completedCount > 0 ||
                candidate.progressFraction > 0f ||
                candidate.isDownloading
            SourceRaceEntry(
                sourceId = candidate.sourceId,
                sourceName = candidate.sourceName,
                rank = index + 1,
                activeMangaTitle = candidate.activeRow?.mangaTitle,
                activeChapterName = candidate.activeRow?.chapterName,
                activeProgressFraction = candidate.progressFraction,
                activeProgressPercent = (candidate.progressFraction * 100f).toInt().coerceIn(0, 100),
                activeDownloadedImages = candidate.downloadedImages,
                activeTotalPages = candidate.totalPages,
                completedCount = candidate.completedCount,
                remainingCount = candidate.remainingCount,
                isDownloading = candidate.isDownloading,
                isLeader = index == 0 && hasMomentum,
            )
        }
    }
}
