package eu.kanade.presentation.library.components

/**
 * Pure display math for Library Home, kept out of the composables so it can be
 * unit-tested: the recognised-chapter guard and the series-level progress.
 */

/**
 * Mirrors the guard the History screen already applies (HistoryItem): -1.0 is the
 * app's "no recognised number" marker for special/unparsed chapters, so anything
 * at or below -1 must never be formatted as a chapter number ("Ch. -1").
 */
fun hasRecognisedChapterNumber(chapterNumber: Double): Boolean = chapterNumber > -1

/**
 * Series-level progress through a title: chapters read ÷ total chapters, as a
 * whole percent. Returns null when there is no total to measure against (a
 * sampled title that isn't in the library, or a library title with no chapters
 * counted yet) — callers render no progress for null. Page-level progress is
 * deliberately not attempted: no total-pages figure exists anywhere in the app.
 */
fun seriesProgressPercent(readCount: Long, totalChapters: Long): Int? {
    if (totalChapters <= 0L) return null
    val read = readCount.coerceIn(0L, totalChapters)
    return (read * 100L / totalChapters).toInt()
}

/** True when a title has been started but not finished — the grid shows progress only then. */
fun isPartWayThrough(readCount: Long, totalChapters: Long): Boolean =
    totalChapters > 0L && readCount > 0L && readCount < totalChapters
