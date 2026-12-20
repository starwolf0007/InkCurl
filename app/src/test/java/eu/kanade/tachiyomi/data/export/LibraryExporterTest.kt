package eu.kanade.tachiyomi.data.export

import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import tachiyomi.domain.manga.model.Manga

class LibraryExporterTest {

    @Test
    fun `Formula prefixes are neutralized in every selected metadata column`() {
        val manga = Manga.create().copy(title = "=title", author = " \uFEFF+author", artist = "-artist")
        val options = LibraryExporter.ExportOptions(includeTitle = true, includeAuthor = true, includeArtist = true)

        LibraryExporter.generateCsvData(listOf(manga), options) shouldBe
            "\"'=title\",\"' \uFEFF+author\",\"'-artist\""
    }

    @Test
    fun `Alternative formula and control prefixes are neutralized before quoting`() {
        val titles = listOf("@title", "＝title", "＋title", "－title", "＠title", "\tTitle", "\rTitle", "\nTitle")
        val options = LibraryExporter.ExportOptions(includeTitle = true, includeAuthor = false, includeArtist = false)

        LibraryExporter.generateCsvData(titles.map { Manga.create().copy(title = it) }, options) shouldBe
            "\"'@title\"\r\n\"'＝title\"\r\n\"'＋title\"\r\n\"'－title\"\r\n\"'＠title\"\r\n" +
            "\"'\tTitle\"\r\n\"'\rTitle\"\r\n\"'\nTitle\""
    }

    @Test
    fun `CSV quoting preserves ordinary text and keeps embedded separators in one cell`() {
        val first = Manga.create().copy(title = "A \"title\", with\nmore; =text", author = null, artist = "@omitted")
        val second = Manga.create().copy(title = "Another title", author = " ", artist = "Omitted")
        val options = LibraryExporter.ExportOptions(includeTitle = true, includeAuthor = true, includeArtist = false)

        LibraryExporter.generateCsvData(listOf(first, second), options) shouldBe
            "\"A \"\"title\"\", with\nmore; =text\",\r\n\"Another title\","
    }
}
