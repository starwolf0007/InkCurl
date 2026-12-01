package eu.kanade.tachiyomi.ui.browse.source.globalsearch

import eu.kanade.domain.source.interactor.SourceTags
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import tachiyomi.domain.source.model.Pins
import tachiyomi.domain.source.model.Source
import tachiyomi.source.local.LocalSource

class GetNewStoriesDiscoveryTest {

    @Test
    fun deduplicatesLastUsedSourcesAndSortsPinnedThenLocalThenAlpha() {
        val mangaDex = Source(10L, "en", "MangaDex", supportsLatest = true, isStub = false, pin = Pins.pinned)
        val mangaDexLastUsed = mangaDex.copy(isUsedLast = true, pin = Pins.unpinned)
        val comicExtra = Source(20L, "en", "ComicExtra", supportsLatest = true, isStub = false, pin = Pins.unpinned)
        val local = Source(LocalSource.ID, "other", "Local source", supportsLatest = false, isStub = false)
        val alphaManga = Source(30L, "en", "Asura Scans", supportsLatest = true, isStub = false)

        val tags = SourceTags(
            comicsSourceIds = setOf(20L),
            mangaSourceIds = setOf(10L, 30L),
        )

        val result = GetNewStoriesDiscovery.build(
            enabledSources = listOf(comicExtra, mangaDexLastUsed, mangaDex, alphaManga, local),
            tags = tags,
            filter = SourceFilter.All,
        )

        assertEquals(listOf(10L, LocalSource.ID, 30L, 20L), result.sources.map { it.source.id })
        assertTrue(result.sources.first().isPinned)
        assertEquals(DiscoverySourceCounts(all = 4, manga = 2, comics = 1), result.counts)
    }

    @Test
    fun filtersCorrectlyByMangaComicsAndPinnedScopes() {
        val mixed = Source(1L, "en", "Mixed Source", supportsLatest = true, isStub = false, pin = Pins.pinned)
        val comicsOnly = Source(2L, "en", "ComicExtra", supportsLatest = true, isStub = false)
        val untagged = Source(3L, "en", "Indie Press", supportsLatest = false, isStub = false)
        val tags = SourceTags(
            comicsSourceIds = setOf(1L, 2L),
            mangaSourceIds = setOf(1L),
        )

        val mangaFiltered = GetNewStoriesDiscovery.build(
            listOf(mixed, comicsOnly, untagged),
            tags,
            SourceFilter.MangaOnly,
        )
        assertEquals(listOf(1L), mangaFiltered.sources.map { it.source.id })

        val comicsFiltered = GetNewStoriesDiscovery.build(
            listOf(mixed, comicsOnly, untagged),
            tags,
            SourceFilter.ComicsOnly,
        )
        assertEquals(listOf(1L, 2L), comicsFiltered.sources.map { it.source.id })

        val pinnedFiltered = GetNewStoriesDiscovery.build(
            listOf(mixed, comicsOnly, untagged),
            tags,
            SourceFilter.PinnedOnly,
        )
        assertEquals(listOf(1L), pinnedFiltered.sources.map { it.source.id })
        assertEquals(DiscoverySourceCounts(all = 3, manga = 1, comics = 2), comicsFiltered.counts)
    }
}
