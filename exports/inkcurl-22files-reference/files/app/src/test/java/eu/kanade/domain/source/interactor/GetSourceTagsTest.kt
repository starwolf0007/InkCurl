package eu.kanade.domain.source.interactor

import eu.kanade.domain.source.service.SourcePreferences
import eu.kanade.tachiyomi.source.Source
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import tachiyomi.core.common.preference.Preference
import tachiyomi.domain.source.service.SourceManager

class GetSourceTagsTest {

    private fun fakeSource(id: Long, name: String, lang: String): Source = mockk {
        every { this@mockk.id } returns id
        every { this@mockk.name } returns name
        every { this@mockk.lang } returns lang
    }

    @Test
    fun matchesBuiltInSourcesByNormalizedNameAndLangAndSupportsUserOverridesAndMixedSources() = runTest {
        val mangaDex = fakeSource(id = 99901L, name = "  MangaDex ", lang = "EN")
        val comicExtra = fakeSource(id = 99902L, name = "ComicExtra", lang = "en")
        val userTaggedMangaSource = fakeSource(id = 99903L, name = "Asura Scans", lang = "en")
        val untaggedSource = fakeSource(id = 99904L, name = "Custom Local Press", lang = "en")
        val wrongLangMangaDex = fakeSource(id = 99905L, name = "MangaDex", lang = "ja")

        val allSources = listOf(mangaDex, comicExtra, userTaggedMangaSource, untaggedSource, wrongLangMangaDex)

        val sourceManager = mockk<SourceManager>()
        coEvery { sourceManager.getAll() } returns allSources
        every { sourceManager.sources } returns MutableStateFlow(allSources)

        val comicsPref = mockk<Preference<Set<String>>>()
        every { comicsPref.get() } returns setOf("99903")
        every { comicsPref.changes() } returns MutableStateFlow(setOf("99903"))

        val preferences = mockk<SourcePreferences>()
        every { preferences.comicsSources } returns comicsPref

        val interactor = GetSourceTags(sourceManager, preferences)
        val awaited = interactor.await()
        val subscribed = interactor.subscribe().first()

        // 99903 is both a built-in manga source AND user-tagged as comics (mixed source).
        // 99904 (untagged) and 99905 (wrong lang) remain in neither set.
        assertEquals(setOf(99901L, 99903L), awaited.mangaSourceIds)
        assertEquals(setOf(99902L, 99903L), awaited.comicsSourceIds)
        assertEquals(awaited, subscribed)
    }
}
