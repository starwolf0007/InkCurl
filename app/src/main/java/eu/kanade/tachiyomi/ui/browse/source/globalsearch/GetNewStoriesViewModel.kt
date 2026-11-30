package eu.kanade.tachiyomi.ui.browse.source.globalsearch

import androidx.lifecycle.ViewModel
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.ContributesIntoMap
import dev.zacsweers.metro.Inject
import dev.zacsweers.metro.binding
import dev.zacsweers.metrox.viewmodel.ViewModelKey
import eu.kanade.domain.source.interactor.GetSourceTags
import eu.kanade.domain.source.service.SourcePreferences
import eu.kanade.tachiyomi.extension.ExtensionManager
import eu.kanade.tachiyomi.source.Source
import tachiyomi.domain.manga.interactor.GetManga
import tachiyomi.domain.manga.interactor.NetworkToLocalManga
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
    networkToLocalManga: NetworkToLocalManga,
    getManga: GetManga,
    private val getSourceTags: GetSourceTags,
) : SearchViewModel(
    initialState = State(sourceFilter = SourceFilter.All),
    sourcePreferences = sourcePreferences,
    sourceManager = sourceManager,
    extensionManager = extensionManager,
    networkToLocalManga = networkToLocalManga,
    getManga = getManga,
    preferences = sourcePreferences,
) {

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
}
