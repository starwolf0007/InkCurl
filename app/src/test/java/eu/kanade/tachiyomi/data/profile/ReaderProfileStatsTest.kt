package eu.kanade.tachiyomi.data.profile

import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import tachiyomi.domain.library.model.LibraryManga
import tachiyomi.domain.manga.model.Manga

class ReaderProfileStatsTest {
    @Test
    fun `favorites use read chapters and deduplicate titles tags and category membership`() {
        val first = title(1, 8, "Jun", "Fantasy", " fantasy ", "Mystery")
        val other = title(2, 2, "JUN", "Mystery")
        val unread = title(3, 0, "Nori", "Action")
        val missingMetadata = title(4, 3, " ")
        val library = listOf(first, first.copy(categories = listOf(4)), other, unread, missingMetadata)

        readerProfileStats(library, 120_000) shouldBe ReaderProfileStats(
            libraryChaptersRead = 13,
            recordedReadMillis = 120_000,
            favoriteGenres = listOf("Mystery", "Fantasy"),
            favoriteAuthors = listOf("JUN"),
        )
    }

    @Test
    fun `missing history and metadata stay unknown while an empty library is a known zero`() {
        readerProfileStats(null, null) shouldBe ReaderProfileStats()
        readerProfileStats(emptyList(), 0) shouldBe ReaderProfileStats(libraryChaptersRead = 0)
        readerProfileStats(listOf(title(1, 2, null)), null) shouldBe ReaderProfileStats(libraryChaptersRead = 2)
    }

    @Test
    fun `names trim whitespace flatten line breaks and count Unicode code points`() {
        ReaderProfile.normalizeName("  Ink\nReader  ") shouldBe "Ink Reader"
        ReaderProfile.isNameValid("📖".repeat(48)) shouldBe true
        ReaderProfile.isNameValid("📖".repeat(49)) shouldBe false
    }

    private fun title(id: Long, read: Long, author: String?, vararg genres: String): LibraryManga = LibraryManga(
        manga = Manga.create().copy(id = id, author = author, genre = genres.toList()),
        categories = listOf(0),
        totalChapters = 10,
        readCount = read,
        bookmarkCount = 0,
        latestUpload = 0,
        chapterFetchedAt = 0,
        lastRead = 0,
    )
}
