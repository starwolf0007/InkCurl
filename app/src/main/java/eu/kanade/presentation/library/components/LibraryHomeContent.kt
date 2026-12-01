package eu.kanade.presentation.library.components

import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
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
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.staggeredgrid.LazyVerticalStaggeredGrid
import androidx.compose.foundation.lazy.staggeredgrid.StaggeredGridCells
import androidx.compose.foundation.lazy.staggeredgrid.StaggeredGridItemSpan
import androidx.compose.foundation.lazy.staggeredgrid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import eu.kanade.presentation.manga.components.BookPresentationFormat
import eu.kanade.presentation.manga.components.COVER_PLACEHOLDER_ASPECT
import eu.kanade.presentation.manga.components.PhysicalBookCover
import eu.kanade.presentation.theme.glassChrome
import eu.kanade.presentation.theme.inkCurlAccent
import eu.kanade.presentation.theme.inkSelectedChipColors
import eu.kanade.presentation.theme.paperBackground
import eu.kanade.presentation.theme.shelfLedgeColor
import eu.kanade.presentation.util.formatChapterNumber
import eu.kanade.presentation.util.relativeTimeSpanString
import eu.kanade.tachiyomi.ui.library.LibraryItem
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import mihon.icons.materialsymbols.MaterialSymbols
import mihon.icons.materialsymbols.rounded.CollectionsBookmark
import mihon.icons.materialsymbols.rounded.ViewModule
import tachiyomi.domain.history.model.HistoryWithRelations
import tachiyomi.domain.library.model.LibraryManga
import tachiyomi.i18n.MR
import tachiyomi.presentation.core.components.adaptive.AdaptiveGridMath
import tachiyomi.presentation.core.components.adaptive.LocalInkCurlWindowState
import tachiyomi.presentation.core.components.material.PullRefresh
import tachiyomi.presentation.core.i18n.stringResource
import kotlin.time.Duration.Companion.seconds
import tachiyomi.domain.manga.model.MangaCover as MangaCoverModel

enum class HomeChip {
    All,
    Manga,
    Comics,
}

private enum class HomeViewMode {
    Grid,
    Shelf,
}

private val DefaultGlassHeaderHeight = 68.dp

private val SectionHeaderStyle
    @Composable
    get() = MaterialTheme.typography.titleMedium.copy(
        fontSize = 18.sp,
        fontWeight = FontWeight.SemiBold,
        letterSpacing = (-0.2).sp,
    )

/**
 * InkCurl Library Home surface: Continue Reading rail in the prime spot, true-shape physical
 * book covers in adaptive Grid or immersive Shelf mode filtered by All / Manga / Comics chips,
 * and a dedicated "Your Magazines" section (rendered completely flat).
 *
 * The floating fake-glass header pill measures its own height so dynamic font scaling never
 * clips or overlaps the first section. All state lives in caption pills under the covers —
 * never on top of cover artwork — and all controls meet 48dp minimum touch targets.
 */
@Composable
fun LibraryHomeContent(
    continueReading: List<HistoryWithRelations>,
    continueReadingPages: Map<Long, Long>,
    items: List<LibraryItem>,
    magazineItems: List<LibraryItem>,
    magazineIds: Set<Long>,
    comicsSourceIds: Set<Long> = emptySet(),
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
    var viewMode by rememberSaveable { mutableStateOf(HomeViewMode.Grid) }
    var measuredHeaderHeightPx by remember { mutableIntStateOf(0) }

    val windowState = LocalInkCurlWindowState.current
    val density = LocalDensity.current
    val measuredHeaderHeight = if (measuredHeaderHeightPx > 0) {
        with(density) { measuredHeaderHeightPx.toDp() }
    } else {
        DefaultGlassHeaderHeight
    }

    val scope = rememberCoroutineScope()
    var isRefreshing by remember { mutableStateOf(false) }

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.paperBackground)
            .padding(
                start = contentPadding.calculateStartPadding(LocalLayoutDirection.current),
                end = contentPadding.calculateEndPadding(LocalLayoutDirection.current),
            ),
    ) {
        val horizontalInset = windowState.recommendedHorizontalPadding
        val gridAvailableWidthDp = (maxWidth - horizontalInset * 2).value.coerceAtLeast(1f)
        val resolvedColumns = AdaptiveGridMath.computeColumns(
            availableWidthDp = gridAvailableWidthDp,
            preferredColumns = columns,
            minCardWidthDp = 156f,
            minColumns = 2,
            maxColumns = 6,
        )
        val floatingNavHeight = eu.kanade.presentation.theme.LocalFloatingNavHeight.current
        val scrollContentPadding = PaddingValues(
            start = horizontalInset,
            end = horizontalInset,
            top = contentPadding.calculateTopPadding() + measuredHeaderHeight + 16.dp,
            bottom = contentPadding.calculateBottomPadding() + floatingNavHeight + 16.dp,
        )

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
            if (viewMode == HomeViewMode.Grid) {
                LibraryGridBody(
                    continueReading = continueReading,
                    continueReadingPages = continueReadingPages,
                    items = items,
                    magazineItems = magazineItems,
                    comicsSourceIds = comicsSourceIds,
                    selection = selection,
                    resolvedColumns = resolvedColumns,
                    cardWidth = windowState.continueReadingCardWidth,
                    contentPadding = scrollContentPadding,
                    onClickManga = onClickManga,
                    onContinueReadingClicked = onContinueReadingClicked,
                    onToggleSelection = onToggleSelection,
                    onOpenOptions = { optionsItem = it },
                    getLearnedAspect = getLearnedAspect,
                    onAspectLearned = onAspectLearned,
                )
            } else {
                LibraryShelfBody(
                    continueReading = continueReading,
                    continueReadingPages = continueReadingPages,
                    items = items,
                    magazineItems = magazineItems,
                    comicsSourceIds = comicsSourceIds,
                    selection = selection,
                    shelfColumns = resolvedColumns,
                    cardWidth = windowState.continueReadingCardWidth,
                    contentPadding = scrollContentPadding,
                    onClickManga = onClickManga,
                    onContinueReadingClicked = onContinueReadingClicked,
                    onToggleSelection = onToggleSelection,
                    onOpenOptions = { optionsItem = it },
                    getLearnedAspect = getLearnedAspect,
                    onAspectLearned = onAspectLearned,
                )
            }
        }

        // Floating fake-glass pill header: wraps cleanly instead of stretching edge-to-edge on
        // tablets/foldables, measures its own height, and enforces 48dp touch targets.
        Box(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .fillMaxWidth()
                .padding(
                    start = horizontalInset,
                    end = horizontalInset,
                    top = contentPadding.calculateTopPadding() + 8.dp,
                )
                .onSizeChanged { measuredHeaderHeightPx = it.height },
            contentAlignment = if (windowState.useExpandedLayout) Alignment.Center else Alignment.CenterStart,
        ) {
            Row(
                modifier = Modifier
                    .wrapContentWidth()
                    .glassChrome(RoundedCornerShape(28.dp))
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 10.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                FilterChip(
                    selected = chip == HomeChip.All,
                    onClick = { onChipChange(HomeChip.All) },
                    label = { Text(text = stringResource(MR.strings.all)) },
                    colors = inkSelectedChipColors(),
                    modifier = Modifier.heightIn(min = 48.dp),
                )
                FilterChip(
                    selected = chip == HomeChip.Manga,
                    onClick = { onChipChange(HomeChip.Manga) },
                    label = { Text(text = stringResource(MR.strings.label_manga)) },
                    colors = inkSelectedChipColors(),
                    modifier = Modifier.heightIn(min = 48.dp),
                )
                FilterChip(
                    selected = chip == HomeChip.Comics,
                    onClick = { onChipChange(HomeChip.Comics) },
                    label = { Text(text = stringResource(MR.strings.label_comics)) },
                    colors = inkSelectedChipColors(),
                    modifier = Modifier.heightIn(min = 48.dp),
                )
                VerticalDivider(
                    modifier = Modifier
                        .height(24.dp)
                        .padding(horizontal = 2.dp),
                    color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f),
                )
                IconButton(
                    onClick = {
                        viewMode = if (viewMode == HomeViewMode.Grid) {
                            HomeViewMode.Shelf
                        } else {
                            HomeViewMode.Grid
                        }
                    },
                    modifier = Modifier.size(48.dp),
                ) {
                    Icon(
                        imageVector = if (viewMode == HomeViewMode.Grid) {
                            MaterialSymbols.Rounded.CollectionsBookmark
                        } else {
                            MaterialSymbols.Rounded.ViewModule
                        },
                        contentDescription = if (viewMode == HomeViewMode.Grid) {
                            "Switch to shelf view"
                        } else {
                            "Switch to grid view"
                        },
                        tint = MaterialTheme.colorScheme.onSurface,
                    )
                }
            }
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
                            .heightIn(min = 48.dp)
                            .padding(vertical = 12.dp),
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
                            .heightIn(min = 48.dp)
                            .padding(vertical = 12.dp),
                    )
                }
            },
            confirmButton = {},
        )
    }
}

@Composable
private fun LibraryGridBody(
    continueReading: List<HistoryWithRelations>,
    continueReadingPages: Map<Long, Long>,
    items: List<LibraryItem>,
    magazineItems: List<LibraryItem>,
    comicsSourceIds: Set<Long>,
    selection: Set<Long>,
    resolvedColumns: Int,
    cardWidth: Dp,
    contentPadding: PaddingValues,
    onClickManga: (Long) -> Unit,
    onContinueReadingClicked: (HistoryWithRelations) -> Unit,
    onToggleSelection: (LibraryManga) -> Unit,
    onOpenOptions: (LibraryItem) -> Unit,
    getLearnedAspect: (Long) -> Float?,
    onAspectLearned: (Long, Float) -> Unit,
) {
    LazyVerticalStaggeredGrid(
        columns = StaggeredGridCells.Fixed(resolvedColumns),
        modifier = Modifier.fillMaxSize(),
        contentPadding = contentPadding,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalItemSpacing = 14.dp,
    ) {
        if (continueReading.isNotEmpty()) {
            item(key = "home_continue_reading", span = StaggeredGridItemSpan.FullLine) {
                ContinueReadingRail(
                    entries = continueReading,
                    lastPageReadByManga = continueReadingPages,
                    cardWidth = cardWidth,
                    getLearnedAspect = getLearnedAspect,
                    onAspectLearned = onAspectLearned,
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
                    modifier = Modifier.padding(horizontal = 4.dp, vertical = 24.dp),
                )
            }
        } else {
            items(
                items = items,
                key = { it.id },
                contentType = { "library_home_grid_item" },
            ) { item ->
                val format = if (item.libraryManga.manga.source in comicsSourceIds) {
                    BookPresentationFormat.COMIC_FLOPPY
                } else {
                    BookPresentationFormat.BOOK
                }
                HomeGridItem(
                    item = item,
                    format = format,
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
                            onOpenOptions(item)
                        }
                    },
                )
            }
        }

        item(key = "home_magazines_header", span = StaggeredGridItemSpan.FullLine) {
            Text(
                text = stringResource(MR.strings.label_your_magazines),
                style = SectionHeaderStyle,
                modifier = Modifier.padding(start = 4.dp, end = 4.dp, top = 24.dp, bottom = 8.dp),
            )
        }

        if (magazineItems.isEmpty()) {
            item(key = "home_magazines_empty", span = StaggeredGridItemSpan.FullLine) {
                Text(
                    text = stringResource(MR.strings.magazines_empty),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 4.dp, vertical = 8.dp),
                )
            }
        } else {
            items(
                items = magazineItems,
                key = { "magazine_${it.id}" },
                contentType = { "library_home_magazine_item" },
            ) { item ->
                HomeGridItem(
                    item = item,
                    format = BookPresentationFormat.MAGAZINE,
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
                            onOpenOptions(item)
                        }
                    },
                )
            }
        }
    }
}

/**
 * Immersive Shelf mode: arranges titles on horizontal tactile bookshelves with bottom-aligned
 * covers resting on a subtle shelf ledge. Magazines remain completely flat on their own shelf.
 */
@Composable
private fun LibraryShelfBody(
    continueReading: List<HistoryWithRelations>,
    continueReadingPages: Map<Long, Long>,
    items: List<LibraryItem>,
    magazineItems: List<LibraryItem>,
    comicsSourceIds: Set<Long>,
    selection: Set<Long>,
    shelfColumns: Int,
    cardWidth: Dp,
    contentPadding: PaddingValues,
    onClickManga: (Long) -> Unit,
    onContinueReadingClicked: (HistoryWithRelations) -> Unit,
    onToggleSelection: (LibraryManga) -> Unit,
    onOpenOptions: (LibraryItem) -> Unit,
    getLearnedAspect: (Long) -> Float?,
    onAspectLearned: (Long, Float) -> Unit,
) {
    val bookRows = remember(items, shelfColumns) { items.chunked(shelfColumns) }
    val magazineRows = remember(magazineItems, shelfColumns) { magazineItems.chunked(shelfColumns) }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = contentPadding,
        verticalArrangement = Arrangement.spacedBy(20.dp),
    ) {
        if (continueReading.isNotEmpty()) {
            item(key = "shelf_continue_reading") {
                ContinueReadingRail(
                    entries = continueReading,
                    lastPageReadByManga = continueReadingPages,
                    cardWidth = cardWidth,
                    getLearnedAspect = getLearnedAspect,
                    onAspectLearned = onAspectLearned,
                    onClickEntry = onContinueReadingClicked,
                )
            }
        }

        if (bookRows.isEmpty()) {
            item(key = "shelf_empty") {
                Text(
                    text = stringResource(MR.strings.home_chip_empty),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 4.dp, vertical = 24.dp),
                )
            }
        } else {
            items(
                items = bookRows,
                key = { row -> "book_shelf_${row.first().id}" },
            ) { rowItems ->
                ShelfRow(
                    rowItems = rowItems,
                    slotsPerRow = shelfColumns,
                    isMagazineRow = false,
                    comicsSourceIds = comicsSourceIds,
                    selection = selection,
                    onClickManga = onClickManga,
                    onToggleSelection = onToggleSelection,
                    onOpenOptions = onOpenOptions,
                    getLearnedAspect = getLearnedAspect,
                    onAspectLearned = onAspectLearned,
                )
            }
        }

        item(key = "shelf_magazines_header") {
            Text(
                text = stringResource(MR.strings.label_your_magazines),
                style = SectionHeaderStyle,
                modifier = Modifier.padding(start = 4.dp, end = 4.dp, top = 12.dp),
            )
        }

        if (magazineRows.isEmpty()) {
            item(key = "shelf_magazines_empty") {
                Text(
                    text = stringResource(MR.strings.magazines_empty),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 4.dp, vertical = 8.dp),
                )
            }
        } else {
            items(
                items = magazineRows,
                key = { row -> "mag_shelf_${row.first().id}" },
            ) { rowItems ->
                ShelfRow(
                    rowItems = rowItems,
                    slotsPerRow = shelfColumns,
                    isMagazineRow = true,
                    comicsSourceIds = comicsSourceIds,
                    selection = selection,
                    onClickManga = onClickManga,
                    onToggleSelection = onToggleSelection,
                    onOpenOptions = onOpenOptions,
                    getLearnedAspect = getLearnedAspect,
                    onAspectLearned = onAspectLearned,
                )
            }
        }
    }
}

@Composable
private fun ShelfRow(
    rowItems: List<LibraryItem>,
    slotsPerRow: Int,
    isMagazineRow: Boolean,
    comicsSourceIds: Set<Long>,
    selection: Set<Long>,
    onClickManga: (Long) -> Unit,
    onToggleSelection: (LibraryManga) -> Unit,
    onOpenOptions: (LibraryItem) -> Unit,
    getLearnedAspect: (Long) -> Float?,
    onAspectLearned: (Long, Float) -> Unit,
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.Bottom,
        ) {
            rowItems.forEach { item ->
                val format = when {
                    isMagazineRow -> BookPresentationFormat.MAGAZINE
                    item.libraryManga.manga.source in comicsSourceIds -> BookPresentationFormat.COMIC_FLOPPY
                    else -> BookPresentationFormat.BOOK
                }
                Box(modifier = Modifier.weight(1f)) {
                    HomeGridItem(
                        item = item,
                        format = format,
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
                                onOpenOptions(item)
                            }
                        },
                    )
                }
            }
            repeat((slotsPerRow - rowItems.size).coerceAtLeast(0)) {
                Spacer(modifier = Modifier.weight(1f))
            }
        }
        Spacer(modifier = Modifier.height(6.dp))
        // Physical shelf ledge beneath the row
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(8.dp)
                .shadow(elevation = 3.dp, shape = RoundedCornerShape(4.dp))
                .background(MaterialTheme.shelfLedgeColor, RoundedCornerShape(4.dp)),
        )
    }
}

@Composable
private fun ContinueReadingRail(
    entries: List<HistoryWithRelations>,
    lastPageReadByManga: Map<Long, Long>,
    cardWidth: Dp,
    getLearnedAspect: (Long) -> Float?,
    onAspectLearned: (Long, Float) -> Unit,
    onClickEntry: (HistoryWithRelations) -> Unit,
) {
    Column(modifier = Modifier.padding(bottom = 20.dp)) {
        Text(
            text = stringResource(MR.strings.label_continue_reading),
            style = SectionHeaderStyle,
            modifier = Modifier.padding(start = 4.dp, end = 4.dp, bottom = 10.dp),
        )
        LazyRow(
            contentPadding = PaddingValues(horizontal = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            items(entries, key = { it.mangaId }) { entry ->
                ContinueReadingCard(
                    entry = entry,
                    lastPageRead = lastPageReadByManga[entry.mangaId] ?: 0L,
                    cardWidth = cardWidth,
                    learnedAspect = getLearnedAspect(entry.mangaId),
                    onAspectLearned = { onAspectLearned(entry.mangaId, it) },
                    onClick = { onClickEntry(entry) },
                )
            }
        }
    }
}

@Composable
private fun ContinueReadingCard(
    entry: HistoryWithRelations,
    lastPageRead: Long,
    cardWidth: Dp,
    learnedAspect: Float?,
    onAspectLearned: (Float) -> Unit,
    onClick: () -> Unit,
) {
    var aspect by remember(entry.mangaId) {
        mutableFloatStateOf(learnedAspect ?: COVER_PLACEHOLDER_ASPECT)
    }

    Column(
        modifier = Modifier
            .width(cardWidth)
            .clip(RoundedCornerShape(12.dp))
            .combinedClickable(onClick = onClick)
            .padding(4.dp),
    ) {
        PhysicalBookCover(
            data = entry.coverData,
            aspectRatio = aspect,
            format = BookPresentationFormat.BOOK,
            modifier = Modifier.fillMaxWidth(),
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
            style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(top = 8.dp),
        )
        val chapterText = formatChapterNumber(entry.chapterNumber)
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            modifier = Modifier.padding(top = 2.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(6.dp)
                    .background(MaterialTheme.inkCurlAccent, CircleShape),
            )
            Text(
                text = if (lastPageRead > 0L) {
                    stringResource(
                        MR.strings.home_you_left_off_page,
                        chapterText,
                        (lastPageRead + 1).toInt(),
                    )
                } else {
                    stringResource(MR.strings.home_you_left_off, chapterText)
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        entry.readAt?.let { readAt ->
            Text(
                text = relativeTimeSpanString(readAt.time),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                modifier = Modifier.padding(top = 1.dp),
            )
        }
    }
}

@Composable
private fun HomeGridItem(
    item: LibraryItem,
    format: BookPresentationFormat,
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
            .clip(RoundedCornerShape(12.dp))
            .combinedClickable(onClick = onClick, onLongClick = onLongClick)
            .then(
                if (isSelected) {
                    Modifier.background(MaterialTheme.colorScheme.secondary.copy(alpha = 0.25f))
                } else {
                    Modifier
                },
            )
            .padding(4.dp),
    ) {
        PhysicalBookCover(
            data = MangaCoverModel(
                mangaId = manga.id,
                sourceId = manga.source,
                isMangaFavorite = manga.favorite,
                url = manga.thumbnailUrl,
                lastModified = manga.coverLastModified,
            ),
            aspectRatio = aspect,
            format = format,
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
        Text(
            text = manga.title,
            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Medium),
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(top = 6.dp, start = 2.dp, end = 2.dp, bottom = 4.dp),
        )
        HomeMetaPills(item = item)
    }
}

/**
 * State as caption pills under the cover — the art itself stays clean. The values come
 * from [LibraryItem.badges], which the ViewModel already zeroes out when the matching
 * badge preference is off, so the existing badge preferences are respected as-is.
 */
@Composable
private fun HomeMetaPills(item: LibraryItem) {
    val badges = item.badges
    if (
        badges.unreadCount <= 0 &&
        badges.downloadCount <= 0 &&
        !badges.isLocal &&
        badges.sourceLanguage.isEmpty()
    ) {
        return
    }
    Row(
        modifier = Modifier.padding(horizontal = 2.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        if (badges.unreadCount > 0) {
            MetaPill(text = stringResource(MR.strings.home_unread_pill, badges.unreadCount.toInt()))
        }
        if (badges.downloadCount > 0) {
            MetaPill(text = stringResource(MR.strings.home_downloaded_pill, badges.downloadCount))
        }
        if (badges.isLocal) {
            MetaPill(text = stringResource(MR.strings.local_source))
        }
        if (badges.sourceLanguage.isNotEmpty()) {
            MetaPill(text = badges.sourceLanguage.uppercase())
        }
    }
}

@Composable
private fun MetaPill(text: String) {
    Surface(
        shape = RoundedCornerShape(50),
        color = MaterialTheme.colorScheme.surfaceVariant,
        contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
            maxLines = 1,
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
        )
    }
}
