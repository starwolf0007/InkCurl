package eu.kanade.tachiyomi.data.sync

import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.parallel.Execution
import org.junit.jupiter.api.parallel.ExecutionMode

/**
 * The sync file codec: round-trips what it writes, treats a blank file as a
 * fresh one, and reports anything unparseable as corrupt instead of throwing.
 */
@Execution(ExecutionMode.CONCURRENT)
class SyncFileCodecTest {

    @Test
    fun `encode then decode returns the same data`() {
        val data = SyncFileData(
            chapters = listOf(
                SyncChapterEntry(
                    mangaId = 42,
                    url = "https://example.com/manga/chapter-1",
                    read = true,
                    lastPageRead = 17,
                    readAt = "2026-12-01T10:00:00Z",
                ),
                SyncChapterEntry(
                    mangaId = 42,
                    url = "https://example.com/manga/chapter-2",
                    read = false,
                    lastPageRead = 0,
                    readAt = null,
                ),
            ),
        )

        val decoded = SyncFileCodec.decode(SyncFileCodec.encode(data))

        decoded shouldBe SyncFileCodec.ParseResult.Ok(data)
    }

    @Test
    fun `an entry with bookmark true round-trips`() {
        val data = SyncFileData(
            chapters = listOf(
                SyncChapterEntry(
                    mangaId = 42,
                    url = "https://example.com/manga/chapter-1",
                    read = false,
                    lastPageRead = 0,
                    readAt = null,
                    bookmark = true,
                ),
            ),
        )

        val decoded = SyncFileCodec.decode(SyncFileCodec.encode(data))

        decoded shouldBe SyncFileCodec.ParseResult.Ok(data)
    }

    @Test
    fun `a file written before bookmarks decodes with bookmark false`() {
        // Every field the old writer emitted, but no "bookmark" key: the
        // additive field must default to false, not corrupt the file.
        val raw = """
            {"version": 2, "chapters": [{"mangaId": 1, "url": "u", "read": true, "lastPageRead": 4, "readAt": null}]}
        """.trimIndent()

        SyncFileCodec.decode(raw) shouldBe SyncFileCodec.ParseResult.Ok(
            SyncFileData(
                chapters = listOf(
                    SyncChapterEntry(
                        mangaId = 1,
                        url = "u",
                        read = true,
                        lastPageRead = 4,
                        readAt = null,
                        bookmark = false,
                    ),
                ),
            ),
        )
    }

    @Test
    fun `blank inputs are empty, not corrupt`() {
        SyncFileCodec.decode(null) shouldBe SyncFileCodec.ParseResult.Empty
        SyncFileCodec.decode("") shouldBe SyncFileCodec.ParseResult.Empty
        SyncFileCodec.decode("  \n\t ") shouldBe SyncFileCodec.ParseResult.Empty
    }

    @Test
    fun `unparseable inputs are corrupt`() {
        SyncFileCodec.decode("not json at all") shouldBe SyncFileCodec.ParseResult.Corrupt
        SyncFileCodec.decode("{") shouldBe SyncFileCodec.ParseResult.Corrupt
        SyncFileCodec.decode("""{"chapters": [""") shouldBe SyncFileCodec.ParseResult.Corrupt
    }

    @Test
    fun `an entry missing a field makes the file corrupt, not half-read`() {
        val raw = """{"version": 1, "chapters": [{"mangaId": 1, "url": "u", "read": true}]}"""

        SyncFileCodec.decode(raw) shouldBe SyncFileCodec.ParseResult.Corrupt
    }

    @Test
    fun `unknown fields are tolerated for forward compatibility`() {
        val raw = """{"version": 1, "futureField": true, "chapters": []}"""

        SyncFileCodec.decode(raw) shouldBe SyncFileCodec.ParseResult.Ok(SyncFileData(chapters = emptyList()))
    }

    @Test
    fun `a bare object decodes to an empty file`() {
        SyncFileCodec.decode("{}") shouldBe SyncFileCodec.ParseResult.Ok(SyncFileData())
    }
}
