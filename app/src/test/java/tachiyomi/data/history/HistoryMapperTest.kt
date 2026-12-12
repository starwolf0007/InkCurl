package tachiyomi.data.history

import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import java.util.Date

/**
 * The collapsed `history` query projects the chapter's last page read so the
 * Continue Reading rail can render "p. N" from the history rows themselves.
 * The per-chapter (`historyAll`) and latest-history queries share the row
 * model through the narrower mapper and leave the page at its default.
 */
class HistoryMapperTest {

    @Test
    fun `collapsed history mapper carries the projected last page read`() {
        val mapped = HistoryMapper.mapHistoryWithRelations(
            historyId = 1L,
            mangaId = 2L,
            chapterId = 3L,
            title = "Title",
            thumbnailUrl = null,
            sourceId = 4L,
            isFavorite = true,
            coverLastModified = 5L,
            chapterNumber = 6.0,
            readAt = Date(7L),
            readDuration = 8L,
            lastPageRead = 42L,
        )

        mapped.id shouldBe 1L
        mapped.mangaId shouldBe 2L
        mapped.chapterId shouldBe 3L
        mapped.lastPageRead shouldBe 42L
    }

    @Test
    fun `mapper without the page projection defaults the last page read to zero`() {
        val mapped = HistoryMapper.mapHistoryWithRelations(
            historyId = 1L,
            mangaId = 2L,
            chapterId = 3L,
            title = "Title",
            thumbnailUrl = null,
            sourceId = 4L,
            isFavorite = true,
            coverLastModified = 5L,
            chapterNumber = 6.0,
            readAt = Date(7L),
            readDuration = 8L,
        )

        mapped.lastPageRead shouldBe 0L
    }
}
