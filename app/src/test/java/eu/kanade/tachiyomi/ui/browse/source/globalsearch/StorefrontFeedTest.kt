package eu.kanade.tachiyomi.ui.browse.source.globalsearch

import eu.kanade.tachiyomi.source.CatalogueSource
import eu.kanade.tachiyomi.source.model.MangasPage
import eu.kanade.tachiyomi.source.model.SManga
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertThrows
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

    @Test
    fun `load with latest true queries only supportsLatest sources and isolates per-source failures`() = runBlocking<Unit> {
        var noLatestCalled = false
        val eligible = fakeSource(
            id = 10L,
            supportsLatest = true,
            latest = { MangasPage(listOf(sManga("/l1", "Latest One"), sManga("/l2", "Latest Two")), false) },
        )
        val noLatest = fakeSource(
            id = 20L,
            supportsLatest = false,
            latest = {
                noLatestCalled = true
                error("must not call getLatestUpdates on supportsLatest=false")
            },
        )
        val failing = fakeSource(
            id = 30L,
            supportsLatest = true,
            latest = { throw RuntimeException("network boom") },
        )

        val feed = StorefrontFeed()
        val result = feed.load(listOf(eligible, noLatest, failing), owned = emptySet(), latest = true)

        assertFalse(noLatestCalled)
        assertEquals(listOf("Latest One", "Latest Two"), result.map { it.title })
    }

    @Test
    fun `load filters owned titles on both popular and latest feeds`() = runBlocking<Unit> {
        val source = fakeSource(
            id = 11L,
            supportsLatest = true,
            popular = { MangasPage(listOf(sManga("/p1", "Kept Popular"), sManga("/p2", "Fresh Popular")), false) },
            latest = { MangasPage(listOf(sManga("/p1", "Kept Popular"), sManga("/l2", "Fresh Latest")), false) },
        )
        val feed = StorefrontFeed()
        val owned = setOf(11L to "/p1")

        assertEquals(listOf("Fresh Popular"), feed.load(listOf(source), owned, latest = false).map { it.title })
        assertEquals(listOf("Fresh Latest"), feed.load(listOf(source), owned, latest = true).map { it.title })
    }

    @Test
    fun `load rethrows CancellationException for fast source-filter switching`() {
        runBlocking<Unit> {
            val started = CompletableDeferred<Unit>()
            val suspended = CompletableDeferred<MangasPage>()
            val slowSource = fakeSource(
                id = 40L,
                supportsLatest = false,
                popular = {
                    started.complete(Unit)
                    suspended.await()
                },
            )
            val feed = StorefrontFeed()
            val job = async { feed.load(listOf(slowSource), owned = emptySet(), latest = false) }
            started.await()
            job.cancel()
            assertThrows(CancellationException::class.java) {
                runBlocking { job.await() }
            }
        }
    }

    private fun fakeSource(
        id: Long,
        supportsLatest: Boolean,
        popular: suspend () -> MangasPage = { MangasPage(emptyList(), false) },
        latest: suspend () -> MangasPage = { MangasPage(emptyList(), false) },
    ) = object : CatalogueSource {
        override val id: Long = id
        override val name: String = "Fake-$id"
        override val lang: String = "en"
        override val supportsLatest: Boolean = supportsLatest
        override suspend fun getPopularManga(page: Int): MangasPage = popular()
        override suspend fun getLatestUpdates(page: Int): MangasPage = latest()
    }

    private fun sManga(url: String, title: String) = SManga.create().apply {
        this.url = url
        this.title = title
    }

    private fun manga(source: Long, url: String, title: String) =
        Manga.create().copy(source = source, url = url, title = title)
}
