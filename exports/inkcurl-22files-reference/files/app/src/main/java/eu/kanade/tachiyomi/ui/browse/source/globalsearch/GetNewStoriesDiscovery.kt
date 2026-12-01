package eu.kanade.tachiyomi.ui.browse.source.globalsearch

import androidx.compose.runtime.Immutable
import eu.kanade.domain.source.interactor.SourceTags
import tachiyomi.domain.source.model.Pin
import tachiyomi.domain.source.model.Source
import tachiyomi.source.local.isLocal

@Immutable
data class DiscoverySourceItem(
    val source: Source,
    val isPinned: Boolean,
    val isLocal: Boolean,
    val isManga: Boolean,
    val isComics: Boolean,
)

@Immutable
data class DiscoverySourceCounts(
    val all: Int = 0,
    val manga: Int = 0,
    val comics: Int = 0,
)

@Immutable
data class DiscoverySourcesState(
    val sources: List<DiscoverySourceItem> = emptyList(),
    val counts: DiscoverySourceCounts = DiscoverySourceCounts(),
)

/**
 * Pure filtering and ordering for configured sources shown on Get New Stories.
 * Deduplicates last-used echoes from [eu.kanade.domain.source.interactor.GetEnabledSources],
 * preserves pinned-first ordering, and scopes accurately with [SourceTags] and [SourceFilter].
 */
object GetNewStoriesDiscovery {

    fun build(
        enabledSources: List<Source>,
        tags: SourceTags,
        filter: SourceFilter,
    ): DiscoverySourcesState {
        // GetEnabledSources emits a duplicate entry with isUsedLast = true; deduplicate by id
        // while preserving whether the underlying source is pinned.
        val pinnedIds = enabledSources
            .filter { Pin.Actual in it.pin }
            .mapTo(mutableSetOf()) { it.id }

        val uniqueItems = enabledSources
            .distinctBy { it.id }
            .map { source ->
                DiscoverySourceItem(
                    source = source,
                    isPinned = source.id in pinnedIds,
                    isLocal = source.isLocal(),
                    isManga = source.id in tags.mangaSourceIds,
                    isComics = source.id in tags.comicsSourceIds,
                )
            }
            .sortedWith(
                compareBy<DiscoverySourceItem>(
                    { !it.isPinned },
                    { !it.isLocal },
                    { it.source.name.lowercase() },
                    { it.source.lang.lowercase() },
                ),
            )

        val counts = DiscoverySourceCounts(
            all = uniqueItems.size,
            manga = uniqueItems.count { it.isManga },
            comics = uniqueItems.count { it.isComics },
        )

        val filtered = when (filter) {
            SourceFilter.All -> uniqueItems
            SourceFilter.PinnedOnly -> uniqueItems.filter { it.isPinned }
            SourceFilter.MangaOnly -> uniqueItems.filter { it.isManga }
            SourceFilter.ComicsOnly -> uniqueItems.filter { it.isComics }
        }

        return DiscoverySourcesState(
            sources = filtered,
            counts = counts,
        )
    }
}
