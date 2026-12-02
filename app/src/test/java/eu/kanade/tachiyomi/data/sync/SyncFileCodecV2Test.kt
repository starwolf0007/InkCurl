package eu.kanade.tachiyomi.data.sync

import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.parallel.Execution
import org.junit.jupiter.api.parallel.ExecutionMode
import tachiyomi.domain.manga.model.MangaUserEdits

/**
 * Format version 2: a version-1 file (S1-only) decodes cleanly with empty
 * library lists, and the S2 lists round-trip without disturbing the S1
 * chapter data riding in the same file.
 */
@Execution(ExecutionMode.CONCURRENT)
class SyncFileCodecV2Test {

    @Test
    fun `a version 1 file decodes with empty library lists`() {
        val raw = """
            {"version": 1, "chapters": [{"mangaId": 1, "url": "c1", "read": true,
            "lastPageRead": 4, "readAt": "2026-12-01T10:00:00Z"}]}
        """.trimIndent()

        val result = SyncFileCodec.decode(raw)

        result shouldBe SyncFileCodec.ParseResult.Ok(
            SyncFileData(
                chapters = listOf(
                    SyncChapterEntry(1, "c1", read = true, lastPageRead = 4, readAt = "2026-12-01T10:00:00Z"),
                ),
            ),
        )
    }

    @Test
    fun `version 2 data round trips with chapters untouched`() {
        val data = SyncFileData(
            chapters = listOf(
                SyncChapterEntry(7, "c1", read = true, lastPageRead = 9, readAt = null),
            ),
            manga = listOf(
                SyncLibraryEntry(
                    sourceId = 5,
                    sourceName = "MangaDex",
                    sourceLang = "en",
                    url = "lady-killer",
                    title = "Lady Killer",
                    thumbnailUrl = "https://example.com/cover.jpg",
                    favoriteAt = 123456789L,
                    categories = listOf("Favourites"),
                    userEdits = MangaUserEdits(title = "Lady Killer (Locked)", author = "Joëlle Jones"),
                ),
            ),
            categories = listOf(
                SyncCategoryEntry(name = "Favourites", order = 0, flags = 128, updatedAt = "2026-12-01T10:00:00Z"),
            ),
            tombstones = listOf(
                SyncTombstone(
                    kind = SyncTombstone.Kind.MANGA,
                    sourceId = 9,
                    url = "gone",
                    deletedAt = "2026-12-01T11:00:00Z",
                ),
                SyncTombstone(
                    kind = SyncTombstone.Kind.CATEGORY,
                    name = "Old",
                    deletedAt = "2026-12-01T12:00:00Z",
                ),
            ),
        )

        SyncFileCodec.decode(SyncFileCodec.encode(data)) shouldBe SyncFileCodec.ParseResult.Ok(data)
    }

    @Test
    fun `encoded files are written as version 2`() {
        val encoded = SyncFileCodec.encode(SyncFileData())

        (SyncFileCodec.decode(encoded) as SyncFileCodec.ParseResult.Ok)
            .data.version shouldBe SyncFileData.CURRENT_VERSION
        SyncFileData.CURRENT_VERSION shouldBe 2
    }
}
