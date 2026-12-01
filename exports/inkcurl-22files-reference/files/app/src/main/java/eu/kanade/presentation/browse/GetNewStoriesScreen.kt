package eu.kanade.presentation.browse

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import eu.kanade.presentation.browse.components.SourceIcon
import eu.kanade.presentation.manga.components.COVER_PLACEHOLDER_ASPECT
import eu.kanade.presentation.manga.components.MangaCoverNatural
import eu.kanade.presentation.theme.InkCurlEmptyPanel
import eu.kanade.presentation.theme.InkCurlFilterChip
import eu.kanade.presentation.theme.InkCurlProgressBar
import eu.kanade.presentation.theme.InkCurlRadius
import eu.kanade.presentation.theme.InkCurlSectionHeader
import eu.kanade.presentation.theme.InkCurlSkeletonBlock
import eu.kanade.presentation.theme.InkCurlSpacing
import eu.kanade.presentation.theme.InkCurlTypography
import eu.kanade.presentation.theme.TachiyomiPreviewTheme
import eu.kanade.presentation.theme.coverHairline
import eu.kanade.presentation.theme.inkCurl
import eu.kanade.presentation.theme.matteCard
import eu.kanade.presentation.util.AdaptiveWindowLayout
import eu.kanade.presentation.util.FoldPosture
import eu.kanade.presentation.util.formatChapterNumber
import eu.kanade.tachiyomi.source.Source
import eu.kanade.tachiyomi.ui.browse.source.globalsearch.DiscoverySourceCounts
import eu.kanade.tachiyomi.ui.browse.source.globalsearch.DiscoverySourceItem
import eu.kanade.tachiyomi.ui.browse.source.globalsearch.DiscoverySourcesState
import eu.kanade.tachiyomi.ui.browse.source.globalsearch.SearchItemResult
import eu.kanade.tachiyomi.ui.browse.source.globalsearch.SearchViewModel
import eu.kanade.tachiyomi.ui.browse.source.globalsearch.SourceFilter
import eu.kanade.tachiyomi.util.lang.toTimestampString
import eu.kanade.tachiyomi.util.system.LocaleHelper
import mihon.icons.materialsymbols.MaterialSymbols
import mihon.icons.materialsymbols.automirroredrounded.ArrowForward
import mihon.icons.materialsymbols.rounded.BookmarkAdd
import mihon.icons.materialsymbols.rounded.Check
import mihon.icons.materialsymbols.rounded.Close
import mihon.icons.materialsymbols.rounded.Error
import mihon.icons.materialsymbols.rounded.Explore
import mihon.icons.materialsymbols.rounded.Refresh
import mihon.icons.materialsymbols.rounded.Search
import mihon.icons.materialsymbols.roundedfilled.PushPin
import tachiyomi.domain.history.model.HistoryWithRelations
import tachiyomi.domain.manga.model.Manga
import tachiyomi.domain.manga.model.asMangaCover
import tachiyomi.i18n.MR
import tachiyomi.presentation.core.i18n.stringResource
import java.util.Date
import tachiyomi.domain.manga.model.MangaCover as MangaCoverModel
import tachiyomi.domain.source.model.Source as DomainSource

/**
 * Redesigned adaptive Get New Stories screen over real configured local & extension sources.
 *
 * - Recessed matte search field + live source-search progress + "With results" toggle
 * - All / Manga / Comics scope chips displaying real configured source counts
 * - Discovery landing (before searching): browsable "Your sources" directory + "Jump back in"
 *   list of recently sampled titles with direct, one-tap Keep discoverability
 *   - Single calm column on Compact / Razr Fold outer screen
 *   - Balanced two-pane layout on Medium / Expanded / Book posture (respecting fold crease)
 * - Search results: natural-ratio cover cards with direct Keep / Kept pills, matte loading
 *   skeletons, clear empty states, and per-source Retry error cards.
 */
@Composable
fun GetNewStoriesScreen(
    state: SearchViewModel.State,
    discoverySources: DiscoverySourcesState,
    domainSourcesById: Map<Long, DomainSource>,
    jumpBackIn: List<HistoryWithRelations>,
    contentPadding: PaddingValues,
    adaptiveLayout: AdaptiveWindowLayout,
    discoveryListState: LazyListState = rememberLazyListState(),
    resultsListState: LazyListState = rememberLazyListState(),
    onChangeSearchQuery: (String?) -> Unit,
    onSearch: () -> Unit,
    onClearSearch: () -> Unit,
    onChangeSearchFilter: (SourceFilter) -> Unit,
    onToggleOnlyResults: () -> Unit,
    onRetrySource: (Source) -> Unit,
    getManga: @Composable (Manga) -> State<Manga>,
    onClickSource: (Source) -> Unit,
    onClickDiscoverySource: (Long) -> Unit,
    onOpenSourcesTab: () -> Unit,
    onClickItem: (Manga) -> Unit,
    onLongClickItem: (Manga) -> Unit,
    onClickKeepManga: (Long) -> Unit,
    onClickJumpBackIn: (Long) -> Unit,
    getLearnedAspect: (Long) -> Float?,
    onAspectLearned: (Long, Float) -> Unit,
) {
    val palette = MaterialTheme.inkCurl
    val horizontalPadding = adaptiveLayout.horizontalPadding
    val hasActiveSearch = state.items.isNotEmpty()

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(palette.canvas)
            .padding(
                top = contentPadding.calculateTopPadding(),
                start = contentPadding.calculateStartPadding(LocalLayoutDirection.current),
                end = contentPadding.calculateEndPadding(LocalLayoutDirection.current),
            ),
    ) {
        SearchControlHeader(
            searchQuery = state.searchQuery,
            sourceFilter = state.sourceFilter,
            counts = discoverySources.counts,
            hasActiveSearch = hasActiveSearch,
            progress = state.progress,
            total = state.total,
            onlyShowHasResults = state.onlyShowHasResults,
            horizontalPadding = horizontalPadding,
            onChangeSearchQuery = onChangeSearchQuery,
            onSearch = onSearch,
            onClearSearch = onClearSearch,
            onChangeSearchFilter = onChangeSearchFilter,
            onToggleOnlyResults = onToggleOnlyResults,
        )

        if (!hasActiveSearch) {
            DiscoveryBody(
                sources = discoverySources.sources,
                sourceFilter = state.sourceFilter,
                jumpBackIn = jumpBackIn,
                adaptiveLayout = adaptiveLayout,
                bottomPadding = contentPadding.calculateBottomPadding(),
                listState = discoveryListState,
                onClickSourceId = onClickDiscoverySource,
                onResetFilterToAll = { onChangeSearchFilter(SourceFilter.All) },
                onOpenSourcesTab = onOpenSourcesTab,
                onClickJumpBackIn = onClickJumpBackIn,
                onClickKeep = onClickKeepManga,
                getLearnedAspect = getLearnedAspect,
                onAspectLearned = onAspectLearned,
            )
        } else {
            SearchResultsBody(
                state = state,
                domainSourcesById = domainSourcesById,
                adaptiveLayout = adaptiveLayout,
                bottomPadding = contentPadding.calculateBottomPadding(),
                listState = resultsListState,
                getManga = getManga,
                onClickSource = onClickSource,
                onRetrySource = onRetrySource,
                onClickItem = onClickItem,
                onLongClickItem = onLongClickItem,
                onClickKeepManga = onClickKeepManga,
                onClearSearch = onClearSearch,
                onResetFilterToAll = { onChangeSearchFilter(SourceFilter.All) },
                getLearnedAspect = getLearnedAspect,
                onAspectLearned = onAspectLearned,
            )
        }
    }
}

@Composable
private fun SearchControlHeader(
    searchQuery: String?,
    sourceFilter: SourceFilter,
    counts: DiscoverySourceCounts,
    hasActiveSearch: Boolean,
    progress: Int,
    total: Int,
    onlyShowHasResults: Boolean,
    horizontalPadding: androidx.compose.ui.unit.Dp,
    onChangeSearchQuery: (String?) -> Unit,
    onSearch: () -> Unit,
    onClearSearch: () -> Unit,
    onChangeSearchFilter: (SourceFilter) -> Unit,
    onToggleOnlyResults: () -> Unit,
) {
    val palette = MaterialTheme.inkCurl

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = horizontalPadding, vertical = InkCurlSpacing.Sm),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        OutlinedTextField(
            value = searchQuery ?: "",
            onValueChange = { value ->
                onChangeSearchQuery(value)
                if (value.isEmpty() && hasActiveSearch) {
                    onClearSearch()
                }
            },
            modifier = Modifier.fillMaxWidth(),
            placeholder = {
                Text(
                    text = stringResource(MR.strings.action_global_search_hint),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            },
            leadingIcon = {
                Icon(
                    imageVector = MaterialSymbols.Rounded.Search,
                    contentDescription = null,
                    tint = palette.inkSecondary,
                )
            },
            trailingIcon = if (!searchQuery.isNullOrEmpty() || hasActiveSearch) {
                {
                    IconButton(onClick = onClearSearch) {
                        Icon(
                            imageVector = MaterialSymbols.Rounded.Close,
                            contentDescription = stringResource(MR.strings.get_new_stories_clear_search),
                            tint = palette.inkSecondary,
                        )
                    }
                }
            } else {
                null
            },
            singleLine = true,
            shape = InkCurlRadius.SearchField,
            colors = OutlinedTextFieldDefaults.colors(
                unfocusedContainerColor = palette.recessedSurface,
                focusedContainerColor = palette.elevatedSurface,
                unfocusedBorderColor = palette.hairline,
                focusedBorderColor = MaterialTheme.colorScheme.primary,
            ),
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(onSearch = { onSearch() }),
        )

        val scopeRes = when (sourceFilter) {
            SourceFilter.MangaOnly -> MR.strings.get_new_stories_scope_manga
            SourceFilter.ComicsOnly -> MR.strings.get_new_stories_scope_comics
            else -> MR.strings.get_new_stories_scope_all
        }

        val statusText = when {
            hasActiveSearch && total > 0 && progress < total -> {
                stringResource(MR.strings.get_new_stories_searching_progress, progress, total)
            }
            hasActiveSearch && total > 0 -> {
                stringResource(MR.strings.get_new_stories_searched_count, total)
            }
            else -> stringResource(scopeRes)
        }

        Text(
            text = statusText,
            style = MaterialTheme.typography.bodySmall,
            color = palette.inkSecondary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )

        if (hasActiveSearch && total > 0 && progress < total) {
            InkCurlProgressBar(
                progress = progress.toFloat() / total.toFloat(),
                height = 3.dp,
            )
        }

        LazyRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            item(key = "filter_all") {
                InkCurlFilterChip(
                    selected = sourceFilter == SourceFilter.All,
                    onClick = { onChangeSearchFilter(SourceFilter.All) },
                    label = stringResource(MR.strings.all),
                    count = counts.all.takeIf { it > 0 },
                )
            }
            item(key = "filter_manga") {
                InkCurlFilterChip(
                    selected = sourceFilter == SourceFilter.MangaOnly,
                    onClick = { onChangeSearchFilter(SourceFilter.MangaOnly) },
                    label = stringResource(MR.strings.label_manga),
                    count = counts.manga.takeIf { it > 0 },
                )
            }
            item(key = "filter_comics") {
                InkCurlFilterChip(
                    selected = sourceFilter == SourceFilter.ComicsOnly,
                    onClick = { onChangeSearchFilter(SourceFilter.ComicsOnly) },
                    label = stringResource(MR.strings.label_comics),
                    count = counts.comics.takeIf { it > 0 },
                )
            }
            if (hasActiveSearch) {
                item(key = "filter_results_only") {
                    InkCurlFilterChip(
                        selected = onlyShowHasResults,
                        onClick = onToggleOnlyResults,
                        label = stringResource(MR.strings.get_new_stories_results_only),
                    )
                }
            }
        }
    }
}

@Composable
private fun DiscoveryBody(
    sources: List<DiscoverySourceItem>,
    sourceFilter: SourceFilter,
    jumpBackIn: List<HistoryWithRelations>,
    adaptiveLayout: AdaptiveWindowLayout,
    bottomPadding: androidx.compose.ui.unit.Dp,
    listState: LazyListState,
    onClickSourceId: (Long) -> Unit,
    onResetFilterToAll: () -> Unit,
    onOpenSourcesTab: () -> Unit,
    onClickJumpBackIn: (Long) -> Unit,
    onClickKeep: (Long) -> Unit,
    getLearnedAspect: (Long) -> Float?,
    onAspectLearned: (Long, Float) -> Unit,
) {
    val horizontalPadding = adaptiveLayout.horizontalPadding

    if (adaptiveLayout.supportsTwoPane) {
        val jumpListState = rememberLazyListState()
        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = horizontalPadding),
            horizontalArrangement = Arrangement.spacedBy(adaptiveLayout.paneGapDp.dp),
        ) {
            // Left pane: Configured Sources browser
            LazyColumn(
                state = listState,
                modifier = Modifier
                    .weight(1.1f)
                    .fillMaxSize(),
                contentPadding = PaddingValues(top = 8.dp, bottom = bottomPadding + 20.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                item(key = "sources_header") {
                    InkCurlSectionHeader(
                        title = stringResource(MR.strings.get_new_stories_sources_header),
                        count = sources.size,
                        trailing = {
                            TextButton(onClick = onOpenSourcesTab) {
                                Text(text = stringResource(MR.strings.get_new_stories_open_sources))
                            }
                        },
                    )
                }
                if (sources.isEmpty()) {
                    item(key = "sources_empty") {
                        SourcesEmptyCard(
                            sourceFilter = sourceFilter,
                            onResetFilterToAll = onResetFilterToAll,
                            onOpenSourcesTab = onOpenSourcesTab,
                        )
                    }
                } else {
                    items(sources, key = { "src_${it.source.id}" }) { item ->
                        DiscoverySourceCard(
                            item = item,
                            onClick = { onClickSourceId(item.source.id) },
                        )
                    }
                }
            }

            // Right pane: Jump Back In (recently sampled titles with direct Keep)
            LazyColumn(
                state = jumpListState,
                modifier = Modifier
                    .weight(0.9f)
                    .fillMaxSize(),
                contentPadding = PaddingValues(top = 8.dp, bottom = bottomPadding + 20.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                item(key = "jump_header") {
                    InkCurlSectionHeader(
                        title = stringResource(MR.strings.label_jump_back_in),
                        count = jumpBackIn.size.takeIf { it > 0 },
                    )
                }
                if (jumpBackIn.isEmpty()) {
                    item(key = "jump_empty") {
                        InkCurlEmptyPanel(
                            title = stringResource(MR.strings.label_jump_back_in),
                            detail = stringResource(MR.strings.get_new_stories_jump_back_empty),
                        )
                    }
                } else {
                    items(jumpBackIn, key = { "jump_${it.mangaId}" }) { entry ->
                        JumpBackInCard(
                            entry = entry,
                            learnedAspect = getLearnedAspect(entry.mangaId),
                            onAspectLearned = { onAspectLearned(entry.mangaId, it) },
                            onClick = { onClickJumpBackIn(entry.mangaId) },
                            onClickKeep = { onClickKeep(entry.mangaId) },
                        )
                    }
                }
            }
        }
    } else {
        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(
                start = horizontalPadding,
                end = horizontalPadding,
                top = 6.dp,
                bottom = bottomPadding + 20.dp,
            ),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            if (jumpBackIn.isNotEmpty()) {
                item(key = "jump_header") {
                    InkCurlSectionHeader(
                        title = stringResource(MR.strings.label_jump_back_in),
                        count = jumpBackIn.size,
                        modifier = Modifier.padding(top = 2.dp),
                    )
                }
                items(jumpBackIn, key = { "jump_${it.mangaId}" }) { entry ->
                    JumpBackInCard(
                        entry = entry,
                        learnedAspect = getLearnedAspect(entry.mangaId),
                        onAspectLearned = { onAspectLearned(entry.mangaId, it) },
                        onClick = { onClickJumpBackIn(entry.mangaId) },
                        onClickKeep = { onClickKeep(entry.mangaId) },
                    )
                }
                item(key = "discovery_divider") {
                    HorizontalDivider(
                        color = MaterialTheme.inkCurl.hairline,
                        modifier = Modifier.padding(vertical = 6.dp),
                    )
                }
            } else {
                item(key = "discovery_hint") {
                    Text(
                        text = stringResource(MR.strings.get_new_stories_discovery_hint),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.inkCurl.inkSecondary,
                        modifier = Modifier.padding(vertical = 4.dp),
                    )
                }
            }

            item(key = "sources_header") {
                InkCurlSectionHeader(
                    title = stringResource(MR.strings.get_new_stories_sources_header),
                    count = sources.size,
                    trailing = {
                        TextButton(onClick = onOpenSourcesTab) {
                            Text(text = stringResource(MR.strings.get_new_stories_open_sources))
                        }
                    },
                )
            }

            if (sources.isEmpty()) {
                item(key = "sources_empty") {
                    SourcesEmptyCard(
                        sourceFilter = sourceFilter,
                        onResetFilterToAll = onResetFilterToAll,
                        onOpenSourcesTab = onOpenSourcesTab,
                    )
                }
            } else {
                items(sources, key = { "src_${it.source.id}" }) { item ->
                    DiscoverySourceCard(
                        item = item,
                        onClick = { onClickSourceId(item.source.id) },
                    )
                }
            }
        }
    }
}

@Composable
private fun DiscoverySourceCard(
    item: DiscoverySourceItem,
    onClick: () -> Unit,
) {
    val palette = MaterialTheme.inkCurl
    val languageLabel = remember(item.source.lang) {
        if (item.source.lang.isEmpty()) "" else LocaleHelper.getLocalizedDisplayName(item.source.lang)
    }
    val typeLabel = when {
        item.isLocal -> stringResource(MR.strings.local_source)
        item.isManga && item.isComics -> {
            "${stringResource(MR.strings.label_manga)} · ${stringResource(MR.strings.label_comics)}"
        }
        item.isManga -> stringResource(MR.strings.label_manga)
        item.isComics -> stringResource(MR.strings.label_comics)
        else -> null
    }
    val subtitle = listOfNotNull(
        languageLabel.takeIf { it.isNotBlank() },
        typeLabel,
    ).joinToString(" · ")

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .matteCard(shape = InkCurlRadius.Card)
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        SourceIcon(
            source = item.source,
            modifier = Modifier
                .size(38.dp)
                .clip(InkCurlRadius.Cover),
        )
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text(
                    text = item.source.name,
                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                    color = palette.inkPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                if (item.isPinned) {
                    Icon(
                        imageVector = MaterialSymbols.RoundedFilled.PushPin,
                        contentDescription = stringResource(MR.strings.get_new_stories_pinned_badge),
                        tint = palette.inkMuted,
                        modifier = Modifier.size(14.dp),
                    )
                }
            }
            if (subtitle.isNotEmpty()) {
                Text(
                    text = subtitle,
                    style = InkCurlTypography.cardMeta,
                    color = palette.inkSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        Icon(
            imageVector = MaterialSymbols.AutoMirroredRounded.ArrowForward,
            contentDescription = null,
            tint = palette.inkMuted,
            modifier = Modifier.size(20.dp),
        )
    }
}

@Composable
private fun SourcesEmptyCard(
    sourceFilter: SourceFilter,
    onResetFilterToAll: () -> Unit,
    onOpenSourcesTab: () -> Unit,
) {
    InkCurlEmptyPanel(
        title = stringResource(MR.strings.get_new_stories_sources_empty),
        detail = stringResource(MR.strings.get_new_stories_sources_empty_hint),
        icon = {
            Icon(
                imageVector = MaterialSymbols.Rounded.Explore,
                contentDescription = null,
                tint = MaterialTheme.inkCurl.inkSecondary,
            )
        },
        action = {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (sourceFilter != SourceFilter.All) {
                    Button(onClick = onResetFilterToAll) {
                        Text(text = stringResource(MR.strings.all))
                    }
                }
                OutlinedButton(onClick = onOpenSourcesTab) {
                    Text(text = stringResource(MR.strings.get_new_stories_open_sources))
                }
            }
        },
    )
}

@Composable
private fun JumpBackInCard(
    entry: HistoryWithRelations,
    learnedAspect: Float?,
    onAspectLearned: (Float) -> Unit,
    onClick: () -> Unit,
    onClickKeep: () -> Unit,
) {
    val palette = MaterialTheme.inkCurl
    var aspect by remember(entry.mangaId) {
        mutableFloatStateOf(learnedAspect ?: COVER_PLACEHOLDER_ASPECT)
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .matteCard(shape = InkCurlRadius.Card, elevated = true)
            .clickable(onClick = onClick)
            .padding(12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        MangaCoverNatural(
            data = entry.coverData,
            aspectRatio = aspect.coerceIn(0.55f, 1.0f),
            shape = InkCurlRadius.Cover,
            modifier = Modifier
                .width(54.dp)
                .coverHairline(InkCurlRadius.Cover),
            onAspectLearned = if (learnedAspect == null) {
                { learned ->
                    aspect = learned
                    onAspectLearned(learned)
                }
            } else {
                null
            },
        )
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(3.dp),
        ) {
            Text(
                text = entry.title,
                style = InkCurlTypography.cardTitle,
                color = palette.inkPrimary,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            val readAt = remember(entry.readAt) { entry.readAt?.toTimestampString() ?: "" }
            Text(
                text = if (entry.chapterNumber > -1) {
                    stringResource(
                        MR.strings.recent_manga_time,
                        formatChapterNumber(entry.chapterNumber),
                        readAt,
                    )
                } else {
                    stringResource(MR.strings.history_opened_time, readAt)
                },
                style = InkCurlTypography.cardMeta,
                color = palette.inkSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        KeepActionPill(
            isKept = entry.coverData.isMangaFavorite,
            onClick = onClickKeep,
        )
    }
}

@Composable
private fun SearchResultsBody(
    state: SearchViewModel.State,
    domainSourcesById: Map<Long, DomainSource>,
    adaptiveLayout: AdaptiveWindowLayout,
    bottomPadding: androidx.compose.ui.unit.Dp,
    listState: LazyListState,
    getManga: @Composable (Manga) -> State<Manga>,
    onClickSource: (Source) -> Unit,
    onRetrySource: (Source) -> Unit,
    onClickItem: (Manga) -> Unit,
    onLongClickItem: (Manga) -> Unit,
    onClickKeepManga: (Long) -> Unit,
    onClearSearch: () -> Unit,
    onResetFilterToAll: () -> Unit,
    getLearnedAspect: (Long) -> Float?,
    onAspectLearned: (Long, Float) -> Unit,
) {
    val visibleItems = state.filteredItems
    val horizontalPadding = adaptiveLayout.horizontalPadding
    val isFinished = state.total > 0 && state.progress >= state.total

    if (visibleItems.isEmpty() && isFinished) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = horizontalPadding, vertical = 16.dp),
        ) {
            InkCurlEmptyPanel(
                title = stringResource(MR.strings.get_new_stories_no_matches_title),
                detail = stringResource(MR.strings.get_new_stories_no_matches_detail),
                action = {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (state.sourceFilter != SourceFilter.All) {
                            Button(onClick = onResetFilterToAll) {
                                Text(text = stringResource(MR.strings.all))
                            }
                        }
                        OutlinedButton(onClick = onClearSearch) {
                            Text(text = stringResource(MR.strings.get_new_stories_clear_search))
                        }
                    }
                },
            )
        }
        return
    }

    LazyColumn(
        state = listState,
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(
            start = horizontalPadding,
            end = horizontalPadding,
            top = 6.dp,
            bottom = bottomPadding + 20.dp,
        ),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        visibleItems.forEach { (source, result) ->
            item(key = source.id) {
                SearchSourceResultCard(
                    source = source,
                    domainSource = domainSourcesById[source.id],
                    result = result,
                    cardWidthDp = adaptiveLayout.searchResultCardWidthDp,
                    getManga = getManga,
                    onClickSource = { onClickSource(source) },
                    onRetry = { onRetrySource(source) },
                    onClickItem = onClickItem,
                    onLongClickItem = onLongClickItem,
                    onClickKeepManga = onClickKeepManga,
                    getLearnedAspect = getLearnedAspect,
                    onAspectLearned = onAspectLearned,
                    modifier = Modifier.animateItem(),
                )
            }
        }
    }
}

@Composable
private fun SearchSourceResultCard(
    source: Source,
    domainSource: DomainSource?,
    result: SearchItemResult,
    cardWidthDp: Int,
    getManga: @Composable (Manga) -> State<Manga>,
    onClickSource: () -> Unit,
    onRetry: () -> Unit,
    onClickItem: (Manga) -> Unit,
    onLongClickItem: (Manga) -> Unit,
    onClickKeepManga: (Long) -> Unit,
    getLearnedAspect: (Long) -> Float?,
    onAspectLearned: (Long, Float) -> Unit,
    modifier: Modifier = Modifier,
) {
    val palette = MaterialTheme.inkCurl
    val languageLabel = remember(source.lang) {
        LocaleHelper.getLocalizedDisplayName(source.lang)
    }
    val resultCount = (result as? SearchItemResult.Success)?.result?.size

    Column(
        modifier = modifier
            .fillMaxWidth()
            .matteCard(shape = InkCurlRadius.Card)
            .padding(vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable(onClick = onClickSource)
                .padding(horizontal = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            if (domainSource != null) {
                SourceIcon(
                    source = domainSource,
                    modifier = Modifier
                        .size(30.dp)
                        .clip(InkCurlRadius.Cover),
                )
            }
            Column(modifier = Modifier.weight(1f)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(
                        text = source.name,
                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                        color = palette.inkPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    if (resultCount != null) {
                        Surface(
                            shape = InkCurlRadius.Pill,
                            color = palette.recessedSurface,
                        ) {
                            Text(
                                text = resultCount.toString(),
                                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                                color = palette.inkSecondary,
                                modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp),
                            )
                        }
                    }
                }
                if (languageLabel.isNotBlank()) {
                    Text(
                        text = languageLabel,
                        style = InkCurlTypography.cardMeta,
                        color = palette.inkSecondary,
                        maxLines = 1,
                    )
                }
            }
            TextButton(
                onClick = onClickSource,
                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
            ) {
                Text(
                    text = stringResource(MR.strings.get_new_stories_browse_source),
                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Medium),
                )
                Spacer(modifier = Modifier.width(4.dp))
                Icon(
                    imageVector = MaterialSymbols.AutoMirroredRounded.ArrowForward,
                    contentDescription = null,
                    modifier = Modifier.size(16.dp),
                )
            }
        }

        when (result) {
            SearchItemResult.Loading -> {
                SearchLoadingSkeletonRow(cardWidthDp = cardWidthDp)
            }
            is SearchItemResult.Success -> {
                if (result.result.isEmpty()) {
                    Text(
                        text = stringResource(MR.strings.no_results_found),
                        style = MaterialTheme.typography.bodyMedium,
                        color = palette.inkSecondary,
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 4.dp),
                    )
                } else {
                    LazyRow(
                        contentPadding = PaddingValues(horizontal = 14.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        items(result.result, key = { it.id }) { item ->
                            val liveManga by getManga(item)
                            SearchStoryCard(
                                manga = liveManga,
                                cardWidthDp = cardWidthDp,
                                learnedAspect = getLearnedAspect(liveManga.id),
                                onAspectLearned = { onAspectLearned(liveManga.id, it) },
                                onClick = { onClickItem(liveManga) },
                                onLongClick = { onLongClickItem(liveManga) },
                                onClickKeep = {
                                    if (liveManga.favorite) {
                                        onClickItem(liveManga)
                                    } else {
                                        onClickKeepManga(liveManga.id)
                                    }
                                },
                            )
                        }
                    }
                }
            }
            is SearchItemResult.Error -> {
                SearchErrorRow(
                    message = result.throwable.message,
                    onRetry = onRetry,
                )
            }
        }
    }
}

@Composable
private fun SearchStoryCard(
    manga: Manga,
    cardWidthDp: Int,
    learnedAspect: Float?,
    onAspectLearned: (Float) -> Unit,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    onClickKeep: () -> Unit,
) {
    val palette = MaterialTheme.inkCurl
    var aspect by remember(manga.id) {
        mutableFloatStateOf(learnedAspect ?: COVER_PLACEHOLDER_ASPECT)
    }

    Column(
        modifier = Modifier
            .width(cardWidthDp.dp)
            .clip(InkCurlRadius.Chip)
            .combinedClickable(onClick = onClick, onLongClick = onLongClick),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        MangaCoverNatural(
            data = manga.asMangaCover(),
            aspectRatio = aspect.coerceIn(0.55f, 1.1f),
            shape = InkCurlRadius.Cover,
            modifier = Modifier
                .fillMaxWidth()
                .coverHairline(InkCurlRadius.Cover),
            onAspectLearned = if (learnedAspect == null) {
                { learned ->
                    aspect = learned
                    onAspectLearned(learned)
                }
            } else {
                null
            },
        )
        Text(
            text = manga.title,
            style = InkCurlTypography.cardTitle,
            color = palette.inkPrimary,
            maxLines = 2,
            minLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        KeepActionPill(
            isKept = manga.favorite,
            onClick = onClickKeep,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

/**
 * Unmistakable, tactile Keep CTA placed directly on discovery & search items so users
 * can keep a story in one tap without hunting inside menus or detail screens.
 */
@Composable
private fun KeepActionPill(
    isKept: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val palette = MaterialTheme.inkCurl
    Surface(
        onClick = onClick,
        modifier = modifier.heightIn(min = 34.dp),
        shape = InkCurlRadius.Pill,
        color = if (isKept) palette.accentSoftContainer else palette.elevatedSurface,
        contentColor = if (isKept) palette.accentSoftContent else palette.inkPrimary,
        border = if (isKept) null else BorderStroke(1.dp, palette.hairline),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp, Alignment.CenterHorizontally),
        ) {
            Icon(
                imageVector = if (isKept) {
                    MaterialSymbols.Rounded.Check
                } else {
                    MaterialSymbols.Rounded.BookmarkAdd
                },
                contentDescription = null,
                modifier = Modifier.size(15.dp),
            )
            Text(
                text = stringResource(if (isKept) MR.strings.action_kept else MR.strings.action_keep),
                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                maxLines = 1,
            )
        }
    }
}

@Composable
private fun SearchLoadingSkeletonRow(cardWidthDp: Int) {
    LazyRow(
        contentPadding = PaddingValues(horizontal = 14.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        userScrollEnabled = false,
    ) {
        items(4) {
            Column(
                modifier = Modifier.width(cardWidthDp.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                InkCurlSkeletonBlock(
                    modifier = Modifier
                        .fillMaxWidth()
                        .aspectRatio(COVER_PLACEHOLDER_ASPECT),
                    shape = InkCurlRadius.Cover,
                )
                InkCurlSkeletonBlock(
                    modifier = Modifier
                        .fillMaxWidth(0.86f)
                        .height(14.dp),
                    shape = RoundedCornerShape(4.dp),
                )
                InkCurlSkeletonBlock(
                    modifier = Modifier
                        .fillMaxWidth(0.55f)
                        .height(12.dp),
                    shape = RoundedCornerShape(4.dp),
                )
            }
        }
    }
}

@Composable
private fun SearchErrorRow(
    message: String?,
    onRetry: () -> Unit,
) {
    val palette = MaterialTheme.inkCurl
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 14.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Icon(
            imageVector = MaterialSymbols.Rounded.Error,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.error,
            modifier = Modifier.size(20.dp),
        )
        Text(
            text = message?.takeIf { it.isNotBlank() } ?: stringResource(MR.strings.unknown_error),
            style = MaterialTheme.typography.bodySmall,
            color = palette.inkSecondary,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        OutlinedButton(
            onClick = onRetry,
            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
        ) {
            Icon(
                imageVector = MaterialSymbols.Rounded.Refresh,
                contentDescription = null,
                modifier = Modifier.size(16.dp),
            )
            Spacer(modifier = Modifier.width(4.dp))
            Text(text = stringResource(MR.strings.get_new_stories_retry))
        }
    }
}

// --- Sample Preview Fixtures (Preview-Only, never used in production) ---

private fun previewDiscoverySources(): DiscoverySourcesState {
    val sources = listOf(
        DiscoverySourceItem(
            source = DomainSource(1L, "en", "MangaDex (Sample)", supportsLatest = true, isStub = false),
            isPinned = true,
            isLocal = false,
            isManga = true,
            isComics = false,
        ),
        DiscoverySourceItem(
            source = DomainSource(2L, "en", "ComicExtra (Sample)", supportsLatest = true, isStub = false),
            isPinned = true,
            isLocal = false,
            isManga = false,
            isComics = true,
        ),
        DiscoverySourceItem(
            source = DomainSource(3L, "en", "Local source (Sample)", supportsLatest = false, isStub = false),
            isPinned = false,
            isLocal = true,
            isManga = false,
            isComics = false,
        ),
    )
    return DiscoverySourcesState(
        sources = sources,
        counts = DiscoverySourceCounts(all = 3, manga = 1, comics = 1),
    )
}

private fun previewJumpBackIn(): List<HistoryWithRelations> {
    val now = Date()
    return listOf(
        HistoryWithRelations(
            id = 11L,
            chapterId = 201L,
            mangaId = 21L,
            title = "Frieren: Beyond Journey's End (Sample)",
            chapterNumber = 2.0,
            readAt = now,
            readDuration = 120_000L,
            coverData = MangaCoverModel(21L, 1L, false, null, 0L),
        ),
        HistoryWithRelations(
            id = 12L,
            chapterId = 202L,
            mangaId = 22L,
            title = "Saga Issue #1 (Sample)",
            chapterNumber = 1.0,
            readAt = now,
            readDuration = 90_000L,
            coverData = MangaCoverModel(22L, 2L, false, null, 0L),
        ),
    )
}

@Preview(name = "Get New Stories Razr Outer Light (Sample)", widthDp = 360, heightDp = 780)
@Preview(
    name = "Get New Stories Razr Outer Dark (Sample)",
    widthDp = 360,
    heightDp = 780,
    uiMode = android.content.res.Configuration.UI_MODE_NIGHT_YES,
)
@Composable
private fun GetNewStoriesCompactPreview() {
    TachiyomiPreviewTheme {
        GetNewStoriesScreen(
            state = SearchViewModel.State(sourceFilter = SourceFilter.All),
            discoverySources = previewDiscoverySources(),
            domainSourcesById = emptyMap(),
            jumpBackIn = previewJumpBackIn(),
            contentPadding = PaddingValues(0.dp),
            adaptiveLayout = AdaptiveWindowLayout.fromDimensions(360, 780),
            onChangeSearchQuery = {},
            onSearch = {},
            onClearSearch = {},
            onChangeSearchFilter = {},
            onToggleOnlyResults = {},
            onRetrySource = {},
            getManga = { remember(it) { mutableStateOf(it) } },
            onClickSource = {},
            onClickDiscoverySource = {},
            onOpenSourcesTab = {},
            onClickItem = {},
            onLongClickItem = {},
            onClickKeepManga = {},
            onClickJumpBackIn = {},
            getLearnedAspect = { null },
            onAspectLearned = { _, _ -> },
        )
    }
}

@Preview(name = "Get New Stories Razr Inner Book Light (Sample)", widthDp = 780, heightDp = 820)
@Preview(
    name = "Get New Stories NXTPAPER Tablet Dark (Sample)",
    widthDp = 1120,
    heightDp = 800,
    uiMode = android.content.res.Configuration.UI_MODE_NIGHT_YES,
)
@Composable
private fun GetNewStoriesExpandedPreview() {
    TachiyomiPreviewTheme {
        GetNewStoriesScreen(
            state = SearchViewModel.State(sourceFilter = SourceFilter.All),
            discoverySources = previewDiscoverySources(),
            domainSourcesById = emptyMap(),
            jumpBackIn = previewJumpBackIn(),
            contentPadding = PaddingValues(0.dp),
            adaptiveLayout = AdaptiveWindowLayout.fromDimensions(
                widthDp = 780,
                heightDp = 820,
                foldPosture = FoldPosture.Book(hingeLeftDp = 384, hingeWidthDp = 12, isSeparating = true),
            ),
            onChangeSearchQuery = {},
            onSearch = {},
            onClearSearch = {},
            onChangeSearchFilter = {},
            onToggleOnlyResults = {},
            onRetrySource = {},
            getManga = { remember(it) { mutableStateOf(it) } },
            onClickSource = {},
            onClickDiscoverySource = {},
            onOpenSourcesTab = {},
            onClickItem = {},
            onLongClickItem = {},
            onClickKeepManga = {},
            onClickJumpBackIn = {},
            getLearnedAspect = { null },
            onAspectLearned = { _, _ -> },
        )
    }
}
