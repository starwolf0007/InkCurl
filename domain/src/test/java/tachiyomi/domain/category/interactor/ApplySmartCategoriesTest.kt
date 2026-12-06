package tachiyomi.domain.category.interactor

import eu.kanade.tachiyomi.source.model.SManga
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import tachiyomi.core.common.preference.Preference
import tachiyomi.core.common.preference.PreferenceStore
import tachiyomi.domain.category.model.Category
import tachiyomi.domain.category.model.NewCategory
import tachiyomi.domain.category.repository.CategoryRepository
import tachiyomi.domain.category.smart.SmartCategorizer
import tachiyomi.domain.library.model.LibraryManga
import tachiyomi.domain.library.service.LibraryPreferences
import tachiyomi.domain.manga.model.Manga
import tachiyomi.domain.manga.model.MangaUpdate
import tachiyomi.domain.manga.model.MangaWithChapterCount
import tachiyomi.domain.manga.repository.MangaRepository

class ApplySmartCategoriesTest {

    @Test
    fun `preview does not mutate repo and apply plus undo restores exact state`() = runTest {
        val pinned = Category(id = 1L, name = "Pinned Shelf", order = 0L, flags = Category.PINNED_FLAG)
        val catRepo = FakeCategoryRepository(mutableListOf(pinned))
        val mangaRepo = FakeMangaRepository(
            mutableListOf(
                LibraryManga(
                    manga = Manga.create().copy(id = 10L, title = "Done Manga", status = SManga.COMPLETED.toLong()),
                    categories = listOf(1L),
                    totalChapters = 12L,
                    readCount = 12L,
                    bookmarkCount = 0L,
                    latestUpload = 0L,
                    chapterFetchedAt = 0L,
                    lastRead = 0L,
                ),
            ),
        )
        val interactor = ApplySmartCategories(
            mangaRepository = mangaRepo,
            categoryRepository = catRepo,
            libraryPreferences = LibraryPreferences(MapPreferenceStore()),
        )

        val plan = interactor.preview(rules = SmartCategorizer.defaultRules(), nowMillis = 1_700_000_000_000L)
        assertTrue(plan.hasChanges)
        // Dry-run preview must not mutate categories or assignments.
        assertEquals(listOf(1L), catRepo.getAll().map { it.id })
        assertEquals(listOf(1L), mangaRepo.assignmentsFor(10L))
        assertNull(interactor.lastSnapshot.value)

        val applied = interactor.apply(plan, nowMillis = 1_700_000_000_000L)
        assertTrue(applied is ApplySmartCategories.ApplyResult.Applied)
        assertNotNull(interactor.lastSnapshot.value)
        // Pinned category stays at index 0; new "Completed" category appended at index 1.
        assertEquals(listOf("Pinned Shelf", "Completed"), catRepo.getAll().map { it.name })
        val completedId = catRepo.getAll().first { it.name == "Completed" }.id
        assertEquals(listOf(1L, completedId), mangaRepo.assignmentsFor(10L))

        val undone = interactor.undo()
        assertTrue(undone is ApplySmartCategories.UndoResult.Undone)
        assertNull(interactor.lastSnapshot.value)
        assertEquals(listOf(1L), mangaRepo.assignmentsFor(10L))
        // Newly created empty category is cleaned up; pinned category remains untouched.
        assertEquals(listOf("Pinned Shelf"), catRepo.getAll().map { it.name })
        assertFalse(catRepo.ordersMutated)
    }

    private class FakeCategoryRepository(
        private val items: MutableList<Category>,
    ) : CategoryRepository {
        var ordersMutated = false
        private var nextId = (items.maxOfOrNull { it.id } ?: 0L) + 1L

        override suspend fun get(id: Long): Category? = items.find { it.id == id }
        override suspend fun getAll(): List<Category> = items.toList()
        override fun getAllAsFlow(): Flow<List<Category>> = flowOf(items.toList())
        override suspend fun getCategoriesByMangaId(mangaId: Long): List<Category> = emptyList()
        override fun getCategoriesByMangaIdAsFlow(mangaId: Long): Flow<List<Category>> = flowOf(emptyList())
        override suspend fun insert(category: NewCategory) {
            items += Category(id = nextId++, name = category.name, order = items.size.toLong(), flags = category.flags)
        }
        override suspend fun insertAll(categories: List<NewCategory>) {
            categories.forEach { insert(it) }
        }
        override suspend fun updateName(categoryId: Long, name: String) {}
        override suspend fun updateFlags(categoryId: Long, flags: Long) {
            val idx = items.indexOfFirst { it.id == categoryId }
            if (idx >= 0) items[idx] = items[idx].copy(flags = flags)
        }
        override suspend fun updateAllFlags(flags: Long) {}
        override suspend fun updateAllOrders(orderedIds: List<Long>) {
            ordersMutated = true
        }
        override suspend fun delete(categoryId: Long) {
            items.removeAll { it.id == categoryId }
        }
    }

    private class FakeMangaRepository(
        private val library: MutableList<LibraryManga>,
    ) : MangaRepository {
        fun assignmentsFor(mangaId: Long): List<Long> = library.first { it.id == mangaId }.categories

        override suspend fun getLibraryManga(): List<LibraryManga> = library.toList()

        override suspend fun setMangaCategories(mangaId: Long, categoryIds: List<Long>) {
            val idx = library.indexOfFirst { it.id == mangaId }
            if (idx >= 0) {
                library[idx] = library[idx].copy(categories = categoryIds)
            }
        }

        override suspend fun getMangaById(id: Long): Manga = error("unused")
        override fun getMangaByIdAsFlow(id: Long): Flow<Manga> = error("unused")
        override suspend fun getMangaByUrlAndSourceId(url: String, sourceId: Long): Manga? = null
        override fun getMangaByUrlAndSourceIdAsFlow(url: String, sourceId: Long): Flow<Manga?> = flowOf(null)
        override suspend fun getFavorites(): List<Manga> = emptyList()
        override suspend fun getReadMangaNotInLibrary(): List<Manga> = emptyList()
        override fun getLibraryMangaAsFlow(): Flow<List<LibraryManga>> = flowOf(library.toList())
        override fun getFavoritesBySourceId(sourceId: Long): Flow<List<Manga>> = flowOf(emptyList())
        override suspend fun getDuplicateLibraryManga(id: Long, title: String): List<MangaWithChapterCount> = emptyList()
        override suspend fun getUpcomingManga(
            statuses: Set<Long>,
            excludedCategories: List<Long>,
            includedCategories: List<Long>,
        ): Flow<List<Manga>> = flowOf(emptyList())
        override suspend fun resetViewerFlags(): Boolean = false
        override suspend fun update(update: MangaUpdate): Boolean = false
        override suspend fun updateAll(mangaUpdate: List<MangaUpdate>): Boolean = false
        override suspend fun insertNetworkManga(manga: List<Manga>): List<Manga> = emptyList()
        override suspend fun deleteNonLibraryManga(sourceIds: List<Long>, keepReadManga: Boolean) {}
        override suspend fun getExcludedScanlators(mangaId: Long): Set<String> = emptySet()
        override fun getExcludedScanlatorsAsFlow(mangaId: Long): Flow<Set<String>> = flowOf(emptySet())
        override suspend fun setExcludedScanlators(mangaId: Long, excludedScanlators: Set<String>) {}
        override suspend fun updateRemote(update: tachiyomi.domain.manga.model.MangaRemoteUpdate): Boolean = false
        override suspend fun updateUserMetadata(id: Long, edits: tachiyomi.domain.manga.model.MangaUserEdits): Boolean = false
    }

    private class MapPreferenceStore : PreferenceStore {
        private val values = mutableMapOf<String, Any?>()

        private inner class Entry<T>(
            private val key: String,
            private val default: T,
            private val read: (Any?) -> T,
            private val write: (T) -> Any?,
        ) : Preference<T> {
            override fun key(): String = key
            override fun get(): T = read(values[key])
            override fun set(value: T) {
                values[key] = write(value)
            }
            override fun isSet(): Boolean = values.containsKey(key)
            override fun delete() {
                values.remove(key)
            }
            override fun defaultValue(): T = default
            override fun changes(): Flow<T> = flowOf(get())
            override fun stateIn(scope: CoroutineScope): StateFlow<T> = MutableStateFlow(get())
        }

        override fun getString(key: String, defaultValue: String): Preference<String> =
            Entry(key, defaultValue, { it as? String ?: defaultValue }, { it })
        override fun getLong(key: String, defaultValue: Long): Preference<Long> =
            Entry(key, defaultValue, { it as? Long ?: defaultValue }, { it })
        override fun getInt(key: String, defaultValue: Int): Preference<Int> =
            Entry(key, defaultValue, { it as? Int ?: defaultValue }, { it })
        override fun getFloat(key: String, defaultValue: Float): Preference<Float> =
            Entry(key, defaultValue, { it as? Float ?: defaultValue }, { it })
        override fun getBoolean(key: String, defaultValue: Boolean): Preference<Boolean> =
            Entry(key, defaultValue, { it as? Boolean ?: defaultValue }, { it })
        override fun getStringSet(key: String, defaultValue: Set<String>): Preference<Set<String>> =
            Entry(key, defaultValue, { (it as? Set<*>)?.filterIsInstance<String>()?.toSet() ?: defaultValue }, { it })
        override fun <T> getObjectFromString(
            key: String,
            defaultValue: T,
            serializer: (T) -> String,
            deserializer: (String) -> T,
        ): Preference<T> = Entry(key, defaultValue, { (it as? String)?.let(deserializer) ?: defaultValue }, { serializer(it) })
        override fun <T> getObjectFromInt(
            key: String,
            defaultValue: T,
            serializer: (T) -> Int,
            deserializer: (Int) -> T,
        ): Preference<T> = Entry(key, defaultValue, { (it as? Int)?.let(deserializer) ?: defaultValue }, { serializer(it) })
        override fun <T> getObjectSetFromStringSet(
            key: String,
            defaultValue: Set<T>,
            serializer: (T) -> String,
            deserializer: (String) -> T?,
        ): Preference<Set<T>> = Entry(
            key,
            defaultValue,
            { (it as? Set<*>)?.filterIsInstance<String>()?.mapNotNull(deserializer)?.toSet() ?: defaultValue },
            { value -> value.map(serializer).toSet() },
        )
        override fun getAll(): Map<String, *> = values.toMap()
    }
}
