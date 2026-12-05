package tachiyomi.domain.manga.interactor

import dev.zacsweers.metro.Inject
import tachiyomi.domain.manga.model.Manga
import tachiyomi.domain.manga.repository.MangaRepository

@Inject
class SetMangaChapterFlags(
    private val mangaRepository: MangaRepository,
) {
    suspend fun awaitSetDownloadedFilter(manga: Manga, flag: Long): Boolean =
        setFlag(manga.id, flag, Manga.CHAPTER_DOWNLOADED_MASK)

    suspend fun awaitSetUnreadFilter(manga: Manga, flag: Long): Boolean =
        setFlag(manga.id, flag, Manga.CHAPTER_UNREAD_MASK)

    suspend fun awaitSetBookmarkFilter(manga: Manga, flag: Long): Boolean =
        setFlag(manga.id, flag, Manga.CHAPTER_BOOKMARKED_MASK)

    suspend fun awaitSetDisplayMode(manga: Manga, flag: Long): Boolean =
        setFlag(manga.id, flag, Manga.CHAPTER_DISPLAY_MASK)

    suspend fun awaitSetSortingModeOrFlipOrder(manga: Manga, flag: Long): Boolean =
        mangaRepository.updateChapterFlags(listOf(manga.id)) { flags ->
            if (flags and Manga.CHAPTER_SORTING_MASK == flag) {
                flags xor Manga.CHAPTER_SORT_DIR_MASK
            } else {
                flags.withFlag(flag, Manga.CHAPTER_SORTING_MASK)
                    .withFlag(Manga.CHAPTER_SORT_ASC, Manga.CHAPTER_SORT_DIR_MASK)
            }
        }

    suspend fun awaitSetAllFlags(mangaIds: List<Long>, flags: Long): Boolean =
        mangaRepository.updateChapterFlags(mangaIds) { current ->
            current.withFlag(
                flags,
                Manga.CHAPTER_UNREAD_MASK or Manga.CHAPTER_DOWNLOADED_MASK or
                    Manga.CHAPTER_BOOKMARKED_MASK or Manga.CHAPTER_SORTING_MASK or
                    Manga.CHAPTER_SORT_DIR_MASK or Manga.CHAPTER_DISPLAY_MASK,
            )
        }

    private suspend fun setFlag(id: Long, flag: Long, mask: Long): Boolean =
        mangaRepository.updateChapterFlags(listOf(id)) { it.withFlag(flag, mask) }

    private fun Long.withFlag(flag: Long, mask: Long): Long =
        (this and mask.inv()) or (flag and mask)
}
