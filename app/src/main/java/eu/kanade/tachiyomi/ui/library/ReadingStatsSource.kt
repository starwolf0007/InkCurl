package eu.kanade.tachiyomi.ui.library

import eu.kanade.domain.family.FamilyModeGate
import eu.kanade.presentation.library.components.ReadingStats
import eu.kanade.presentation.library.components.ReadingStatsCalculator
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.transformLatest
import logcat.LogPriority
import logcat.asLog
import logcat.logcat
import tachiyomi.domain.chapter.interactor.GetChapter
import tachiyomi.domain.history.interactor.GetHistory
import tachiyomi.domain.history.model.HistoryWithRelations
import tachiyomi.domain.library.model.LibraryManga
import tachiyomi.domain.manga.interactor.GetLibraryManga
import java.time.Duration
import java.time.ZoneId
import java.time.ZonedDateTime
import java.util.Date

/**
 * Shared stats pipeline for the "Your reading, gently" card, used by both
 * Library Home (LibraryViewModel) and the Extension Track screen.
 *
 * Aggregation runs over per-chapter history rows ([GetHistory.subscribeAll]),
 * not the latest-chapter-per-title query Continue Reading uses — reading two
 * chapters of one title counts both chapters, both sittings, and both
 * chapters' pages. (The history table keeps one row per chapter, overwritten
 * on reread, so separate reread sessions of one chapter stay invisible.)
 *
 * History is Family-Mode filtered before any aggregation, and the genre map
 * is restricted to gate-visible titles while the mode is on, so a blocked
 * title contributes nothing — no cover, no title, no count, no genre.
 * A Family Mode policy change invalidates results computed under the old
 * policy immediately: the in-flight computation is cancelled, the card is
 * withheld (null) until stats for the current policy land, and a result
 * whose policy was superseded mid-computation is dropped.
 *
 * Enrichment failures are contained here: the library metadata comes from
 * [GetLibraryManga.subscribe] (which retries/catches internally), per-chapter
 * lookups fall back to zero, and any remaining failure withholds the card
 * instead of terminating the producer or escaping into Library state.
 * All local, zero telemetry; page lookups are bounded to this week's
 * distinct chapters and the aggregation itself is windowed (90 days).
 */
fun readingStatsFlow(
    getHistory: GetHistory,
    getLibraryManga: GetLibraryManga,
    getChapter: GetChapter,
    familyModeGate: FamilyModeGate,
): Flow<ReadingStats?> {
    val zone = ZoneId.systemDefault()
    // The rolling windows are date-relative: re-run the pipeline just after
    // local midnight so an always-open screen never shows yesterday's week.
    val dateTicks = flow {
        while (true) {
            val now = ZonedDateTime.now(zone)
            emit(now.toLocalDate())
            val nextMidnight = now.toLocalDate().plusDays(1).atStartOfDay(zone)
            delay(Duration.between(now, nextMidnight).toMillis().coerceAtLeast(1_000L) + 1_000L)
        }
    }.distinctUntilChanged()

    var lastSnapshot: FamilyModeGate.Snapshot? = null
    return combine(
        getHistory.subscribeAll(""),
        familyModeGate.snapshot,
        // onStart: GetLibraryManga.subscribe() logs and completes without a
        // value when its first query fails with a non-retried error; without
        // a seed value combine could never emit at all.
        getLibraryManga.subscribe().onStart { emit(emptyList()) },
        dateTicks,
    ) { history, snapshot, libraryManga, _ ->
        StatsInputs(history, snapshot, libraryManga)
    }
        // transformLatest: a new input set cancels the in-flight
        // computation, so a Family Mode policy change invalidates the
        // published stats immediately (the null below), instead of waiting
        // for a suspended chapter lookup to return under the old policy.
        .transformLatest { inputs ->
            if (inputs.snapshot != lastSnapshot) {
                emit(null)
                lastSnapshot = inputs.snapshot
            }
            val result = try {
                computeStats(inputs, getChapter, familyModeGate, zone)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // Enrichment failure withholds the card for this emission;
                // the pipeline itself stays alive for the next one.
                logcat(LogPriority.ERROR) { "Reading stats computation failed; withholding the card\n${e.asLog()}" }
                null
            }
            emit(if (familyModeGate.snapshot.value == inputs.snapshot) result else null)
        }
        // The withheld state comes first: consumers leave their loading
        // state even if every upstream input stalls.
        .onStart { emit(null) }
        .catch { e ->
            if (e is CancellationException) throw e
            logcat(LogPriority.ERROR) { "Reading stats pipeline failed; withholding the card\n${e.asLog()}" }
            emit(null)
        }
        .flowOn(Dispatchers.Default)
}

private data class StatsInputs(
    val history: List<HistoryWithRelations>,
    val snapshot: FamilyModeGate.Snapshot,
    val libraryManga: List<LibraryManga>,
)

private suspend fun computeStats(
    inputs: StatsInputs,
    getChapter: GetChapter,
    familyModeGate: FamilyModeGate,
    zone: ZoneId,
): ReadingStats? {
    val history = familyModeGate.filterHistory(inputs.history)
    val genresByManga = inputs.libraryManga
        .filter { !familyModeGate.isEnabled() || familyModeGate.isVisible(it.manga) }
        .associate { it.id to (it.manga.genre ?: emptyList()) }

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
        try {
            // lastPageRead is a 0-based page index: an existing chapter's
            // page count is index + 1. A missing chapter keeps zero.
            getChapter.await(chapterId)?.let { it.lastPageRead + 1 } ?: 0L
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            0L
        }
    }

    return ReadingStatsCalculator.compute(
        history = history,
        genresByManga = genresByManga,
        pagesByChapter = pagesByChapter,
    )
}
