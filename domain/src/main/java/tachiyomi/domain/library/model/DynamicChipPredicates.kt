package tachiyomi.domain.library.model

import eu.kanade.tachiyomi.source.model.SManga

/**
 * Pure deterministic predicates for InkCurl's quiet dynamic library chips:
 * - Hot: read within the last 24 hours.
 * - Update Soon: expected next update within the next 48 hours (non-completed/cancelled/hiatus).
 */
object DynamicChipPredicates {

    const val HOT_WINDOW_MS: Long = 24L * 60L * 60L * 1000L
    const val UPDATE_SOON_WINDOW_MS: Long = 48L * 60L * 60L * 1000L

    fun isHot(libraryManga: LibraryManga, nowMillis: Long): Boolean {
        val lastRead = libraryManga.lastRead
        if (lastRead <= 0L || lastRead > nowMillis) return false
        return (nowMillis - lastRead) <= HOT_WINDOW_MS
    }

    fun isUpdateSoon(libraryManga: LibraryManga, nowMillis: Long): Boolean {
        val manga = libraryManga.manga
        val status = manga.status.toInt()
        if (
            status == SManga.COMPLETED ||
            status == SManga.PUBLISHING_FINISHED ||
            status == SManga.CANCELLED ||
            status == SManga.ON_HIATUS
        ) {
            return false
        }
        val nextUpdate = manga.nextUpdate
        if (nextUpdate <= 0L || nextUpdate < nowMillis) return false
        return (nextUpdate - nowMillis) <= UPDATE_SOON_WINDOW_MS
    }
}

fun LibraryManga.isHot(nowMillis: Long): Boolean = DynamicChipPredicates.isHot(this, nowMillis)

fun LibraryManga.isUpdateSoon(nowMillis: Long): Boolean = DynamicChipPredicates.isUpdateSoon(this, nowMillis)
