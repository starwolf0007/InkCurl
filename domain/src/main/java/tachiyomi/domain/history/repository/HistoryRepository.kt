package tachiyomi.domain.history.repository

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import tachiyomi.domain.history.model.History
import tachiyomi.domain.history.model.HistoryUpdate
import tachiyomi.domain.history.model.HistoryWithRelations

interface HistoryRepository {

    fun getHistory(query: String): Flow<List<HistoryWithRelations>>

    /**
     * Per-chapter history rows (uncollapsed), for aggregation consumers.
     * Default falls back to the collapsed [getHistory]; the SQLDelight
     * implementation overrides it with the per-chapter query.
     */
    fun getAllHistory(query: String): Flow<List<HistoryWithRelations>> = getHistory(query)

    suspend fun getLastHistory(): HistoryWithRelations?

    suspend fun getTotalReadDuration(): Long

    suspend fun getHistoryByMangaId(mangaId: Long): List<History>

    fun observeHistoryByMangaId(mangaId: Long): Flow<List<History>> = flow { emit(getHistoryByMangaId(mangaId)) }

    suspend fun resetHistory(historyId: Long)

    suspend fun resetHistoryByMangaId(mangaId: Long)

    suspend fun deleteAllHistory(): Boolean

    suspend fun deleteResetHistory()

    suspend fun upsertHistory(historyUpdate: HistoryUpdate)
}
