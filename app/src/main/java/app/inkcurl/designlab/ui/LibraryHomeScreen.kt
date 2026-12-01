package app.inkcurl.designlab.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.staggeredgrid.LazyStaggeredGridState
import androidx.compose.foundation.lazy.staggeredgrid.LazyVerticalStaggeredGrid
import androidx.compose.foundation.lazy.staggeredgrid.StaggeredGridCells
import androidx.compose.foundation.lazy.staggeredgrid.StaggeredGridItemSpan
import androidx.compose.foundation.lazy.staggeredgrid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AutoStories
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.DownloadDone
import androidx.compose.material.icons.outlined.Explore
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.SelectAll
import androidx.compose.material.icons.outlined.SwapHoriz
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.inkcurl.designlab.adaptive.AdaptiveLabLayout
import app.inkcurl.designlab.adaptive.FoldPosture
import app.inkcurl.designlab.model.EditorialCoverArt
import app.inkcurl.designlab.model.SampleLabCatalog
import app.inkcurl.designlab.model.SampleStory
import app.inkcurl.designlab.model.StoryMedium
import app.inkcurl.designlab.theme.InkCurlFilterChip
import app.inkcurl.designlab.theme.InkCurlProgressBar
import app.inkcurl.designlab.theme.InkCurlRadius
import app.inkcurl.designlab.theme.InkCurlSectionHeader
import app.inkcurl.designlab.theme.InkCurlSpacing
import app.inkcurl.designlab.theme.inkCurl
import app.inkcurl.designlab.theme.matteCard

enum class LibraryMediumFilter(val label: String) {
    All("All"),
    Manga("Manga"),
    Comics("Comics"),
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun LibraryHomeScreen(
    stories: List<SampleStory>,
    layout: AdaptiveLabLayout,
    gridState: LazyStaggeredGridState,
    searchQuery: String,
    onSearchQueryChange: (String) -> Unit,
    mediumFilter: LibraryMediumFilter,
    onMediumFilterChange: (LibraryMediumFilter) -> Unit,
    offlineOnly: Boolean,
    onToggleOfflineOnly: () -> Unit,
    selectedShelf: String,
    onSelectShelf: (String) -> Unit,
    selectedIds: Set<Long>,
    onToggleSelect: (Long) -> Unit,
    onSelectAll: (List<Long>) -> Unit,
    onInvertSelection: (List<Long>) -> Unit,
    onClearSelection: () -> Unit,
    onToggleOfflineSelected: () -> Unit,
    explicitColumns: Int?,
    simulateEmptyLibrary: Boolean,
    showHingeGuide: Boolean,
    onResumeStory: (SampleStory) -> Unit,
    onBrowseSources: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val palette = MaterialTheme.inkCurl
    val keptStories = remember(stories, simulateEmptyLibrary) {
        if (simulateEmptyLibrary) emptyList() else stories.filter { it.isKept }
    }

    val allCount = keptStories.size
    val mangaCount = remember(keptStories) { keptStories.count { it.medium == StoryMedium.Manga } }
    val comicsCount = remember(keptStories) { keptStories.count { it.medium == StoryMedium.Comics } }
    val offlineCount = remember(keptStories) { keptStories.count { it.isOffline } }

    val filteredStories = remember(keptStories, searchQuery, mediumFilter, offlineOnly, selectedShelf) {
        val q = searchQuery.trim().lowercase()
        keptStories.filter { story ->
            val mediumOk = when (mediumFilter) {
                LibraryMediumFilter.All -> true
                LibraryMediumFilter.Manga -> story.medium == StoryMedium.Manga
                LibraryMediumFilter.Comics -> story.medium == StoryMedium.Comics
            }
            val offlineOk = !offlineOnly || story.isOffline
            val shelfOk = selectedShelf == "All Shelves" || story.shelf == selectedShelf
            val queryOk = q.isEmpty() ||
                story.title.lowercase().contains(q) ||
                story.creator.lowercase().contains(q) ||
                story.shelf.lowercase().contains(q)
            mediumOk && offlineOk && shelfOk && queryOk
        }
    }

    val recentlyRead = remember(keptStories) {
        keptStories.filter { it.lastReadLabel != null && it.readChapters > 0 }
    }

    val columns = layout.libraryGridColumns(explicitColumns)
    val hPad = layout.horizontalPaddingDp.dp
    val gridGap = layout.gridSpacingDp.dp

    if (keptStories.isEmpty()) {
        EmptyLibraryGuide(
            layout = layout,
            onBrowseSources = { onBrowseSources("") },
            modifier = modifier.fillMaxSize(),
        )
        return
    }

    Column(modifier = modifier.fillMaxSize()) {
        if (selectedIds.isNotEmpty()) {
            SelectionActionBar(
                selectedCount = selectedIds.size,
                onSelectAll = { onSelectAll(filteredStories.map { it.id }) },
                onInvert = { onInvertSelection(filteredStories.map { it.id }) },
                onToggleOffline = onToggleOfflineSelected,
                onClear = onClearSelection,
                horizontalPadding = hPad,
            )
        }

        LazyVerticalStaggeredGrid(
            state = gridState,
            columns = StaggeredGridCells.Fixed(columns),
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(
                start = hPad,
                end = hPad,
                top = 8.dp,
                bottom = 28.dp,
            ),
            horizontalArrangement = Arrangement.spacedBy(gridGap),
            verticalItemSpacing = 18.dp,
        ) {
            // Inline search & filter strip
            item(span = StaggeredGridItemSpan.FullLine, key = "search_and_filters") {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    RecessedSearchBar(
                        query = searchQuery,
                        placeholder = "Search sample library by title, creator, shelf…",
                        onQueryChange = onSearchQueryChange,
                    )

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        InkCurlFilterChip(
                            label = "All",
                            count = allCount,
                            selected = mediumFilter == LibraryMediumFilter.All,
                            onClick = { onMediumFilterChange(LibraryMediumFilter.All) },
                        )
                        InkCurlFilterChip(
                            label = "Manga",
                            count = mangaCount,
                            selected = mediumFilter == LibraryMediumFilter.Manga,
                            onClick = { onMediumFilterChange(LibraryMediumFilter.Manga) },
                        )
                        InkCurlFilterChip(
                            label = "Comics",
                            count = comicsCount,
                            selected = mediumFilter == LibraryMediumFilter.Comics,
                            onClick = { onMediumFilterChange(LibraryMediumFilter.Comics) },
                        )
                        InkCurlFilterChip(
                            label = "Offline",
                            count = offlineCount,
                            selected = offlineOnly,
                            onClick = onToggleOfflineOnly,
                        )
                    }

                    // Shelf categories row
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        SampleLabCatalog.shelves.forEach { shelf ->
                            val active = selectedShelf == shelf
                            Surface(
                                modifier = Modifier
                                    .defaultMinSize(minHeight = 36.dp)
                                    .clip(RoundedCornerShape(InkCurlRadius.pill))
                                    .clickable { onSelectShelf(shelf) },
                                shape = RoundedCornerShape(InkCurlRadius.pill),
                                color = if (active) palette.accentSoft else palette.canvas,
                                border = BorderStroke(
                                    0.75.dp,
                                    if (active) palette.accent else palette.hairline,
                                ),
                            ) {
                                Text(
                                    text = shelf,
                                    style = MaterialTheme.typography.labelMedium,
                                    color = if (active) palette.accent else palette.inkSecondary,
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                                )
                            }
                        }
                    }
                }
            }

            // Continue Reading Spotlight (hidden only while actively typing a search query)
            if (searchQuery.isBlank() && recentlyRead.isNotEmpty()) {
                item(span = StaggeredGridItemSpan.FullLine, key = "continue_reading") {
                    ContinueReadingSection(
                        recentlyRead = recentlyRead,
                        layout = layout,
                        showHingeGuide = showHingeGuide,
                        onResume = onResumeStory,
                    )
                }
            }

            // Shelf section header
            item(span = StaggeredGridItemSpan.FullLine, key = "shelf_header") {
                val activeLabel = if (searchQuery.isNotBlank()) {
                    "Matches for \"$searchQuery\""
                } else if (selectedShelf != "All Shelves") {
                    selectedShelf
                } else {
                    "Bookshelf"
                }
                InkCurlSectionHeader(
                    title = activeLabel,
                    subtitle = "${filteredStories.size} titles · $columns cols · natural cover ratios (Sample)",
                    modifier = Modifier.padding(top = 4.dp),
                )
            }

            if (filteredStories.isEmpty()) {
                item(span = StaggeredGridItemSpan.FullLine, key = "empty_filter_result") {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .matteCard()
                            .padding(20.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Text(
                            text = "No titles match these filters",
                            style = MaterialTheme.typography.titleMedium,
                            color = palette.inkPrimary,
                        )
                        Text(
                            text = "Clear active filters or search configured sources for \"$searchQuery\".",
                            style = MaterialTheme.typography.bodyMedium,
                            color = palette.inkSecondary,
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            OutlinedButton(
                                onClick = {
                                    onSearchQueryChange("")
                                    onMediumFilterChange(LibraryMediumFilter.All)
                                    onSelectShelf("All Shelves")
                                    if (offlineOnly) onToggleOfflineOnly()
                                },
                            ) {
                                Text("Reset filters")
                            }
                            if (searchQuery.isNotBlank()) {
                                Button(
                                    onClick = { onBrowseSources(searchQuery) },
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = palette.accent,
                                        contentColor = palette.onAccent,
                                    ),
                                ) {
                                    Text("Search sources")
                                }
                            }
                        }
                    }
                }
            } else {
                items(filteredStories, key = { it.id }) { story ->
                    val isSelected = selectedIds.contains(story.id)
                    LibraryBookCard(
                        story = story,
                        isSelected = isSelected,
                        selectionActive = selectedIds.isNotEmpty(),
                        onClick = {
                            if (selectedIds.isNotEmpty()) {
                                onToggleSelect(story.id)
                            } else {
                                onResumeStory(story)
                            }
                        },
                        onLongClick = { onToggleSelect(story.id) },
                    )
                }
            }
        }
    }
}

@Composable
private fun ContinueReadingSection(
    recentlyRead: List<SampleStory>,
    layout: AdaptiveLabLayout,
    showHingeGuide: Boolean,
    onResume: (SampleStory) -> Unit,
) {
    val palette = MaterialTheme.inkCurl
    val hero = recentlyRead.first()
    val queue = recentlyRead.drop(1)

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        InkCurlSectionHeader(
            title = "Continue Reading",
            subtitle = if (layout.posture == FoldPosture.Book) {
                "Book posture · ${layout.paneGapDp}dp hinge-safe two-pane spread"
            } else if (layout.useTwoPane) {
                "Two-pane reading continuity"
            } else {
                "One-handed resume · Razr outer & compact ready"
            },
        )

        if (layout.useTwoPane && queue.isNotEmpty()) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.Top,
            ) {
                HeroResumeCard(
                    story = hero,
                    onResume = { onResume(hero) },
                    modifier = Modifier.weight(1.15f),
                )

                // Hinge-aware center gutter (shows subtle dashed hinge guide if enabled)
                Box(
                    modifier = Modifier
                        .width(layout.paneGapDp.dp)
                        .padding(vertical = 8.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    if (showHingeGuide && layout.posture == FoldPosture.Book) {
                        Box(
                            modifier = Modifier
                                .width(2.dp)
                                .height(150.dp)
                                .background(palette.accent.copy(alpha = 0.4f)),
                        )
                    }
                }

                Column(
                    modifier = Modifier.weight(0.85f),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Text(
                        text = "RECENTLY READ",
                        style = MaterialTheme.typography.labelMedium,
                        color = palette.inkMuted,
                    )
                    queue.take(3).forEach { item ->
                        QuickResumeRow(story = item, onClick = { onResume(item) })
                    }
                }
            }
        } else {
            HeroResumeCard(
                story = hero,
                onResume = { onResume(hero) },
                modifier = Modifier.fillMaxWidth(),
            )
            if (queue.isNotEmpty()) {
                LazyRow(
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    items(queue, key = { "recent_${it.id}" }) { item ->
                        QuickResumeRow(
                            story = item,
                            onClick = { onResume(item) },
                            modifier = Modifier.width(236.dp),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun HeroResumeCard(
    story: SampleStory,
    onResume: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val palette = MaterialTheme.inkCurl
    Row(
        modifier = modifier
            .matteCard()
            .clickable(onClick = onResume)
            .padding(14.dp),
        horizontalArrangement = Arrangement.spacedBy(14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(modifier = Modifier.width(86.dp)) {
            EditorialCoverArt(story = story)
        }

        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Text(
                text = "${story.medium.label.uppercase()} · ${story.lastReadLabel ?: "In progress"}",
                style = MaterialTheme.typography.labelMedium,
                color = palette.accent,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = story.title,
                style = MaterialTheme.typography.titleMedium,
                color = palette.inkPrimary,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = "Ch. ${story.readChapters} of ${story.totalChapters} · Page ${story.currentPage}/${story.totalPagesInChapter}",
                style = MaterialTheme.typography.bodySmall,
                color = palette.inkSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            InkCurlProgressBar(progress = story.progress, height = 4.dp)
            Spacer(modifier = Modifier.height(2.dp))
            Button(
                onClick = onResume,
                modifier = Modifier.defaultMinSize(minHeight = 42.dp),
                shape = RoundedCornerShape(InkCurlRadius.chip),
                colors = ButtonDefaults.buttonColors(
                    containerColor = palette.accent,
                    contentColor = palette.onAccent,
                ),
                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
            ) {
                Icon(
                    imageVector = Icons.Outlined.PlayArrow,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = "Resume Ch. ${story.readChapters}",
                    style = MaterialTheme.typography.labelLarge,
                )
            }
        }
    }
}

@Composable
private fun QuickResumeRow(
    story: SampleStory,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val palette = MaterialTheme.inkCurl
    Row(
        modifier = modifier
            .matteCard(radius = InkCurlRadius.chip)
            .clickable(onClick = onClick)
            .padding(10.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(modifier = Modifier.width(42.dp)) {
            EditorialCoverArt(story = story, radius = 6.dp)
        }
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(
                text = story.title,
                style = MaterialTheme.typography.titleSmall,
                color = palette.inkPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = "Ch. ${story.readChapters}/${story.totalChapters} · ${story.lastReadLabel ?: "Saved"}",
                style = MaterialTheme.typography.bodySmall,
                color = palette.inkSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            InkCurlProgressBar(progress = story.progress, height = 2.5.dp)
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun LibraryBookCard(
    story: SampleStory,
    isSelected: Boolean,
    selectionActive: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
) {
    val palette = MaterialTheme.inkCurl
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(InkCurlRadius.cover))
            .combinedClickable(onClick = onClick, onLongClick = onLongClick),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        // Clean, whole cover art — zero badges overlaid on the artwork!
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .then(
                    if (isSelected) {
                        Modifier.border(2.dp, palette.accent, RoundedCornerShape(InkCurlRadius.cover))
                    } else {
                        Modifier
                    },
                ),
        ) {
            EditorialCoverArt(story = story)
        }

        // All metadata sits quietly OUTSIDE the cover artwork
        Column(
            modifier = Modifier.padding(horizontal = 2.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Row(
                verticalAlignment = Alignment.Top,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text(
                    text = story.title,
                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                    color = palette.inkPrimary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                if (selectionActive) {
                    Box(
                        modifier = Modifier
                            .size(20.dp)
                            .clip(CircleShape)
                            .background(if (isSelected) palette.accent else palette.recessedSurface)
                            .border(1.dp, if (isSelected) palette.accent else palette.hairline, CircleShape),
                        contentAlignment = Alignment.Center,
                    ) {
                        if (isSelected) {
                            Icon(
                                imageVector = Icons.Outlined.Check,
                                contentDescription = "Selected",
                                tint = palette.onAccent,
                                modifier = Modifier.size(13.dp),
                            )
                        }
                    }
                }
            }

            if (story.progress > 0f) {
                InkCurlProgressBar(progress = story.progress, height = 2.5.dp)
            }

            val statusText = buildString {
                if (story.unreadCount > 0) {
                    append("${story.unreadCount} unread")
                } else {
                    append("Caught up")
                }
                if (story.isOffline) {
                    append(" · Offline")
                }
            }
            Text(
                text = statusText,
                style = MaterialTheme.typography.bodySmall,
                color = if (story.isOffline) palette.positive else palette.inkSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = story.formatLabel,
                style = MaterialTheme.typography.labelMedium,
                color = palette.inkMuted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun SelectionActionBar(
    selectedCount: Int,
    onSelectAll: () -> Unit,
    onInvert: () -> Unit,
    onToggleOffline: () -> Unit,
    onClear: () -> Unit,
    horizontalPadding: androidx.compose.ui.unit.Dp,
) {
    val palette = MaterialTheme.inkCurl
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(palette.accentSoft)
            .padding(horizontal = horizontalPadding, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onClear) {
                Icon(Icons.Outlined.Close, contentDescription = "Cancel selection", tint = palette.inkPrimary)
            }
            Text(
                text = "$selectedCount selected",
                style = MaterialTheme.typography.titleSmall,
                color = palette.inkPrimary,
            )
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onToggleOffline) {
                Icon(Icons.Outlined.DownloadDone, contentDescription = "Toggle offline", tint = palette.accent)
            }
            IconButton(onClick = onSelectAll) {
                Icon(Icons.Outlined.SelectAll, contentDescription = "Select all", tint = palette.inkPrimary)
            }
            IconButton(onClick = onInvert) {
                Icon(Icons.Outlined.SwapHoriz, contentDescription = "Invert selection", tint = palette.inkPrimary)
            }
        }
    }
}

@Composable
private fun EmptyLibraryGuide(
    layout: AdaptiveLabLayout,
    onBrowseSources: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val palette = MaterialTheme.inkCurl
    val hPad = layout.horizontalPaddingDp.dp
    Box(
        modifier = modifier.padding(horizontal = hPad, vertical = 20.dp),
        contentAlignment = Alignment.Center,
    ) {
        if (layout.useTwoPane) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .matteCard()
                    .padding(24.dp),
                horizontalArrangement = Arrangement.spacedBy(layout.paneGapDp.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Icon(
                        imageVector = Icons.Outlined.AutoStories,
                        contentDescription = null,
                        tint = palette.accent,
                        modifier = Modifier.size(36.dp),
                    )
                    Text(
                        text = "Your reading table is quiet",
                        style = MaterialTheme.typography.headlineMedium,
                        color = palette.inkPrimary,
                    )
                    Text(
                        text = "Add local CBZ/CBR/PDF folders or keep titles from your configured sources to start building your bookshelf.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = palette.inkSecondary,
                    )
                }
                Column(
                    modifier = Modifier.weight(0.9f),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Text(
                        text = "1. Drop local volumes into InkCurl/local\n2. Or browse sources in Get New Stories\n3. Tap Keep to track chapters & offline downloads",
                        style = MaterialTheme.typography.bodyMedium,
                        color = palette.inkPrimary,
                    )
                    Button(
                        onClick = onBrowseSources,
                        modifier = Modifier.defaultMinSize(minHeight = InkCurlSpacing.minTouchTarget),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = palette.accent,
                            contentColor = palette.onAccent,
                        ),
                    ) {
                        Icon(Icons.Outlined.Explore, contentDescription = null)
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("Browse sources")
                    }
                }
            }
        } else {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .matteCard()
                    .padding(22.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Icon(
                    imageVector = Icons.Outlined.AutoStories,
                    contentDescription = null,
                    tint = palette.accent,
                    modifier = Modifier.size(34.dp),
                )
                Text(
                    text = "Your reading table is quiet",
                    style = MaterialTheme.typography.titleLarge,
                    color = palette.inkPrimary,
                )
                Text(
                    text = "Place local comic archives in your InkCurl folder or explore configured sources to keep your first story.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = palette.inkSecondary,
                )
                Button(
                    onClick = onBrowseSources,
                    modifier = Modifier
                        .fillMaxWidth()
                        .defaultMinSize(minHeight = InkCurlSpacing.minTouchTarget),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = palette.accent,
                        contentColor = palette.onAccent,
                    ),
                ) {
                    Icon(Icons.Outlined.Explore, contentDescription = null)
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("Browse sources")
                }
            }
        }
    }
}

@Composable
fun RecessedSearchBar(
    query: String,
    placeholder: String,
    onQueryChange: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val palette = MaterialTheme.inkCurl
    val shape = RoundedCornerShape(InkCurlRadius.field)
    Row(
        modifier = modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = InkCurlSpacing.minTouchTarget)
            .clip(shape)
            .background(palette.recessedSurface)
            .border(0.75.dp, palette.hairline, shape)
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Icon(
            imageVector = Icons.Outlined.Search,
            contentDescription = null,
            tint = palette.inkSecondary,
            modifier = Modifier.size(20.dp),
        )
        Box(modifier = Modifier.weight(1f)) {
            if (query.isEmpty()) {
                Text(
                    text = placeholder,
                    style = MaterialTheme.typography.bodyMedium,
                    color = palette.inkMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            BasicTextField(
                value = query,
                onValueChange = onQueryChange,
                singleLine = true,
                textStyle = MaterialTheme.typography.bodyMedium.copy(color = palette.inkPrimary),
                cursorBrush = SolidColor(palette.accent),
                modifier = Modifier.fillMaxWidth(),
            )
        }
        if (query.isNotEmpty()) {
            IconButton(
                onClick = { onQueryChange("") },
                modifier = Modifier.size(32.dp),
            ) {
                Icon(
                    imageVector = Icons.Outlined.Close,
                    contentDescription = "Clear search",
                    tint = palette.inkSecondary,
                    modifier = Modifier.size(18.dp),
                )
            }
        }
    }
}
