package eu.kanade.tachiyomi.ui.library

import eu.kanade.domain.family.FamilyModeGate
import eu.kanade.presentation.library.components.ReadingStats
import eu.kanade.presentation.library.components.ReadingStatsCalculator
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import tachiyomi.domain.chapter.interactor.GetChapter
import tachiyomi.domain.history.interactor.GetHistory
import tachiyomi.domain.manga.interactor.GetLibraryManga
import java.time.ZoneId
import java.util.Date

/**
 * Shared stats pipeline for the "Your reading, gently" card, used by both
 * Library Home (LibraryViewModel) and the Extension Track screen.
 *
 * History is Family-Mode filtered before any aggregation, and the genre map
 * is restricted to gate-visible titles while the mode is on, so a blocked
 * title contributes nothing — no cover, no title, no count, no genre.
 * All local, zero telemetry; page lookups are bounded to this week's
 * distinct chapters and the aggregation itself is windowed (90 days).
 */
fun readingStatsFlow(
    getHistory: GetHistory,
    getLibraryManga: GetLibraryManga,
    getChapter: GetChapter,
    familyModeGate: FamilyModeGate,
): Flow<ReadingStats?> {
    return combine(
        getHistory.subscribe(""),
        familyModeGate.snapshot,
    ) { history, _ -> history }
        .map { familyModeGate.filterHistory(it) }
        .map { history ->
            val libraryManga = getLibraryManga.await()
            val genresByManga = libraryManga
                .filter { !familyModeGate.isEnabled() || familyModeGate.isVisible(it.manga) }
                .associate { it.id to (it.manga.genre ?: emptyList()) }

            val zone = ZoneId.systemDefault()
            val today = Date().toInstant().atZone(zone).toLocalDate()
            val weekStart = today.minusDays((ReadingStatsCalculator.WEEK_DAYS - 1).toLong())
            val weekChapterIds = history.mapNotNullTo(mutableSetOf()) { entry ->
                val readAt = entry.readAt ?: return@mapNotNullTo null
                val date = readAt.toInstant().atZone(zone).toLocalDate()
                if (date.isBefore(weekStart) || date.isAfter(today)) {
                    null
                } else {
                    entry.chapterId
                }
            }
            val pagesByChapter = weekChapterIds.associateWith { chapterId ->
                getChapter.await(chapterId)?.lastPageRead ?: 0L
            }

            ReadingStatsCalculator.compute(
                history = history,
                genresByManga = genresByManga,
                pagesByChapter = pagesByChapter,
            )
        }
        .flowOn(Dispatchers.Default)
}
