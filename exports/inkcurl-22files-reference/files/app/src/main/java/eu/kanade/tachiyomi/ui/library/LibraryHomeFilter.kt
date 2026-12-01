package eu.kanade.tachiyomi.ui.library

import androidx.compose.runtime.Immutable
import eu.kanade.presentation.library.components.HomeChip
import tachiyomi.domain.library.model.LibraryManga

@Immutable
data class LibraryHomeCounts(
    val all: Int = 0,
    val manga: Int = 0,
    val comics: Int = 0,
    val offline: Int = 0,
)

@Immutable
data class LibraryHomeFilterResult(
    val items: List<LibraryItem>,
    val magazineItems: List<LibraryItem>,
    val counts: LibraryHomeCounts,
)

/**
 * Pure filtering and progress calculations for Library Home so the rules for chip scoping,
 * shelf/category filtering, quick offline filtering, and magazine partitioning stay
 * deterministic and directly testable on the JVM.
 */
object LibraryHomeFilter {

    fun compute(
        orderedItems: List<LibraryItem>,
        magazineIds: Set<Long>,
        chip: HomeChip,
        selectedCategoryId: Long?,
        offlineOnly: Boolean,
        mangaSourceIds: Set<Long>,
        comicsSourceIds: Set<Long>,
    ): LibraryHomeFilterResult {
        val categoryScoped = if (selectedCategoryId == null) {
            orderedItems
        } else {
            orderedItems.filter { selectedCategoryId in it.libraryManga.categories }
        }

        val offlineScoped = if (offlineOnly) {
            categoryScoped.filter { it.isLocal || it.downloadCount > 0 }
        } else {
            categoryScoped
        }

        val nonMagazinesForCounts = categoryScoped.filter { it.id !in magazineIds }
        val nonMagazinesForChipCounts = offlineScoped.filter { it.id !in magazineIds }

        val counts = LibraryHomeCounts(
            all = nonMagazinesForChipCounts.size,
            manga = nonMagazinesForChipCounts.count { it.libraryManga.manga.source in mangaSourceIds },
            comics = nonMagazinesForChipCounts.count { it.libraryManga.manga.source in comicsSourceIds },
            offline = nonMagazinesForCounts.count { it.isLocal || it.downloadCount > 0 },
        )

        val magazineItems = offlineScoped.filter { it.id in magazineIds }
        val nonMagazineItems = offlineScoped.filter { it.id !in magazineIds }

        val filteredItems = when (chip) {
            HomeChip.All -> nonMagazineItems
            HomeChip.Manga -> nonMagazineItems.filter { it.libraryManga.manga.source in mangaSourceIds }
            HomeChip.Comics -> nonMagazineItems.filter { it.libraryManga.manga.source in comicsSourceIds }
        }

        return LibraryHomeFilterResult(
            items = filteredItems,
            magazineItems = magazineItems,
            counts = counts,
        )
    }

    /**
     * Reading completion fraction in `[0f, 1f]`, or `null` when total chapters is unknown/zero
     * or the title hasn't been started yet.
     */
    fun readingProgress(libraryManga: LibraryManga): Float? {
        if (libraryManga.totalChapters <= 0L || libraryManga.readCount <= 0L) return null
        return (libraryManga.readCount.toFloat() / libraryManga.totalChapters.toFloat()).coerceIn(0f, 1f)
    }
}
