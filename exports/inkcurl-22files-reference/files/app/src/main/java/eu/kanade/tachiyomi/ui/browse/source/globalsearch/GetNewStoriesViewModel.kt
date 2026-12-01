package eu.kanade.tachiyomi.ui.browse.source.globalsearch

import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.ContributesIntoMap
import dev.zacsweers.metro.Inject
import dev.zacsweers.metro.binding
import dev.zacsweers.metrox.viewmodel.ViewModelKey
import eu.kanade.domain.keep.KeepDownloads
import eu.kanade.domain.manga.interactor.UpdateManga
import eu.kanade.domain.source.interactor.GetEnabledSources
import eu.kanade.domain.source.interactor.GetSourceTags
import eu.kanade.domain.source.service.SourcePreferences
import eu.kanade.domain.track.interactor.AddTracks
import eu.kanade.tachiyomi.extension.ExtensionManager
import eu.kanade.tachiyomi.source.Source
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import mihon.core.metro.AppCoroutineScope
import tachiyomi.core.common.preference.CheckboxState
import tachiyomi.core.common.preference.mapAsCheckboxState
import tachiyomi.domain.category.interactor.GetCategories
import tachiyomi.domain.category.interactor.SetMangaCategories
import tachiyomi.domain.category.model.Category
import tachiyomi.domain.history.interactor.GetHistory
import tachiyomi.domain.history.model.HistoryWithRelations
import tachiyomi.domain.library.service.KeepBehavior
import tachiyomi.domain.library.service.KeepPreferences
import tachiyomi.domain.library.service.LibraryPreferences
import tachiyomi.domain.manga.interactor.GetDuplicateLibraryManga
import tachiyomi.domain.manga.interactor.GetManga
import tachiyomi.domain.manga.interactor.NetworkToLocalManga
import tachiyomi.domain.manga.model.Manga
import tachiyomi.domain.manga.model.MangaWithChapterCount
import tachiyomi.domain.source.service.SourceManager
import java.util.concurrent.ConcurrentHashMap
import kotlin.time.Duration.Companion.seconds
import tachiyomi.domain.source.model.Source as DomainSource

/**
 * Search & discovery VM for the Get New Stories tab. Subclasses [SearchViewModel] (rather than
 * replacing it) so the existing global-search machinery — including INTENT_SEARCH_FILTER deep
 * links, which still land on [GlobalSearchViewModel] — keeps working untouched.
 *
 * Adds:
 * - Real configured sources ([GetEnabledSources] + [GetSourceTags]) scoped by [SourceFilter]
 * - Recently sampled titles ("Jump back in") with direct Keep discoverability
 * - Full Keep flow matching [eu.kanade.tachiyomi.ui.history.HistoryViewModel] (one-time
 *   KeepSheet, duplicate check, category selection, and [KeepDownloads] enforcement).
 */
@Inject
@ViewModelKey
@ContributesIntoMap(AppScope::class, binding = binding<ViewModel>())
class GetNewStoriesViewModel(
    @AppCoroutineScope private val appScope: CoroutineScope,
    sourcePreferences: SourcePreferences,
    private val sourceManager: SourceManager,
    extensionManager: ExtensionManager,
    networkToLocalManga: NetworkToLocalManga,
    private val getManga: GetManga,
    private val getSourceTags: GetSourceTags,
    getEnabledSources: GetEnabledSources,
    getHistory: GetHistory,
    private val getCategories: GetCategories,
    private val setMangaCategories: SetMangaCategories,
    private val getDuplicateLibraryManga: GetDuplicateLibraryManga,
    private val updateManga: UpdateManga,
    private val addTracks: AddTracks,
    private val libraryPreferences: LibraryPreferences,
    private val keepPreferences: KeepPreferences,
    private val keepDownloads: KeepDownloads,
) : SearchViewModel(
    initialState = State(sourceFilter = SourceFilter.All),
    sourcePreferences = sourcePreferences,
    sourceManager = sourceManager,
    extensionManager = extensionManager,
    networkToLocalManga = networkToLocalManga,
    getManga = getManga,
    preferences = sourcePreferences,
) {

    private val _events = Channel<Event>(Channel.UNLIMITED)
    val events: Flow<Event> = _events.receiveAsFlow()

    val keepDialog: StateFlow<KeepDialog?>
        field = MutableStateFlow<KeepDialog?>(null)

    private val coverAspectCache = ConcurrentHashMap<Long, Float>()

    fun learnedCoverAspect(mangaId: Long): Float? = coverAspectCache[mangaId]

    fun onCoverAspectLearned(mangaId: Long, aspect: Float) {
        if (aspect > 0f) {
            coverAspectCache.putIfAbsent(mangaId, aspect)
        }
    }

    /**
     * Real configured sources filtered by the active [SourceFilter] chip, alongside counts for
     * All / Manga / Comics chips so the user can browse sources directly without searching first.
     */
    val discoverySources: StateFlow<DiscoverySourcesState> = combine(
        getEnabledSources.subscribe(),
        getSourceTags.subscribe(),
        state.map { it.sourceFilter }.distinctUntilChanged(),
    ) { enabledSources, tags, filter ->
        GetNewStoriesDiscovery.build(
            enabledSources = enabledSources,
            tags = tags,
            filter = filter,
        )
    }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), DiscoverySourcesState())

    /** Lookup map from source id to domain [DomainSource] for icons in search result headers. */
    val domainSourcesById: StateFlow<Map<Long, DomainSource>> = getEnabledSources.subscribe()
        .map { list -> list.distinctBy { it.id }.associateBy { it.id } }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyMap())

    /**
     * "Jump back in": recently read titles that were sampled but never kept — the
     * discovery screen's bridge to History. Local data only; users can open details
     * or tap Keep directly from the discovery list.
     */
    val jumpBackIn: StateFlow<List<HistoryWithRelations>> = getHistory.subscribe("")
        .map { history ->
            history
                .filterNot { it.coverData.isMangaFavorite }
                .distinctBy { it.mangaId }
                .sortedByDescending { it.readAt }
                .take(JUMP_BACK_IN_LIMIT)
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    override suspend fun getEnabledSources(): List<Source> {
        val tags = getSourceTags.await()
        return super.getEnabledSources()
            .filter { source ->
                when (state.value.sourceFilter) {
                    SourceFilter.All -> true
                    SourceFilter.PinnedOnly -> "${source.id}" in pinnedSources
                    SourceFilter.MangaOnly -> source.id in tags.mangaSourceIds
                    SourceFilter.ComicsOnly -> source.id in tags.comicsSourceIds
                }
            }
    }

    // region Keep flow

    fun keep(mangaId: Long) {
        val behavior = keepPreferences.behaviorFor(mangaId)
        if (behavior != null) {
            performKeep(mangaId, behavior)
        } else {
            viewModelScope.launch {
                val manga = getManga.await(mangaId) ?: return@launch
                if (manga.favorite) return@launch
                keepDialog.update { KeepDialog.Keep(mangaId = mangaId, title = manga.title) }
            }
        }
    }

    fun confirmKeep(mangaId: Long, behavior: KeepBehavior, rememberDefault: Boolean) {
        keepDownloads.recordChoice(mangaId, behavior, rememberDefault)
        keepDialog.update { null }
        performKeep(mangaId, behavior)
    }

    fun dismissKeepDialog() {
        keepDialog.update { null }
    }

    fun showMigrateDialog(target: Manga, current: Manga) {
        keepDialog.update { KeepDialog.Migrate(target = target, current = current) }
    }

    fun addFavorite(manga: Manga) {
        viewModelScope.launch {
            val categories = getUserCategories()
            val defaultCategoryId = libraryPreferences.defaultCategory.get().toLong()
            val defaultCategory = categories.find { it.id == defaultCategoryId }

            when {
                defaultCategory != null -> {
                    val result = updateManga.awaitUpdateFavorite(manga.id, true)
                    if (!result) return@launch
                    setMangaCategories.await(manga.id, listOf(defaultCategory.id))
                    _events.send(Event.Kept(manga.title))
                }
                defaultCategoryId == 0L || categories.isEmpty() -> {
                    val result = updateManga.awaitUpdateFavorite(manga.id, true)
                    if (!result) return@launch
                    setMangaCategories.await(manga.id, emptyList())
                    _events.send(Event.Kept(manga.title))
                }
                else -> showChangeCategoryDialog(manga)
            }

            appScope.launch {
                addTracks.bindEnhancedTrackers(manga, sourceManager.getOrStub(manga.source))
            }
        }
    }

    fun moveMangaToCategoriesAndAddToLibrary(manga: Manga, categories: List<Long>) {
        viewModelScope.launch {
            setMangaCategories.await(manga.id, categories)
            if (!manga.favorite) {
                val updated = updateManga.awaitUpdateFavorite(manga.id, true)
                if (updated) {
                    _events.send(Event.Kept(manga.title))
                }
            }
        }
    }

    private fun performKeep(mangaId: Long, behavior: KeepBehavior) {
        addFavoriteById(mangaId)
        viewModelScope.launch {
            val favorited = withTimeoutOrNull(30.seconds) {
                getManga.subscribe(mangaId)
                    .map { it.favorite }
                    .first { it }
                true
            } ?: false
            if (favorited) {
                keepDownloads.downloadForBehavior(mangaId, behavior)
            }
        }
    }

    private fun addFavoriteById(mangaId: Long) {
        viewModelScope.launch {
            val manga = getManga.await(mangaId) ?: return@launch
            if (manga.favorite) return@launch

            val duplicates = getDuplicateLibraryManga(manga)
            if (duplicates.isNotEmpty()) {
                keepDialog.update { KeepDialog.DuplicateManga(manga, duplicates) }
                return@launch
            }

            addFavorite(manga)
        }
    }

    private suspend fun getUserCategories(): List<Category> {
        return getCategories.await().filterNot { it.isSystemCategory }
    }

    private fun showChangeCategoryDialog(manga: Manga) {
        viewModelScope.launch {
            val categories = getUserCategories()
            val selection = getCategories.await(manga.id).map { it.id }
            keepDialog.update {
                KeepDialog.ChangeCategory(
                    manga = manga,
                    initialSelection = categories.mapAsCheckboxState { it.id in selection },
                )
            }
        }
    }

    // endregion

    @Immutable
    sealed interface KeepDialog {
        data class Keep(val mangaId: Long, val title: String) : KeepDialog
        data class DuplicateManga(val manga: Manga, val duplicates: List<MangaWithChapterCount>) : KeepDialog
        data class ChangeCategory(
            val manga: Manga,
            val initialSelection: List<CheckboxState<Category>>,
        ) : KeepDialog
        data class Migrate(val target: Manga, val current: Manga) : KeepDialog
    }

    sealed interface Event {
        data class Kept(val title: String) : Event
    }

    private companion object {
        const val JUMP_BACK_IN_LIMIT = 8
    }
}
