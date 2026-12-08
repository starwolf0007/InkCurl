package eu.kanade.tachiyomi.ui.browse.source.globalsearch

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.ContributesIntoMap
import dev.zacsweers.metro.Inject
import dev.zacsweers.metro.binding
import dev.zacsweers.metrox.viewmodel.ViewModelKey
import eu.kanade.domain.source.interactor.GetSourceTags
import eu.kanade.domain.source.service.SourcePreferences
import eu.kanade.tachiyomi.extension.ExtensionManager
import eu.kanade.tachiyomi.source.CatalogueSource
import eu.kanade.tachiyomi.source.Source
import eu.kanade.tachiyomi.util.system.isOnline
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import tachiyomi.domain.history.interactor.GetHistory
import tachiyomi.domain.history.model.HistoryWithRelations
import tachiyomi.domain.manga.interactor.GetFavorites
import tachiyomi.domain.manga.interactor.GetManga
import tachiyomi.domain.manga.interactor.NetworkToLocalManga
import tachiyomi.domain.manga.model.Manga
import tachiyomi.domain.source.service.SourceManager

/**
 * Search VM for the Get New Stories tab. Subclasses [SearchViewModel] (rather than replacing
 * it) so the existing global-search machinery — including INTENT_SEARCH_FILTER deep links,
 * which still land on [GlobalSearchViewModel] — keeps working untouched. Scoping is done by
 * filtering the enabled sources through the shared source-tag system ([GetSourceTags]):
 * All / Manga / Comics chips map to [SourceFilter] cases here.
 */
@Inject
@ViewModelKey
@ContributesIntoMap(AppScope::class, binding = binding<ViewModel>())
class GetNewStoriesViewModel(
    sourcePreferences: SourcePreferences,
    sourceManager: SourceManager,
    extensionManager: ExtensionManager,
    private val materializeTitle: NetworkToLocalManga,
    getManga: GetManga,
    private val getSourceTags: GetSourceTags,
    getHistory: GetHistory,
    private val getFavorites: GetFavorites,
    private val storefrontFeed: StorefrontFeed,
    private val context: Context,
) : SearchViewModel(
    initialState = State(sourceFilter = SourceFilter.All),
    sourcePreferences = sourcePreferences,
    sourceManager = sourceManager,
    extensionManager = extensionManager,
    networkToLocalManga = materializeTitle,
    getManga = getManga,
    preferences = sourcePreferences,
) {

    /**
     * "Jump back in": recently read titles that were sampled but never kept — the
     * discovery screen's bridge to History. Local data only; tapping one opens its
     * details, where Keep lives.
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

    private val storefrontRefresh = MutableStateFlow(0)

    private val sourceSettings = combine(
        sourcePreferences.enabledLanguages.changes(),
        sourcePreferences.disabledSources.changes(),
        sourcePreferences.hideInLibraryItems.changes(),
    ) { languages, disabled, hideOwned -> FeedSettings(languages, disabled, hideOwned) }

    @OptIn(ExperimentalCoroutinesApi::class)
    val storefront: StateFlow<StorefrontState> = combine(
        extensionManager.loadedExtensionsFlow,
        state.map { it.sourceFilter }.distinctUntilChanged(),
        sourceSettings,
        storefrontRefresh,
    ) { extensions, scope, settings, _ ->
        Triple(extensions.flatMap { it.sources }.filterIsInstance<CatalogueSource>(), scope, settings)
    }
        .flatMapLatest { (installed, scope, settings) ->
            flow {
                emit(StorefrontState())
                if (!context.isOnline()) {
                    emit(StorefrontState(loading = false, offline = true))
                    return@flow
                }
                val tags = getSourceTags.await()
                val eligible = installed.asSequence()
                    .filter { it.lang in settings.languages && it.id.toString() !in settings.disabled }
                    .filter {
                        when (scope) {
                            SourceFilter.All -> true
                            SourceFilter.PinnedOnly -> it.id.toString() in pinnedSources
                            SourceFilter.MangaOnly -> it.id in tags.mangaSourceIds
                            SourceFilter.ComicsOnly -> it.id in tags.comicsSourceIds
                        }
                    }
                    .distinctBy { it.id }
                    .sortedWith(compareBy({ it.id.toString() !in pinnedSources }, { it.id }))
                    .take(8)
                    .toList()
                val favorites = getFavorites.await()
                val owned = if (settings.hideOwned) {
                    favorites.mapTo(mutableSetOf()) { it.source to it.url }
                } else {
                    emptySet()
                }
                val popular = storefrontFeed.load(eligible, owned)
                val firstPage = StorefrontState(
                    titles = popular,
                    loading = false,
                    forYou = storefrontForYou(popular, favorites),
                    loadingLatest = eligible.any { it.supportsLatest },
                )
                emit(firstPage)
                if (firstPage.loadingLatest) {
                    // Fetch only sources with a real latest endpoint. Popular is already on screen.
                    val latest = storefrontFeed.load(eligible, owned, latest = true)
                    emit(firstPage.copy(latest = latest, loadingLatest = false))
                }
            }.catch {
                emit(StorefrontState(loading = false))
            }
        }
        .flowOn(Dispatchers.IO)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000, replayExpirationMillis = 0), StorefrontState())

    fun refreshStorefront() = storefrontRefresh.update { it + 1 }

    // Untapped recommendations are not inserted into the reader's database.
    suspend fun openStorefrontTitle(manga: Manga): Manga = materializeTitle(manga)

    private data class FeedSettings(
        val languages: Set<String>,
        val disabled: Set<String>,
        val hideOwned: Boolean,
    )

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

    private companion object {
        const val JUMP_BACK_IN_LIMIT = 8
    }
}
