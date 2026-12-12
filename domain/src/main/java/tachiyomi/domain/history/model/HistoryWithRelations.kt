package tachiyomi.domain.history.model

import tachiyomi.domain.manga.model.MangaCover
import java.util.Date

data class HistoryWithRelations(
    val id: Long,
    val chapterId: Long,
    val mangaId: Long,
    val title: String,
    val chapterNumber: Double,
    val readAt: Date?,
    val readDuration: Long,
    val coverData: MangaCover,
    /**
     * The chapter's last page read, projected by the collapsed `history`
     * query so Continue Reading can render "p. N" without a per-item chapter
     * lookup. Zero where a query does not project it (per-chapter stats rows,
     * latest-history lookup).
     */
    val lastPageRead: Long = 0,
)
