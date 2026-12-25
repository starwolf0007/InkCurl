package tachiyomi.domain.manga.repository

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import tachiyomi.domain.library.model.LibraryManga
import tachiyomi.domain.manga.model.Manga
import tachiyomi.domain.manga.model.MangaRemoteUpdate
import tachiyomi.domain.manga.model.MangaUpdate
import tachiyomi.domain.manga.model.MangaUserEdits
import tachiyomi.domain.manga.model.MangaWithChapterCount

interface MangaRepository {

    suspend fun getMangaById(id: Long): Manga

    /**
     * Batch form of [getMangaById]: one query for a set of ids, returning the
     * titles that exist (missing ids are simply absent). The default loops
     * [getMangaById] so simple implementations stay valid; the database
     * implementation overrides it with a single `IN` query.
     */
    suspend fun getMangasByIds(ids: List<Long>): List<Manga> {
        return ids.distinct().mapNotNull { id ->
            try {
                getMangaById(id)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                null
            }
        }
    }

    fun getMangaByIdAsFlow(id: Long): Flow<Manga>

    suspend fun getMangaByUrlAndSourceId(url: String, sourceId: Long): Manga?

    fun getMangaByUrlAndSourceIdAsFlow(url: String, sourceId: Long): Flow<Manga?>

    suspend fun getFavorites(): List<Manga>

    suspend fun getReadMangaNotInLibrary(): List<Manga>

    suspend fun getLibraryManga(): List<LibraryManga>

    fun getLibraryMangaAsFlow(): Flow<List<LibraryManga>>

    fun getFavoritesBySourceId(sourceId: Long): Flow<List<Manga>>

    suspend fun getDuplicateLibraryManga(id: Long, title: String): List<MangaWithChapterCount>

    suspend fun getUpcomingManga(
        statuses: Set<Long>,
        excludedCategories: List<Long>,
        includedCategories: List<Long>,
    ): Flow<List<Manga>>

    suspend fun resetViewerFlags(): Boolean

    suspend fun deleteNonLibraryManga(sourceIds: List<Long>, keepReadManga: Boolean)

    suspend fun setMangaCategories(mangaId: Long, categoryIds: List<Long>)

    suspend fun getExcludedScanlators(mangaId: Long): Set<String>

    fun getExcludedScanlatorsAsFlow(mangaId: Long): Flow<Set<String>>

    suspend fun setExcludedScanlators(mangaId: Long, excludedScanlators: Set<String>)

    suspend fun update(update: MangaUpdate): Boolean

    suspend fun updateChapterFlags(ids: List<Long>, transform: (Long) -> Long): Boolean {
        val updates = ids.map { id ->
            val flags = transform(getMangaById(id).chapterFlags)
            MangaUpdate(id) { chapterFlags = flags }
        }
        return updateAll(updates)
    }

    suspend fun updateRemote(update: MangaRemoteUpdate): Boolean

    /**
     * Writes the reader's whole metadata layer for one book. A field left null follows
     * the source again; source refreshes never touch this layer.
     */
    suspend fun updateUserMetadata(id: Long, edits: MangaUserEdits): Boolean

    suspend fun updateAll(mangaUpdates: List<MangaUpdate>): Boolean

    /** Remove only the exact favorite membership represented by each local snapshot. */
    suspend fun removeFavoritesIfUnchanged(snapshots: List<Manga>) {
        error("Atomic sync favorite removal is not implemented")
    }

    /** Apply a non-null sync membership only if identity and membership still match the snapshot. */
    suspend fun updateFavoriteIfUnchanged(snapshot: Manga, favoriteAt: Long) {
        error("Atomic sync favorite update is not implemented")
    }

    suspend fun insertNetworkManga(manga: List<Manga>): List<Manga>
}
