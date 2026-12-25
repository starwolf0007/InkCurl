package eu.kanade.tachiyomi.data.sync

import eu.kanade.tachiyomi.source.Source
import eu.kanade.tachiyomi.source.online.HttpSource
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import tachiyomi.domain.category.model.Category
import tachiyomi.domain.category.model.NewCategory
import tachiyomi.domain.category.repository.CategoryRepository
import tachiyomi.domain.chapter.model.Chapter
import tachiyomi.domain.chapter.model.ChapterUpdate
import tachiyomi.domain.chapter.repository.ChapterRepository
import tachiyomi.domain.manga.model.Manga
import tachiyomi.domain.manga.model.MangaUpdate
import tachiyomi.domain.manga.repository.MangaRepository
import tachiyomi.domain.source.model.StubSource
import tachiyomi.domain.source.repository.StubSourceRepository
import tachiyomi.domain.source.service.SourceManager

/**
 * Inert fakes for SyncManager's S2 collaborators, for tests that exercise
 * the S1 chapter pass only: no categories, no installed sources, no stub
 * sources, an empty published record. The library pass runs but has
 * nothing to merge or apply.
 */
class FakeCategoryRepository(
    private val categories: List<Category> = emptyList(),
) : CategoryRepository {
    override suspend fun get(id: Long): Category? = categories.firstOrNull { it.id == id }
    override suspend fun getAll(): List<Category> = categories
    override fun getAllAsFlow(): Flow<List<Category>> = emptyFlow()
    override suspend fun getCategoriesByMangaId(mangaId: Long): List<Category> = emptyList()
    override fun getCategoriesByMangaIdAsFlow(mangaId: Long): Flow<List<Category>> = emptyFlow()
    override suspend fun insert(category: NewCategory) = Unit
    override suspend fun insertAll(categories: List<NewCategory>) = Unit
    override suspend fun updateName(categoryId: Long, name: String) = Unit
    override suspend fun updateFlags(categoryId: Long, flags: Long) = Unit
    override suspend fun updateAllFlags(flags: Long) = Unit
    override suspend fun updateAllOrders(orderedIds: List<Long>) = Unit
    override suspend fun delete(categoryId: Long) = Unit
}

class FakeSourceManager(
    private val installed: Map<Long, Source> = emptyMap(),
) : SourceManager {
    override val sources: Flow<List<Source>> = emptyFlow()
    override suspend fun get(sourceKey: Long): Source? = installed[sourceKey]
    override suspend fun getOrStub(sourceKey: Long): Source =
        installed[sourceKey] ?: StubSource(id = sourceKey, lang = "", name = "")
    override suspend fun getAll(): List<Source> = installed.values.toList()
    override suspend fun getOnlineSources(): List<HttpSource> = emptyList()
    override suspend fun getStubSources(): List<StubSource> = emptyList()
}

class FakeStubSourceRepository : StubSourceRepository {
    val upserted = mutableListOf<StubSource>()
    override fun subscribeAll(): Flow<List<StubSource>> = emptyFlow()
    override suspend fun getStubSource(id: Long): StubSource? = upserted.lastOrNull { it.id == id }
    override suspend fun upsertStubSource(id: Long, lang: String, name: String) {
        upserted += StubSource(id = id, lang = lang, name = name)
    }
}

class InMemoryPublishedStore(
    initial: SyncPublishedState = SyncPublishedState(),
) : SyncPublishedStore {
    var state: SyncPublishedState = initial
        private set

    override suspend fun load(): SyncPublishedState = state
    override suspend fun save(state: SyncPublishedState) {
        this.state = state
    }
    override suspend fun clear() {
        state = SyncPublishedState()
    }
}

// In-memory fixtures only. Production enforces the guards in SQL itself.
internal suspend fun ChapterRepository.applySyncUpdatesInMemory(updates: List<Pair<Chapter, ChapterUpdate>>) {
    val accepted = updates.mapNotNull { (expected, desired) ->
        val current = getChapterById(expected.id) ?: return@mapNotNull null
        if (current.mangaId != expected.mangaId || current.url != expected.url) return@mapNotNull null
        val progressMatches = current.read == expected.read && current.lastPageRead == expected.lastPageRead
        val progressChanged = desired.read != expected.read || desired.lastPageRead != expected.lastPageRead
        val applyProgress = progressMatches && progressChanged
        val applyBookmark = current.bookmark == expected.bookmark && desired.bookmark != expected.bookmark
        if (!applyProgress && !applyBookmark) return@mapNotNull null
        ChapterUpdate(expected.id) {
            if (applyProgress) {
                read = desired.read
                lastPageRead = desired.lastPageRead
            }
            if (applyBookmark) bookmark = desired.bookmark
        }
    }
    if (accepted.isNotEmpty()) updateAll(accepted)
}

internal suspend fun MangaRepository.removeFavoritesIfUnchangedInMemory(snapshots: List<Manga>) {
    val accepted = snapshots.mapNotNull { snapshot ->
        val current = try {
            getMangaById(snapshot.id)
        } catch (_: NoSuchElementException) {
            return@mapNotNull null
        }
        if (snapshot.favoriteAt != null && current.favoriteAt == snapshot.favoriteAt &&
            current.source == snapshot.source && current.url == snapshot.url
        ) {
            MangaUpdate(snapshot.id) { favoriteAt = null }
        } else {
            null
        }
    }
    if (accepted.isNotEmpty()) updateAll(accepted)
}

// Sequential in-memory fixtures only; the production implementation uses one SQL statement.
internal suspend fun MangaRepository.updateFavoriteIfUnchangedInMemory(snapshot: Manga, favoriteAt: Long) {
    val current = try {
        getMangaById(snapshot.id)
    } catch (_: NoSuchElementException) {
        return
    }
    if (current.favoriteAt == snapshot.favoriteAt && current.source == snapshot.source && current.url == snapshot.url) {
        update(MangaUpdate(snapshot.id) { this.favoriteAt = favoriteAt })
    }
}
