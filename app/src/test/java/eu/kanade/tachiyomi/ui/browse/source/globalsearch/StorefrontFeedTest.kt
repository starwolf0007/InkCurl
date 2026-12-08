package eu.kanade.tachiyomi.ui.browse.source.globalsearch

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import tachiyomi.domain.manga.model.Manga

class StorefrontFeedTest {

    @Test
    fun `popular pages interleave and owned entries are excluded`() {
        val a = manga(1, "/a", "One")
        val b = manga(1, "/b", "Two")
        val c = manga(2, "/c", "Three")
        val d = manga(2, "/d", "Four")
        val pages = listOf(listOf(a, b), listOf(c, d))

        assertEquals(listOf(a, c, b, d), storefrontCandidates(pages, emptySet()))
        assertEquals(listOf(c, b, d), storefrontCandidates(pages, setOf(1L to "/a")))
    }

    @Test
    fun `duplicates require identity or corroborating title and author`() {
        val original = manga(1, "/a", "Some Story").copy(author = "An Author")
        val duplicate = manga(2, "/b", " some  STORY ").copy(author = "AN AUTHOR")
        val missingAuthor = manga(3, "/c", "Some Story")
        val sameSourceUrl = original.copy(title = "Alternate spelling")

        assertEquals(
            listOf(original, missingAuthor),
            storefrontCandidates(listOf(listOf(original, duplicate, missingAuthor, sameSourceUrl)), emptySet()),
        )
    }

    @Test
    fun `genre chips match known tags and never infer from title text`() {
        val manga = manga(1, "/a", "Fantasy").copy(genre = listOf(" ACTION ", "Historical"))
        assertTrue(StorefrontGenre.Action.matches(manga))
        assertFalse(StorefrontGenre.Fantasy.matches(manga))
        assertFalse(StorefrontGenre.Romance.matches(manga.copy(genre = null)))
    }

    @Test
    fun `for you uses normalized genre overlap and preserves source order on ties`() {
        val favorite = manga(1, "/owned", "Kept").copy(genre = listOf(" ACTION ", "Action", "Fantasy"))
        val otherFavorite = manga(1, "/other", "Other").copy(genre = listOf("Fantasy"))
        val action = manga(1, "/action", "Action row").copy(genre = listOf("action"))
        val fantasy = manga(2, "/fantasy", "Fantasy row").copy(genre = listOf("FANTASY"))
        val tied = manga(3, "/tie", "Tie").copy(genre = listOf("fantasy"))
        val unknown = manga(4, "/unknown", "Fantasy but no tag")

        assertEquals(
            listOf(fantasy, tied, action),
            storefrontForYou(listOf(unknown, action, favorite, fantasy, tied), listOf(favorite, otherFavorite)),
        )
        assertTrue(storefrontForYou(listOf(fantasy), emptyList()).isEmpty())
    }

    private fun manga(source: Long, url: String, title: String) =
        Manga.create().copy(source = source, url = url, title = title)
}
