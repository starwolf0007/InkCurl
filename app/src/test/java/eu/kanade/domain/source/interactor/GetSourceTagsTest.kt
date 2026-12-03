package eu.kanade.domain.source.interactor

import eu.kanade.domain.source.service.SourcePreferences
import eu.kanade.tachiyomi.data.sync.InMemoryPreferenceStore
import eu.kanade.tachiyomi.source.Source
import eu.kanade.tachiyomi.source.online.HttpSource
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import tachiyomi.domain.source.model.StubSource
import tachiyomi.domain.source.service.SourceManager

class GetSourceTagsTest {

    private class FakeSourceManager(
        private val installed: List<Source> = emptyList(),
        private val stubs: List<StubSource> = emptyList(),
    ) : SourceManager {
        override val sources: Flow<List<Source>> = flowOf(installed)
        override suspend fun get(sourceKey: Long): Source? =
            (installed + stubs).firstOrNull { it.id == sourceKey }
        override suspend fun getOrStub(sourceKey: Long): Source =
            get(sourceKey) ?: StubSource(id = sourceKey, lang = "", name = "")
        override suspend fun getAll(): List<Source> = installed
        override suspend fun getOnlineSources(): List<HttpSource> = emptyList()
        override suspend fun getStubSources(): List<StubSource> = stubs
    }

    private fun interactor(
        installed: List<Source> = emptyList(),
        stubs: List<StubSource> = emptyList(),
        userComicsIds: Set<String> = emptySet(),
    ): GetSourceTags {
        val preferences = SourcePreferences(InMemoryPreferenceStore())
        preferences.comicsSources.set(userComicsIds)
        return GetSourceTags(FakeSourceManager(installed, stubs), preferences)
    }

    private fun stub(id: Long, name: String, lang: String = "en") =
        StubSource(id = id, lang = lang, name = name)

    @Test
    fun `stub source matched by name resolves into the comics set`() = runTest {
        val tags = interactor(stubs = listOf(stub(1L, "BatCave"))).await()

        assertTrue(1L in tags.comicsSourceIds)
        assertFalse(1L in tags.mangaSourceIds)
    }

    @Test
    fun `stub resolution also flows through subscribe`() = runTest {
        val tags = interactor(stubs = listOf(stub(1L, "BatCave"))).subscribe().first()

        assertTrue(1L in tags.comicsSourceIds)
    }

    @Test
    fun `new built-in comics entries resolve into the comics set`() = runTest {
        val tags = interactor(
            installed = listOf(
                stub(1L, "BatCave"),
                stub(2L, "GlobalComix"),
                // The spaced real-world name must match; the unspaced built-in never did.
                stub(3L, "Read Comics Online"),
            ),
        ).await()

        assertEquals(setOf(1L, 2L, 3L), tags.comicsSourceIds)
        assertTrue(tags.mangaSourceIds.isEmpty())
    }

    @Test
    fun `new built-in manga entries resolve into the manga set`() = runTest {
        val tags = interactor(
            installed = listOf(
                stub(1L, "BookWalker"),
                stub(2L, "Colorized Mangas"),
                stub(3L, "Comic Asura"),
            ),
        ).await()

        assertEquals(setOf(1L, 2L, 3L), tags.mangaSourceIds)
        assertTrue(tags.comicsSourceIds.isEmpty())
    }

    @Test
    fun `mixed sources resolve into both sets`() = runTest {
        val tags = interactor(
            installed = listOf(
                stub(1L, "Kagane"),
                stub(2L, "Comix"),
            ),
        ).await()

        assertEquals(setOf(1L, 2L), tags.comicsSourceIds)
        assertEquals(setOf(1L, 2L), tags.mangaSourceIds)
    }

    @Test
    fun `user-tagged id precedence applies to stub sources`() = runTest {
        val tags = interactor(
            stubs = listOf(stub(7L, "Some Unknown Source")),
            userComicsIds = setOf("7"),
        ).await()

        assertTrue(7L in tags.comicsSourceIds)
        assertFalse(7L in tags.mangaSourceIds)
    }

    @Test
    fun `unrelated sources stay untagged, installed or stub`() = runTest {
        val tags = interactor(
            installed = listOf(stub(1L, "Totally Unknown")),
            stubs = listOf(stub(2L, "Another Unknown")),
        ).await()

        assertTrue(tags.comicsSourceIds.isEmpty())
        assertTrue(tags.mangaSourceIds.isEmpty())
    }

    @Test
    fun `blank-name stub cannot match anything`() = runTest {
        val tags = interactor(stubs = listOf(stub(1L, "", lang = ""))).await()

        assertTrue(tags.comicsSourceIds.isEmpty())
        assertTrue(tags.mangaSourceIds.isEmpty())
    }

    @Test
    fun `pre-existing built-in entries still resolve`() = runTest {
        val tags = interactor(
            installed = listOf(
                stub(1L, "MangaDex"),
                stub(2L, "GetComics"),
            ),
        ).await()

        assertEquals(setOf(1L), tags.mangaSourceIds)
        assertEquals(setOf(2L), tags.comicsSourceIds)
    }
}
