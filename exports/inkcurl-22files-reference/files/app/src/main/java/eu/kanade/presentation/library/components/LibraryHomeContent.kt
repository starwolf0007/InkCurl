package eu.kanade.presentation.library.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.staggeredgrid.LazyStaggeredGridState
import androidx.compose.foundation.lazy.staggeredgrid.LazyVerticalStaggeredGrid
import androidx.compose.foundation.lazy.staggeredgrid.StaggeredGridCells
import androidx.compose.foundation.lazy.staggeredgrid.StaggeredGridItemSpan
import androidx.compose.foundation.lazy.staggeredgrid.items
import androidx.compose.foundation.lazy.staggeredgrid.rememberLazyStaggeredGridState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import eu.kanade.presentation.manga.components.COVER_PLACEHOLDER_ASPECT
import eu.kanade.presentation.manga.components.MangaCoverNatural
import eu.kanade.presentation.theme.InkCurlEmptyPanel
import eu.kanade.presentation.theme.InkCurlFilterChip
import eu.kanade.presentation.theme.InkCurlProgressBar
import eu.kanade.presentation.theme.InkCurlRadius
import eu.kanade.presentation.theme.InkCurlSectionHeader
import eu.kanade.presentation.theme.InkCurlSpacing
import eu.kanade.presentation.theme.InkCurlTypography
import eu.kanade.presentation.theme.TachiyomiPreviewTheme
import eu.kanade.presentation.theme.coverHairline
import eu.kanade.presentation.theme.inkCurl
import eu.kanade.presentation.theme.matteCard
import eu.kanade.presentation.util.AdaptiveWindowLayout
import eu.kanade.presentation.util.FoldPosture
import eu.kanade.presentation.util.formatChapterNumber
import eu.kanade.presentation.util.relativeTimeSpanString
import eu.kanade.tachiyomi.ui.library.LibraryHomeCounts
import eu.kanade.tachiyomi.ui.library.LibraryHomeFilter
import eu.kanade.tachiyomi.ui.library.LibraryItem
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import mihon.icons.materialsymbols.MaterialSymbols
import mihon.icons.materialsymbols.rounded.CollectionsBookmark
import mihon.icons.materialsymbols.rounded.Download
import mihon.icons.materialsymbols.rounded.Newspaper
import mihon.icons.materialsymbols.rounded.Search
import mihon.icons.materialsymbols.rounded.SelectAll
import mihon.icons.materialsymbols.roundedfilled.CheckCircle
import mihon.icons.materialsymbols.roundedfilled.PlayArrow
import tachiyomi.domain.category.model.Category
import tachiyomi.domain.history.model.HistoryWithRelations
import tachiyomi.domain.library.model.LibraryManga
import tachiyomi.domain.manga.model.Manga
import tachiyomi.i18n.MR
import tachiyomi.presentation.core.components.AdaptiveSheet
import tachiyomi.presentation.core.components.material.PullRefresh
import tachiyomi.presentation.core.i18n.stringResource
import java.util.Date
import kotlin.time.Duration.Companion.seconds
import tachiyomi.domain.manga.model.MangaCover as MangaCoverModel

enum class HomeChip {
    All,
    Manga,
    Comics,
}

/**
 * Redesigned adaptive Library Home surface.
 *
 * Principles:
 * - Matte paper editorial surfaces (zero glare, crisp hairlines, calm contrast for NXTPAPER & OLED)
 * - Immediate reading continuity via an adaptive Continue Reading spotlight (single-column hero +
 *   rail on Compact/Razr outer; balanced two-pane hero + quick-resume list on Medium/Expanded/Book)
 * - Natural-proportion cover art ([MangaCoverNatural]) with clean reading progress bars and
 *   scannable metadata below the cover (never overlaid on art)
 * - Inline horizontal chip bar for All / Manga / Comics / Offline and optional shelf categories,
 *   preserving filters, search, selection, and scroll position across fold/unfold/split-screen.
 */
@Composable
fun LibraryHomeContent(
    continueReading: List<HistoryWithRelations>,
    continueReadingPages: Map<Long, Long>,
    favoritesById: Map<Long, LibraryItem>,
    items: List<LibraryItem>,
    magazineItems: List<LibraryItem>,
    magazineIds: Set<Long>,
    categories: List<Category>,
    selectedCategoryId: Long?,
    onCategorySelect: (Long?) -> Unit,
    chip: HomeChip,
    onChipChange: (HomeChip) -> Unit,
    downloadedOnly: Boolean,
    onToggleDownloadedOnly: () -> Unit,
    counts: LibraryHomeCounts,
    hasActiveGlobalFilters: Boolean,
    hasLocalFilters: Boolean,
    onResetLocalFilters: () -> Unit,
    searchQuery: String?,
    onGlobalSearchClicked: () -> Unit,
    selection: Set<Long>,
    contentPadding: PaddingValues,
    adaptiveLayout: AdaptiveWindowLayout,
    explicitUserColumns: Int?,
    gridState: LazyStaggeredGridState = rememberLazyStaggeredGridState(),
    onRefresh: suspend () -> Boolean,
    onClickManga: (Long) -> Unit,
    onContinueReadingClicked: (HistoryWithRelations) -> Unit,
    onToggleSelection: (LibraryManga) -> Unit,
    onToggleMagazine: (Long) -> Unit,
    getLearnedAspect: (Long) -> Float?,
    onAspectLearned: (Long, Float) -> Unit,
) {
    var optionsItem by remember { mutableStateOf<LibraryItem?>(null) }

    val scope = rememberCoroutineScope()
    var isRefreshing by remember { mutableStateOf(false) }

    val columns = adaptiveLayout.libraryGridColumns(explicitUserColumns)
    val horizontalPadding = adaptiveLayout.horizontalPadding
    val gridSpacing = if (adaptiveLayout.isNarrowOuter) 10.dp else 14.dp
    val isSearching = !searchQuery.isNullOrBlank()
    val palette = MaterialTheme.inkCurl

    val shelfTitle = when {
        isSearching -> stringResource(MR.strings.action_search)
        selectedCategoryId != null -> {
            val cat = categories.firstOrNull { it.id == selectedCategoryId }
            when {
                cat == null -> stringResource(MR.strings.home_your_shelf)
                cat.isSystemCategory -> stringResource(MR.strings.label_default)
                else -> cat.name
            }
        }
        chip == HomeChip.Manga -> stringResource(MR.strings.label_manga)
        chip == HomeChip.Comics -> stringResource(MR.strings.label_comics)
        else -> stringResource(MR.strings.home_your_shelf)
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(palette.canvas)
            .padding(
                start = contentPadding.calculateStartPadding(LocalLayoutDirection.current),
                end = contentPadding.calculateEndPadding(LocalLayoutDirection.current),
            ),
    ) {
        PullRefresh(
            refreshing = isRefreshing,
            enabled = selection.isEmpty(),
            onRefresh = {
                scope.launch {
                    if (!onRefresh()) return@launch
                    isRefreshing = true
                    delay(1.seconds)
                    isRefreshing = false
                }
            },
        ) {
            LazyVerticalStaggeredGrid(
                columns = StaggeredGridCells.Fixed(columns),
                state = gridState,
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(
                    start = horizontalPadding,
                    end = horizontalPadding,
                    top = contentPadding.calculateTopPadding() + InkCurlSpacing.Sm,
                    bottom = contentPadding.calculateBottomPadding() + InkCurlSpacing.Xl,
                ),
                horizontalArrangement = Arrangement.spacedBy(gridSpacing),
                verticalItemSpacing = 18.dp,
            ) {
                // Filter & Category Strip (matte, inline, scrollable horizontally — zero overflow)
                item(key = "home_filter_strip", span = StaggeredGridItemSpan.FullLine) {
                    HomeFilterBar(
                        chip = chip,
                        onChipChange = onChipChange,
                        downloadedOnly = downloadedOnly,
                        onToggleDownloadedOnly = onToggleDownloadedOnly,
                        counts = counts,
                        categories = categories,
                        selectedCategoryId = selectedCategoryId,
                        onCategorySelect = onCategorySelect,
                    )
                }

                // Continue Reading Spotlight (hidden during active search so results appear immediately)
                if (continueReading.isNotEmpty() && !isSearching) {
                    item(key = "home_continue_spotlight", span = StaggeredGridItemSpan.FullLine) {
                        ContinueReadingSpotlight(
                            entries = continueReading,
                            lastPageReadByManga = continueReadingPages,
                            favoritesById = favoritesById,
                            adaptiveLayout = adaptiveLayout,
                            getLearnedAspect = getLearnedAspect,
                            onAspectLearned = onAspectLearned,
                            onResumeEntry = onContinueReadingClicked,
                            onOpenDetails = onClickManga,
                        )
                    }
                }

                // Main Shelf Header
                item(key = "home_shelf_header", span = StaggeredGridItemSpan.FullLine) {
                    InkCurlSectionHeader(
                        title = shelfTitle,
                        count = items.size,
                        modifier = Modifier.padding(top = 4.dp),
                        trailing = if (hasLocalFilters) {
                            {
                                TextButton(onClick = onResetLocalFilters) {
                                    Text(text = stringResource(MR.strings.home_reset_filters))
                                }
                            }
                        } else {
                            null
                        },
                    )
                }

                if (items.isEmpty()) {
                    item(key = "home_empty_state", span = StaggeredGridItemSpan.FullLine) {
                        HomeFilteredEmptyState(
                            searchQuery = searchQuery,
                            hasFilters = hasLocalFilters || hasActiveGlobalFilters,
                            onResetLocalFilters = if (hasLocalFilters) onResetLocalFilters else null,
                            onGlobalSearchClicked = onGlobalSearchClicked,
                        )
                    }
                } else {
                    items(
                        items = items,
                        key = { it.id },
                        contentType = { "library_home_grid_item" },
                    ) { item ->
                        HomeGridItem(
                            item = item,
                            learnedAspect = getLearnedAspect(item.id),
                            onAspectLearned = { onAspectLearned(item.id, it) },
                            isSelected = item.id in selection,
                            onClick = {
                                if (selection.isNotEmpty()) {
                                    onToggleSelection(item.libraryManga)
                                } else {
                                    onClickManga(item.id)
                                }
                            },
                            onLongClick = {
                                if (selection.isNotEmpty()) {
                                    onToggleSelection(item.libraryManga)
                                } else {
                                    optionsItem = item
                                }
                            },
                        )
                    }
                }

                // Your Magazines Section
                if (!isSearching || magazineItems.isNotEmpty()) {
                    item(key = "home_magazines_header", span = StaggeredGridItemSpan.FullLine) {
                        Column(modifier = Modifier.padding(top = 12.dp)) {
                            HorizontalDivider(
                                color = palette.hairline,
                                modifier = Modifier.padding(bottom = 16.dp),
                            )
                            InkCurlSectionHeader(
                                title = stringResource(MR.strings.label_your_magazines),
                                count = magazineItems.size.takeIf { it > 0 },
                            )
                        }
                    }

                    if (magazineItems.isEmpty()) {
                        item(key = "home_magazines_empty", span = StaggeredGridItemSpan.FullLine) {
                            Text(
                                text = stringResource(MR.strings.magazines_empty),
                                style = MaterialTheme.typography.bodyMedium,
                                color = palette.inkSecondary,
                                modifier = Modifier.padding(vertical = 4.dp),
                            )
                        }
                    } else {
                        items(
                            items = magazineItems,
                            key = { "magazine_${it.id}" },
                            contentType = { "library_home_grid_item" },
                        ) { item ->
                            HomeGridItem(
                                item = item,
                                learnedAspect = getLearnedAspect(item.id),
                                onAspectLearned = { onAspectLearned(item.id, it) },
                                isSelected = item.id in selection,
                                onClick = {
                                    if (selection.isNotEmpty()) {
                                        onToggleSelection(item.libraryManga)
                                    } else {
                                        onClickManga(item.id)
                                    }
                                },
                                onLongClick = {
                                    if (selection.isNotEmpty()) {
                                        onToggleSelection(item.libraryManga)
                                    } else {
                                        optionsItem = item
                                    }
                                },
                            )
                        }
                    }
                }
            }
        }
    }

    optionsItem?.let { item ->
        val isMagazine = item.id in magazineIds
        AdaptiveSheet(
            isTabletUi = adaptiveLayout.useNavigationRail,
            enableImplicitDismiss = true,
            onDismissRequest = { optionsItem = null },
        ) {
            HomeItemActionSheet(
                title = item.libraryManga.manga.title,
                isMagazine = isMagazine,
                onOpenDetails = {
                    optionsItem = null
                    onClickManga(item.id)
                },
                onToggleMagazine = {
                    onToggleMagazine(item.id)
                    optionsItem = null
                },
                onSelect = {
                    onToggleSelection(item.libraryManga)
                    optionsItem = null
                },
            )
        }
    }
}

@Composable
private fun HomeFilterBar(
    chip: HomeChip,
    onChipChange: (HomeChip) -> Unit,
    downloadedOnly: Boolean,
    onToggleDownloadedOnly: () -> Unit,
    counts: LibraryHomeCounts,
    categories: List<Category>,
    selectedCategoryId: Long?,
    onCategorySelect: (Long?) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        LazyRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            item(key = "chip_all") {
                InkCurlFilterChip(
                    selected = chip == HomeChip.All,
                    onClick = { onChipChange(HomeChip.All) },
                    label = stringResource(MR.strings.all),
                    count = counts.all.takeIf { it > 0 },
                )
            }
            item(key = "chip_manga") {
                InkCurlFilterChip(
                    selected = chip == HomeChip.Manga,
                    onClick = { onChipChange(HomeChip.Manga) },
                    label = stringResource(MR.strings.label_manga),
                    count = counts.manga.takeIf { it > 0 },
                )
            }
            item(key = "chip_comics") {
                InkCurlFilterChip(
                    selected = chip == HomeChip.Comics,
                    onClick = { onChipChange(HomeChip.Comics) },
                    label = stringResource(MR.strings.label_comics),
                    count = counts.comics.takeIf { it > 0 },
                )
            }
            item(key = "chip_offline") {
                InkCurlFilterChip(
                    selected = downloadedOnly,
                    onClick = onToggleDownloadedOnly,
                    label = stringResource(MR.strings.home_filter_offline),
                    count = counts.offline.takeIf { it > 0 },
                    leadingIcon = {
                        Icon(
                            imageVector = MaterialSymbols.Rounded.Download,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp),
                        )
                    },
                )
            }
        }

        if (categories.size > 1) {
            LazyRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                item(key = "cat_all") {
                    InkCurlFilterChip(
                        selected = selectedCategoryId == null,
                        onClick = { onCategorySelect(null) },
                        label = stringResource(MR.strings.home_all_categories),
                    )
                }
                items(categories, key = { "cat_${it.id}" }) { category ->
                    val name = if (category.isSystemCategory) {
                        stringResource(MR.strings.label_default)
                    } else {
                        category.name
                    }
                    InkCurlFilterChip(
                        selected = selectedCategoryId == category.id,
                        onClick = {
                            onCategorySelect(if (selectedCategoryId == category.id) null else category.id)
                        },
                        label = name,
                    )
                }
            }
        }
    }
}

@Composable
private fun ContinueReadingSpotlight(
    entries: List<HistoryWithRelations>,
    lastPageReadByManga: Map<Long, Long>,
    favoritesById: Map<Long, LibraryItem>,
    adaptiveLayout: AdaptiveWindowLayout,
    getLearnedAspect: (Long) -> Float?,
    onAspectLearned: (Long, Float) -> Unit,
    onResumeEntry: (HistoryWithRelations) -> Unit,
    onOpenDetails: (Long) -> Unit,
) {
    val primary = entries.first()
    val secondary = entries.drop(1)

    Column(
        modifier = Modifier.padding(top = 4.dp, bottom = 6.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        InkCurlSectionHeader(
            title = stringResource(MR.strings.label_continue_reading),
        )

        if (adaptiveLayout.supportsTwoPane && secondary.isNotEmpty()) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(adaptiveLayout.paneGapDp.dp),
                verticalAlignment = Alignment.Top,
            ) {
                HeroContinueCard(
                    entry = primary,
                    lastPageRead = lastPageReadByManga[primary.mangaId] ?: 0L,
                    libraryItem = favoritesById[primary.mangaId],
                    coverWidthDp = 122,
                    learnedAspect = getLearnedAspect(primary.mangaId),
                    onAspectLearned = { onAspectLearned(primary.mangaId, it) },
                    onResume = { onResumeEntry(primary) },
                    onOpenDetails = { onOpenDetails(primary.mangaId) },
                    modifier = Modifier.weight(1.15f),
                )
                RecentlyReadPane(
                    entries = secondary.take(3),
                    lastPageReadByManga = lastPageReadByManga,
                    getLearnedAspect = getLearnedAspect,
                    onAspectLearned = onAspectLearned,
                    onResumeEntry = onResumeEntry,
                    modifier = Modifier.weight(0.85f),
                )
            }
        } else {
            HeroContinueCard(
                entry = primary,
                lastPageRead = lastPageReadByManga[primary.mangaId] ?: 0L,
                libraryItem = favoritesById[primary.mangaId],
                coverWidthDp = if (adaptiveLayout.isNarrowOuter) 88 else 104,
                learnedAspect = getLearnedAspect(primary.mangaId),
                onAspectLearned = { onAspectLearned(primary.mangaId, it) },
                onResume = { onResumeEntry(primary) },
                onOpenDetails = { onOpenDetails(primary.mangaId) },
                modifier = if (adaptiveLayout.supportsTwoPane) {
                    Modifier.widthIn(max = 560.dp)
                } else {
                    Modifier.fillMaxWidth()
                },
            )

            if (secondary.isNotEmpty()) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = stringResource(MR.strings.home_recently_read),
                        style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                        color = MaterialTheme.inkCurl.inkSecondary,
                    )
                    LazyRow(
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        items(secondary, key = { it.mangaId }) { entry ->
                            ContinueReadingRailCard(
                                entry = entry,
                                lastPageRead = lastPageReadByManga[entry.mangaId] ?: 0L,
                                cardWidthDp = adaptiveLayout.continueRailCardWidthDp,
                                learnedAspect = getLearnedAspect(entry.mangaId),
                                onAspectLearned = { onAspectLearned(entry.mangaId, it) },
                                onClick = { onResumeEntry(entry) },
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun HeroContinueCard(
    entry: HistoryWithRelations,
    lastPageRead: Long,
    libraryItem: LibraryItem?,
    coverWidthDp: Int,
    learnedAspect: Float?,
    onAspectLearned: (Float) -> Unit,
    onResume: () -> Unit,
    onOpenDetails: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val palette = MaterialTheme.inkCurl
    var aspect by remember(entry.mangaId) {
        mutableFloatStateOf(learnedAspect ?: COVER_PLACEHOLDER_ASPECT)
    }
    val chapterText = formatChapterNumber(entry.chapterNumber)
    val leftOffText = if (lastPageRead > 0L) {
        stringResource(MR.strings.home_you_left_off_page, chapterText, (lastPageRead + 1).toInt())
    } else {
        stringResource(MR.strings.home_you_left_off, chapterText)
    }
    val progress = libraryItem?.libraryManga?.let { LibraryHomeFilter.readingProgress(it) }

    Row(
        modifier = modifier
            .matteCard(shape = InkCurlRadius.Card, elevated = true)
            .clickable(onClick = onResume)
            .padding(14.dp),
        horizontalArrangement = Arrangement.spacedBy(14.dp),
        verticalAlignment = Alignment.Top,
    ) {
        MangaCoverNatural(
            data = entry.coverData,
            aspectRatio = aspect.coerceIn(0.55f, 1.0f),
            shape = InkCurlRadius.Cover,
            modifier = Modifier
                .width(coverWidthDp.dp)
                .coverHairline(InkCurlRadius.Cover),
            onClick = onOpenDetails,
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
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            entry.readAt?.let { readAt ->
                Text(
                    text = relativeTimeSpanString(readAt.time),
                    style = InkCurlTypography.eyebrow,
                    color = palette.inkMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            Text(
                text = entry.title,
                style = InkCurlTypography.spotlightTitle,
                color = palette.inkPrimary,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )

            Text(
                text = leftOffText,
                style = MaterialTheme.typography.bodyMedium,
                color = palette.inkSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )

            if (progress != null) {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    InkCurlProgressBar(progress = progress, height = 4.dp)
                    val metaParts = buildList {
                        add(
                            stringResource(
                                MR.strings.home_chapter_progress,
                                libraryItem.libraryManga.readCount.toInt(),
                                libraryItem.libraryManga.totalChapters.toInt(),
                            ),
                        )
                        if (libraryItem.badges.unreadCount > 0) {
                            add(stringResource(MR.strings.home_unread_pill, libraryItem.badges.unreadCount.toInt()))
                        }
                        if (libraryItem.badges.downloadCount > 0) {
                            add(stringResource(MR.strings.home_downloaded_pill, libraryItem.badges.downloadCount))
                        }
                    }
                    Text(
                        text = metaParts.joinToString(" · "),
                        style = InkCurlTypography.cardMeta,
                        color = palette.inkMuted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }

            Spacer(modifier = Modifier.height(2.dp))

            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Button(
                    onClick = onResume,
                    shape = InkCurlRadius.Pill,
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                    modifier = Modifier.heightIn(min = 38.dp),
                ) {
                    Icon(
                        imageVector = MaterialSymbols.RoundedFilled.PlayArrow,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(
                        text = stringResource(MR.strings.home_resume_cta),
                        style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                        maxLines = 1,
                    )
                }

                TextButton(
                    onClick = onOpenDetails,
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                ) {
                    Text(
                        text = stringResource(MR.strings.home_open_details),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

@Composable
private fun RecentlyReadPane(
    entries: List<HistoryWithRelations>,
    lastPageReadByManga: Map<Long, Long>,
    getLearnedAspect: (Long) -> Float?,
    onAspectLearned: (Long, Float) -> Unit,
    onResumeEntry: (HistoryWithRelations) -> Unit,
    modifier: Modifier = Modifier,
) {
    val palette = MaterialTheme.inkCurl
    Column(
        modifier = modifier
            .matteCard(shape = InkCurlRadius.Card)
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(
            text = stringResource(MR.strings.home_recently_read),
            style = InkCurlTypography.eyebrow,
            color = palette.inkMuted,
        )
        entries.forEachIndexed { index, entry ->
            if (index > 0) {
                HorizontalDivider(color = palette.hairline)
            }
            RecentlyReadRow(
                entry = entry,
                lastPageRead = lastPageReadByManga[entry.mangaId] ?: 0L,
                learnedAspect = getLearnedAspect(entry.mangaId),
                onAspectLearned = { onAspectLearned(entry.mangaId, it) },
                onClick = { onResumeEntry(entry) },
            )
        }
    }
}

@Composable
private fun RecentlyReadRow(
    entry: HistoryWithRelations,
    lastPageRead: Long,
    learnedAspect: Float?,
    onAspectLearned: (Float) -> Unit,
    onClick: () -> Unit,
) {
    val palette = MaterialTheme.inkCurl
    var aspect by remember(entry.mangaId) {
        mutableFloatStateOf(learnedAspect ?: COVER_PLACEHOLDER_ASPECT)
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(InkCurlRadius.Chip)
            .clickable(onClick = onClick)
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        MangaCoverNatural(
            data = entry.coverData,
            aspectRatio = aspect.coerceIn(0.55f, 1.0f),
            shape = InkCurlRadius.Cover,
            modifier = Modifier
                .width(42.dp)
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
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(
                text = entry.title,
                style = InkCurlTypography.cardTitle,
                color = palette.inkPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            val chapterText = formatChapterNumber(entry.chapterNumber)
            val meta = buildString {
                append(
                    if (lastPageRead > 0L) {
                        stringResource(MR.strings.home_you_left_off_page, chapterText, (lastPageRead + 1).toInt())
                    } else {
                        stringResource(MR.strings.home_you_left_off, chapterText)
                    },
                )
            }
            Text(
                text = meta,
                style = InkCurlTypography.cardMeta,
                color = palette.inkSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Surface(
            shape = CircleShape,
            color = palette.recessedSurface,
            modifier = Modifier.size(32.dp),
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    imageVector = MaterialSymbols.RoundedFilled.PlayArrow,
                    contentDescription = stringResource(MR.strings.home_resume_cta),
                    tint = palette.inkPrimary,
                    modifier = Modifier.size(18.dp),
                )
            }
        }
    }
}

@Composable
private fun ContinueReadingRailCard(
    entry: HistoryWithRelations,
    lastPageRead: Long,
    cardWidthDp: Int,
    learnedAspect: Float?,
    onAspectLearned: (Float) -> Unit,
    onClick: () -> Unit,
) {
    val palette = MaterialTheme.inkCurl
    var aspect by remember(entry.mangaId) {
        mutableFloatStateOf(learnedAspect ?: COVER_PLACEHOLDER_ASPECT)
    }

    Column(
        modifier = Modifier
            .width(cardWidthDp.dp)
            .clip(InkCurlRadius.Chip)
            .clickable(onClick = onClick)
            .padding(2.dp),
        verticalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        MangaCoverNatural(
            data = entry.coverData,
            aspectRatio = aspect.coerceIn(0.55f, 1.2f),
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
            text = entry.title,
            style = InkCurlTypography.cardTitle,
            color = palette.inkPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        val chapterText = formatChapterNumber(entry.chapterNumber)
        Text(
            text = if (lastPageRead > 0L) {
                stringResource(MR.strings.home_you_left_off_page, chapterText, (lastPageRead + 1).toInt())
            } else {
                stringResource(MR.strings.home_you_left_off, chapterText)
            },
            style = InkCurlTypography.cardMeta,
            color = palette.inkSecondary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun HomeGridItem(
    item: LibraryItem,
    learnedAspect: Float?,
    onAspectLearned: (Float) -> Unit,
    isSelected: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
) {
    val palette = MaterialTheme.inkCurl
    val manga = item.libraryManga.manga
    var aspect by remember(manga.id) {
        mutableFloatStateOf(learnedAspect ?: COVER_PLACEHOLDER_ASPECT)
    }
    val progress = LibraryHomeFilter.readingProgress(item.libraryManga)

    Column(
        modifier = Modifier
            .clip(InkCurlRadius.Chip)
            .combinedClickable(onClick = onClick, onLongClick = onLongClick)
            .then(
                if (isSelected) {
                    Modifier.background(palette.accentSoftContainer)
                } else {
                    Modifier
                },
            )
            .padding(4.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Box(modifier = Modifier.fillMaxWidth()) {
            MangaCoverNatural(
                data = MangaCoverModel(
                    mangaId = manga.id,
                    sourceId = manga.source,
                    isMangaFavorite = manga.favorite,
                    url = manga.thumbnailUrl,
                    lastModified = manga.coverLastModified,
                ),
                aspectRatio = aspect,
                shape = InkCurlRadius.Cover,
                modifier = Modifier
                    .fillMaxWidth()
                    .coverHairline(InkCurlRadius.Cover)
                    .alpha(if (isSelected) 0.72f else 1f),
                onAspectLearned = if (learnedAspect == null) {
                    { learned ->
                        aspect = learned
                        onAspectLearned(learned)
                    }
                } else {
                    null
                },
            )
            if (isSelected) {
                Icon(
                    imageVector = MaterialSymbols.RoundedFilled.CheckCircle,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(6.dp)
                        .size(22.dp),
                )
            }
        }

        if (progress != null) {
            InkCurlProgressBar(progress = progress, height = 3.dp)
        }

        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                text = manga.title,
                style = InkCurlTypography.cardTitle,
                color = palette.inkPrimary,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            HomeMetaLine(item = item)
        }
    }
}

/**
 * Calm single-line caption metadata below the cover art — honours existing badge
 * preferences via [LibraryItem.badges] without cluttering cover art or stacking pills.
 */
@Composable
private fun HomeMetaLine(item: LibraryItem) {
    val badges = item.badges
    val segments = buildList {
        if (badges.unreadCount > 0) {
            add(stringResource(MR.strings.home_unread_pill, badges.unreadCount.toInt()))
        }
        if (badges.downloadCount > 0) {
            add(stringResource(MR.strings.home_downloaded_pill, badges.downloadCount))
        }
        if (badges.isLocal) {
            add(stringResource(MR.strings.local_source))
        }
        if (badges.sourceLanguage.isNotEmpty()) {
            add(badges.sourceLanguage.uppercase())
        }
    }
    if (segments.isEmpty()) return

    val palette = MaterialTheme.inkCurl
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        if (badges.downloadCount > 0) {
            Icon(
                imageVector = MaterialSymbols.Rounded.Download,
                contentDescription = null,
                tint = palette.inkMuted,
                modifier = Modifier.size(12.dp),
            )
        }
        Text(
            text = segments.joinToString(" · "),
            style = InkCurlTypography.cardMeta,
            color = palette.inkSecondary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun HomeFilteredEmptyState(
    searchQuery: String?,
    hasFilters: Boolean,
    onResetLocalFilters: (() -> Unit)?,
    onGlobalSearchClicked: () -> Unit,
) {
    val isSearching = !searchQuery.isNullOrBlank()
    InkCurlEmptyPanel(
        title = if (isSearching) {
            stringResource(MR.strings.home_search_empty, searchQuery)
        } else {
            stringResource(MR.strings.home_chip_empty)
        },
        detail = if (hasFilters) {
            stringResource(MR.strings.home_filter_empty_detail)
        } else {
            null
        },
        action = {
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (isSearching) {
                    Button(
                        onClick = onGlobalSearchClicked,
                        colors = ButtonDefaults.buttonColors(),
                    ) {
                        Icon(
                            imageVector = MaterialSymbols.Rounded.Search,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = stringResource(MR.strings.home_search_global_cta, searchQuery),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                if (onResetLocalFilters != null) {
                    OutlinedButton(onClick = onResetLocalFilters) {
                        Text(text = stringResource(MR.strings.home_reset_filters))
                    }
                }
            }
        },
    )
}

@Composable
private fun HomeItemActionSheet(
    title: String,
    isMagazine: Boolean,
    onOpenDetails: () -> Unit,
    onToggleMagazine: () -> Unit,
    onSelect: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(bottom = 8.dp),
        )
        HorizontalDivider(color = MaterialTheme.inkCurl.hairline)
        SheetActionRow(
            icon = MaterialSymbols.Rounded.CollectionsBookmark,
            label = stringResource(MR.strings.home_open_details),
            onClick = onOpenDetails,
        )
        SheetActionRow(
            icon = MaterialSymbols.Rounded.Newspaper,
            label = stringResource(
                if (isMagazine) MR.strings.action_remove_from_magazines else MR.strings.action_mark_as_magazine,
            ),
            onClick = onToggleMagazine,
        )
        SheetActionRow(
            icon = MaterialSymbols.Rounded.SelectAll,
            label = stringResource(MR.strings.action_select_item),
            onClick = onSelect,
        )
    }
}

@Composable
private fun SheetActionRow(
    icon: ImageVector,
    label: String,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(InkCurlRadius.Chip)
            .clickable(onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = MaterialTheme.inkCurl.inkSecondary,
            modifier = Modifier.size(22.dp),
        )
        Text(
            text = label,
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.inkCurl.inkPrimary,
        )
    }
}

// --- Sample Preview Fixtures (Preview-Only, never used in production) ---

private fun previewSampleLibraryItems(): List<LibraryItem> {
    val titles = listOf(
        Triple(1L, "Dungeon Meshi (Sample)", 12L to 97L),
        Triple(2L, "Batman: Year One (Sample)", 1L to 4L),
        Triple(3L, "Witch Hat Atelier (Sample)", 18L to 76L),
        Triple(4L, "Saga Vol. 1 (Sample)", 0L to 6L),
        Triple(5L, "Nausicaä of the Valley (Sample)", 4L to 59L),
        Triple(6L, "Yotsuba&! (Sample)", 9L to 112L),
    )
    return titles.mapIndexed { idx, (id, title, counts) ->
        val (unread, total) = counts
        val manga = Manga.create().copy(
            id = id,
            source = if (idx % 2 == 0) 10L else 20L,
            title = title,
            favoriteAt = 1L,
        )
        val libraryManga = LibraryManga(
            manga = manga,
            categories = listOf(0L),
            totalChapters = total,
            readCount = total - unread,
            bookmarkCount = 0L,
            latestUpload = 0L,
            chapterFetchedAt = 0L,
            lastRead = 0L,
        )
        val downloads = if (idx % 2 == 0) 5 else 0
        LibraryItem(
            libraryManga = libraryManga,
            downloadCount = downloads,
            unreadCount = unread,
            isLocal = idx == 1,
            sourceName = "sample",
            sourceLanguage = "en",
            badges = LibraryItem.Badges(
                downloadCount = downloads,
                unreadCount = unread,
                isLocal = idx == 1,
                sourceLanguage = "",
            ),
        )
    }
}

private fun previewSampleContinueReading(): List<HistoryWithRelations> {
    val now = Date()
    return listOf(
        HistoryWithRelations(
            id = 1L,
            chapterId = 101L,
            mangaId = 1L,
            title = "Dungeon Meshi (Sample)",
            chapterNumber = 85.0,
            readAt = now,
            readDuration = 600_000L,
            coverData = MangaCoverModel(1L, 10L, true, null, 0L),
        ),
        HistoryWithRelations(
            id = 2L,
            chapterId = 102L,
            mangaId = 2L,
            title = "Batman: Year One (Sample)",
            chapterNumber = 3.0,
            readAt = now,
            readDuration = 300_000L,
            coverData = MangaCoverModel(2L, 20L, true, null, 0L),
        ),
        HistoryWithRelations(
            id = 3L,
            chapterId = 103L,
            mangaId = 3L,
            title = "Witch Hat Atelier (Sample)",
            chapterNumber = 58.0,
            readAt = now,
            readDuration = 420_000L,
            coverData = MangaCoverModel(3L, 10L, true, null, 0L),
        ),
    )
}

@Preview(name = "Razr Outer Light (Sample)", widthDp = 360, heightDp = 780)
@Preview(
    name = "Razr Outer Dark (Sample)",
    widthDp = 360,
    heightDp = 780,
    uiMode = android.content.res.Configuration.UI_MODE_NIGHT_YES,
)
@Composable
private fun LibraryHomeRazrOuterPreview() {
    val sampleItems = previewSampleLibraryItems()
    TachiyomiPreviewTheme {
        LibraryHomeContent(
            continueReading = previewSampleContinueReading(),
            continueReadingPages = mapOf(1L to 14L, 2L to 7L),
            favoritesById = sampleItems.associateBy { it.id },
            items = sampleItems,
            magazineItems = emptyList(),
            magazineIds = emptySet(),
            categories = listOf(Category(0L, "Default", 0L, 0L), Category(1L, "Reading Now", 1L, 0L)),
            selectedCategoryId = null,
            onCategorySelect = {},
            chip = HomeChip.All,
            onChipChange = {},
            downloadedOnly = false,
            onToggleDownloadedOnly = {},
            counts = LibraryHomeCounts(all = 6, manga = 4, comics = 2, offline = 4),
            hasActiveGlobalFilters = false,
            hasLocalFilters = false,
            onResetLocalFilters = {},
            searchQuery = null,
            onGlobalSearchClicked = {},
            selection = emptySet(),
            contentPadding = PaddingValues(0.dp),
            adaptiveLayout = AdaptiveWindowLayout.fromDimensions(360, 780),
            explicitUserColumns = null,
            onRefresh = { false },
            onClickManga = {},
            onContinueReadingClicked = {},
            onToggleSelection = {},
            onToggleMagazine = {},
            getLearnedAspect = { null },
            onAspectLearned = { _, _ -> },
        )
    }
}

@Preview(name = "Razr Inner Book Light (Sample)", widthDp = 780, heightDp = 820)
@Preview(
    name = "NXTPAPER Tablet Dark (Sample)",
    widthDp = 1120,
    heightDp = 800,
    uiMode = android.content.res.Configuration.UI_MODE_NIGHT_YES,
)
@Composable
private fun LibraryHomeExpandedPreview() {
    val sampleItems = previewSampleLibraryItems()
    TachiyomiPreviewTheme {
        LibraryHomeContent(
            continueReading = previewSampleContinueReading(),
            continueReadingPages = mapOf(1L to 14L, 2L to 7L),
            favoritesById = sampleItems.associateBy { it.id },
            items = sampleItems,
            magazineItems = emptyList(),
            magazineIds = emptySet(),
            categories = listOf(Category(0L, "Default", 0L, 0L), Category(1L, "Graphic Novels", 1L, 0L)),
            selectedCategoryId = null,
            onCategorySelect = {},
            chip = HomeChip.All,
            onChipChange = {},
            downloadedOnly = false,
            onToggleDownloadedOnly = {},
            counts = LibraryHomeCounts(all = 6, manga = 4, comics = 2, offline = 4),
            hasActiveGlobalFilters = false,
            hasLocalFilters = false,
            onResetLocalFilters = {},
            searchQuery = null,
            onGlobalSearchClicked = {},
            selection = emptySet(),
            contentPadding = PaddingValues(0.dp),
            adaptiveLayout = AdaptiveWindowLayout.fromDimensions(
                widthDp = 780,
                heightDp = 820,
                foldPosture = FoldPosture.Book(hingeLeftDp = 384, hingeWidthDp = 12, isSeparating = true),
            ),
            explicitUserColumns = null,
            onRefresh = { false },
            onClickManga = {},
            onContinueReadingClicked = {},
            onToggleSelection = {},
            onToggleMagazine = {},
            getLearnedAspect = { null },
            onAspectLearned = { _, _ -> },
        )
    }
}
