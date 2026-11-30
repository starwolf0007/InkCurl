package eu.kanade.presentation.library.components

import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.staggeredgrid.LazyVerticalStaggeredGrid
import androidx.compose.foundation.lazy.staggeredgrid.StaggeredGridCells
import androidx.compose.foundation.lazy.staggeredgrid.StaggeredGridItemSpan
import androidx.compose.foundation.lazy.staggeredgrid.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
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
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import eu.kanade.presentation.manga.components.COVER_PLACEHOLDER_ASPECT
import eu.kanade.presentation.manga.components.MangaCover
import eu.kanade.presentation.manga.components.MangaCoverNatural
import eu.kanade.tachiyomi.ui.library.LibraryItem
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import tachiyomi.domain.history.model.HistoryWithRelations
import tachiyomi.domain.library.model.LibraryManga
import tachiyomi.i18n.MR
import tachiyomi.presentation.core.components.BadgeGroup
import tachiyomi.presentation.core.components.material.PullRefresh
import tachiyomi.presentation.core.i18n.stringResource
import kotlin.time.Duration.Companion.seconds
import tachiyomi.domain.manga.model.MangaCover as MangaCoverModel

enum class HomeChip {
    All,
    Manga,
    Comics,
}

/** Minimum surface alpha for the fake-glass header so text stays legible over busy cover art. */
private const val GLASS_SCRIM_ALPHA = 0.85f

private val GlassHeaderHeight = 56.dp

/**
 * Library Home surface: Continue Reading rail in the prime spot, a single true-shape cover
 * grid filtered by the All / Manga / Comics chips, and the "Your Magazines" section below.
 * The chips live in a fake-glass header (translucent surface + light edge, no backdrop blur)
 * with the content scrolling beneath it.
 */
@Composable
fun LibraryHomeContent(
    continueReading: List<HistoryWithRelations>,
    items: List<LibraryItem>,
    magazineItems: List<LibraryItem>,
    magazineIds: Set<Long>,
    chip: HomeChip,
    onChipChange: (HomeChip) -> Unit,
    selection: Set<Long>,
    contentPadding: PaddingValues,
    columns: Int,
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

    Box(
        modifier = Modifier.padding(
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
                    // Fake refresh status but hide it after a second as it's a long running task
                    isRefreshing = true
                    delay(1.seconds)
                    isRefreshing = false
                }
            },
        ) {
            LazyVerticalStaggeredGrid(
                columns = if (columns > 0) {
                    StaggeredGridCells.Fixed(columns)
                } else {
                    StaggeredGridCells.Adaptive(160.dp)
                },
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(
                    start = 8.dp,
                    end = 8.dp,
                    top = contentPadding.calculateTopPadding() + GlassHeaderHeight + 8.dp,
                    bottom = contentPadding.calculateBottomPadding() + 16.dp,
                ),
                horizontalArrangement = Arrangement.spacedBy(CommonMangaItemDefaults.GridHorizontalSpacer),
                verticalItemSpacing = CommonMangaItemDefaults.GridVerticalSpacer,
            ) {
                if (continueReading.isNotEmpty()) {
                    item(key = "home_continue_reading", span = StaggeredGridItemSpan.FullLine) {
                        ContinueReadingRail(
                            entries = continueReading,
                            onClickEntry = onContinueReadingClicked,
                        )
                    }
                }

                if (items.isEmpty()) {
                    item(key = "home_chip_empty", span = StaggeredGridItemSpan.FullLine) {
                        Text(
                            text = stringResource(MR.strings.home_chip_empty),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 24.dp),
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

                item(key = "home_magazines_header", span = StaggeredGridItemSpan.FullLine) {
                    Text(
                        text = stringResource(MR.strings.label_your_magazines),
                        style = MaterialTheme.typography.titleMedium,
                        modifier = Modifier.padding(start = 8.dp, end = 8.dp, top = 24.dp, bottom = 8.dp),
                    )
                }

                if (magazineItems.isEmpty()) {
                    item(key = "home_magazines_empty", span = StaggeredGridItemSpan.FullLine) {
                        Text(
                            text = stringResource(MR.strings.magazines_empty),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 8.dp),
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

        // Fake-glass header: translucent surface colour + light edge, content scrolls beneath.
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = contentPadding.calculateTopPadding())
                .background(MaterialTheme.colorScheme.surface.copy(alpha = GLASS_SCRIM_ALPHA)),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                FilterChip(
                    selected = chip == HomeChip.All,
                    onClick = { onChipChange(HomeChip.All) },
                    label = { Text(text = stringResource(MR.strings.all)) },
                )
                FilterChip(
                    selected = chip == HomeChip.Manga,
                    onClick = { onChipChange(HomeChip.Manga) },
                    label = { Text(text = stringResource(MR.strings.label_manga)) },
                )
                FilterChip(
                    selected = chip == HomeChip.Comics,
                    onClick = { onChipChange(HomeChip.Comics) },
                    label = { Text(text = stringResource(MR.strings.label_comics)) },
                )
            }
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))
        }
    }

    optionsItem?.let { item ->
        val isMagazine = item.id in magazineIds
        AlertDialog(
            onDismissRequest = { optionsItem = null },
            title = { Text(text = item.libraryManga.manga.title) },
            text = {
                Column {
                    Text(
                        text = stringResource(
                            if (isMagazine) {
                                MR.strings.action_remove_from_magazines
                            } else {
                                MR.strings.action_mark_as_magazine
                            },
                        ),
                        modifier = Modifier
                            .combinedClickable(
                                onClick = {
                                    onToggleMagazine(item.id)
                                    optionsItem = null
                                },
                            )
                            .fillMaxWidth()
                            .padding(vertical = 16.dp),
                    )
                    Text(
                        text = stringResource(MR.strings.action_select_item),
                        modifier = Modifier
                            .combinedClickable(
                                onClick = {
                                    onToggleSelection(item.libraryManga)
                                    optionsItem = null
                                },
                            )
                            .fillMaxWidth()
                            .padding(vertical = 16.dp),
                    )
                }
            },
            confirmButton = {},
        )
    }
}

@Composable
private fun ContinueReadingRail(
    entries: List<HistoryWithRelations>,
    onClickEntry: (HistoryWithRelations) -> Unit,
) {
    Column(modifier = Modifier.padding(bottom = 16.dp)) {
        Text(
            text = stringResource(MR.strings.label_continue_reading),
            style = MaterialTheme.typography.titleMedium,
            modifier = Modifier.padding(start = 8.dp, end = 8.dp, bottom = 8.dp),
        )
        LazyRow(
            contentPadding = PaddingValues(horizontal = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            items(entries, key = { it.mangaId }) { entry ->
                Column(
                    modifier = Modifier
                        .width(96.dp)
                        .clip(MaterialTheme.shapes.small)
                        .combinedClickable(onClick = { onClickEntry(entry) })
                        .padding(4.dp),
                ) {
                    MangaCover.Book(
                        data = entry.coverData,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Text(
                        text = entry.title,
                        style = MaterialTheme.typography.bodySmall,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(top = 4.dp),
                    )
                }
            }
        }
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
    val manga = item.libraryManga.manga
    var aspect by remember(manga.id) {
        mutableFloatStateOf(learnedAspect ?: COVER_PLACEHOLDER_ASPECT)
    }

    Column(
        modifier = Modifier
            .clip(MaterialTheme.shapes.small)
            .combinedClickable(onClick = onClick, onLongClick = onLongClick)
            .then(
                if (isSelected) {
                    Modifier.background(MaterialTheme.colorScheme.secondary)
                } else {
                    Modifier
                },
            )
            .padding(4.dp),
    ) {
        Box {
            MangaCoverNatural(
                data = MangaCoverModel(
                    mangaId = manga.id,
                    sourceId = manga.source,
                    isMangaFavorite = manga.favorite,
                    url = manga.thumbnailUrl,
                    lastModified = manga.coverLastModified,
                ),
                aspectRatio = aspect,
                modifier = Modifier
                    .fillMaxWidth()
                    .alpha(if (isSelected) 0.76f else 1f),
                onAspectLearned = if (learnedAspect == null) {
                    { learned ->
                        aspect = learned
                        onAspectLearned(learned)
                    }
                } else {
                    null
                },
            )
            BadgeGroup(
                modifier = Modifier
                    .padding(4.dp)
                    .align(Alignment.TopStart),
            ) {
                DownloadsBadge(count = item.badges.downloadCount)
                UnreadBadge(count = item.badges.unreadCount)
            }
            BadgeGroup(
                modifier = Modifier
                    .padding(4.dp)
                    .align(Alignment.TopEnd),
            ) {
                LanguageBadge(
                    isLocal = item.badges.isLocal,
                    sourceLanguage = item.badges.sourceLanguage,
                )
            }
        }
        Text(
            text = manga.title,
            style = MaterialTheme.typography.titleSmall,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(4.dp),
        )
    }
}
