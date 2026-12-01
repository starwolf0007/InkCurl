package tachiyomi.domain.manga.interactor

import dev.zacsweers.metro.Inject
import tachiyomi.domain.manga.model.MangaUserEdits
import tachiyomi.domain.manga.repository.MangaRepository

/**
 * Writes the reader's metadata layer for a book. The layer is always written whole:
 * fields he left alone stay as they were in the state passed in, a field cleared to
 * null follows the source again, and no source refresh can touch any of it.
 */
@Inject
class UpdateMangaUserEdits(
    private val mangaRepository: MangaRepository,
) {

    suspend operator fun invoke(mangaId: Long, edits: MangaUserEdits): Boolean {
        return mangaRepository.updateUserMetadata(mangaId, edits)
    }
}
