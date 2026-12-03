package eu.kanade.domain.source.interactor

import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import tachiyomi.domain.library.model.LibraryManga
import tachiyomi.domain.manga.model.Manga

class LibraryChipClassificationTest {

    private fun libraryManga(source: Long, genre: List<String>? = null): LibraryManga {
        return LibraryManga(
            manga = Manga.create().copy(source = source, genre = genre),
            categories = emptyList(),
            totalChapters = 0,
            readCount = 0,
            bookmarkCount = 0,
            latestUpload = 0,
            chapterFetchedAt = 0,
            lastRead = 0,
        )
    }

    private val tags = SourceTags(
        comicsSourceIds = setOf(10L),
        mangaSourceIds = setOf(20L, 30L),
    )
    private val dualTags = SourceTags(
        comicsSourceIds = setOf(10L, 40L),
        mangaSourceIds = setOf(20L, 30L, 40L),
    )

    @Test
    fun `tagged comics source is a comics member regardless of genre`() {
        assertTrue(libraryManga(source = 10L, genre = null).isComicsChipMember(tags))
        assertTrue(libraryManga(source = 10L, genre = listOf("Action")).isComicsChipMember(tags))
        assertFalse(libraryManga(source = 10L).isMangaChipMember(tags))
    }

    @Test
    fun `tagged manga source ignores the comic genre fallback`() {
        // Source tags always win: a manga-tagged source with a "Comic" genre
        // entry must NOT leak into the Comics chip.
        val item = libraryManga(source = 20L, genre = listOf("Comic"))

        assertTrue(item.isMangaChipMember(tags))
        assertFalse(item.isComicsChipMember(tags))
    }

    @Test
    fun `source in both sets is a member of both chips`() {
        val item = libraryManga(source = 40L, genre = listOf("Comic"))

        assertTrue(item.isMangaChipMember(dualTags))
        assertTrue(item.isComicsChipMember(dualTags))
    }

    @Test
    fun `untagged source with Comic genre falls back to comics`() {
        val item = libraryManga(source = 99L, genre = listOf("Action", "Comic"))

        assertTrue(item.isComicsChipMember(tags))
        assertFalse(item.isMangaChipMember(tags))
    }

    @Test
    fun `genre match is trimmed and case-insensitive, and accepts Comics`() {
        assertTrue(libraryManga(source = 99L, genre = listOf("  comics ")).isComicsChipMember(tags))
        assertTrue(libraryManga(source = 99L, genre = listOf("COMIC")).isComicsChipMember(tags))
    }

    @Test
    fun `untagged source with other genres is in neither chip`() {
        val item = libraryManga(source = 99L, genre = listOf("Action", "Romance", "Comic Books"))

        assertFalse(item.isComicsChipMember(tags))
        assertFalse(item.isMangaChipMember(tags))
    }

    @Test
    fun `untagged source with no genre is in neither chip`() {
        val item = libraryManga(source = 99L, genre = null)

        assertFalse(item.isComicsChipMember(tags))
        assertFalse(item.isMangaChipMember(tags))
    }
}
