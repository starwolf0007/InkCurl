package app.inkcurl.designlab.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.BookmarkAdd
import androidx.compose.material.icons.outlined.BookmarkAdded
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.outlined.PushPin
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.inkcurl.designlab.adaptive.AdaptiveLabLayout
import app.inkcurl.designlab.adaptive.FoldPosture
import app.inkcurl.designlab.model.DownloadPolicy
import app.inkcurl.designlab.model.EditorialCoverArt
import app.inkcurl.designlab.model.SampleLabCatalog
import app.inkcurl.designlab.model.SampleSource
import app.inkcurl.designlab.model.SampleStory
import app.inkcurl.designlab.model.StoryMedium
import app.inkcurl.designlab.theme.InkCurlFilterChip
import app.inkcurl.designlab.theme.InkCurlRadius
import app.inkcurl.designlab.theme.InkCurlSectionHeader
import app.inkcurl.designlab.theme.InkCurlSkeletonBlock
import app.inkcurl.designlab.theme.InkCurlSpacing
import app.inkcurl.designlab.theme.inkCurl
import app.inkcurl.designlab.theme.matteCard

enum class DiscoveryScope(val label: String) {
    All("All Sources"),
    Manga("Manga"),
    Comics("Comics"),
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun GetNewStoriesScreen(
    stories: List<SampleStory>,
    sources: List<SampleSource>,
    layout: AdaptiveLabLayout,
    listState: LazyListState,
    query: String,
    onQueryChange: (String) -> Unit,
    scope: DiscoveryScope,
    onScopeChange: (DiscoveryScope) -> Unit,
    withResultsOnly: Boolean,
    onToggleWithResultsOnly: () -> Unit,
    selectedSourceId: Long?,
    onSelectSource: (Long?) -> Unit,
    simulateLoading: Boolean,
    simulateSourceError: Boolean,
    onRetryError: () -> Unit,
    showHingeGuide: Boolean,
    onKeepStory: (storyId: Long, shelf: String, policy: DownloadPolicy) -> Unit,
    onOpenReader: (SampleStory) -> Unit,
    modifier: Modifier = Modifier,
) {
    val palette = MaterialTheme.inkCurl
    val hPad = layout.horizontalPaddingDp.dp
    var pendingKeepStory by remember { mutableStateOf<SampleStory?>(null) }

    val scopedSources = remember(sources, scope) {
        sources.filter { src ->
            when (scope) {
                DiscoveryScope.All -> true
                DiscoveryScope.Manga -> src.medium == null || src.medium == StoryMedium.Manga
                DiscoveryScope.Comics -> src.medium == null || src.medium == StoryMedium.Comics
            }
        }
    }

    val jumpBackIn = remember(stories) {
        stories.filter { !it.isKept && it.lastReadLabel != null }
    }

    val isSearching = query.isNotBlank() || selectedSourceId != null || simulateLoading

    val groupedResults = remember(stories, scopedSources, query, selectedSourceId, withResultsOnly) {
        val q = query.trim().lowercase()
        val targetSources = if (selectedSourceId != null) {
            scopedSources.filter { it.id == selectedSourceId }
        } else {
            scopedSources
        }
        targetSources.mapNotNull { source ->
            val hits = stories.filter { s ->
                s.sourceId == source.id &&
                    (q.isEmpty() || s.title.lowercase().contains(q) || s.creator.lowercase().contains(q))
            }
            if (withResultsOnly && hits.isEmpty()) null else source to hits
        }
    }

    LazyColumn(
        state = listState,
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(
            start = hPad,
            end = hPad,
            top = 8.dp,
            bottom = 28.dp,
        ),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        item(key = "discovery_controls") {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                RecessedSearchBar(
                    query = query,
                    placeholder = "Search configured sample sources…",
                    onQueryChange = onQueryChange,
                )

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    InkCurlFilterChip(
                        label = "All",
                        count = sources.size,
                        selected = scope == DiscoveryScope.All,
                        onClick = { onScopeChange(DiscoveryScope.All) },
                    )
                    InkCurlFilterChip(
                        label = "Manga",
                        count = sources.count { it.medium == null || it.medium == StoryMedium.Manga },
                        selected = scope == DiscoveryScope.Manga,
                        onClick = { onScopeChange(DiscoveryScope.Manga) },
                    )
                    InkCurlFilterChip(
                        label = "Comics",
                        count = sources.count { it.medium == null || it.medium == StoryMedium.Comics },
                        selected = scope == DiscoveryScope.Comics,
                        onClick = { onScopeChange(DiscoveryScope.Comics) },
                    )
                    if (isSearching) {
                        InkCurlFilterChip(
                            label = "With results",
                            selected = withResultsOnly,
                            onClick = onToggleWithResultsOnly,
                        )
                    }
                    if (selectedSourceId != null) {
                        val srcName = sources.firstOrNull { it.id == selectedSourceId }?.name ?: "Source"
                        InkCurlFilterChip(
                            label = "Clear: $srcName",
                            selected = true,
                            onClick = { onSelectSource(null) },
                        )
                    }
                }
            }
        }

        if (simulateLoading) {
            item(key = "loading_skeletons") {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    InkCurlSectionHeader(
                        title = "Searching ${scopedSources.size} sources…",
                        subtitle = "Prototype loading skeleton state",
                    )
                    repeat(2) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .matteCard()
                                .padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            InkCurlSkeletonBlock(
                                modifier = Modifier
                                    .width(180.dp)
                                    .height(18.dp),
                                radius = 6.dp,
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                repeat(layout.discoveryResultColumns().coerceAtMost(3)) {
                                    Column(
                                        modifier = Modifier.weight(1f),
                                        verticalArrangement = Arrangement.spacedBy(8.dp),
                                    ) {
                                        InkCurlSkeletonBlock(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .height(148.dp),
                                        )
                                        InkCurlSkeletonBlock(
                                            modifier = Modifier
                                                .fillMaxWidth(0.8f)
                                                .height(14.dp),
                                            radius = 4.dp,
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        } else if (!isSearching) {
            // Adaptive Discovery Landing: Two-pane on Razr Inner / Tablet, single column on Compact
            item(key = "discovery_landing") {
                if (layout.useTwoPane) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.Top,
                    ) {
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            InkCurlSectionHeader(
                                title = "Your Sources",
                                subtitle = "Configured sample sources · tap to browse",
                            )
                            scopedSources.forEach { src ->
                                SourceDirectoryCard(
                                    source = src,
                                    onClick = { onSelectSource(src.id) },
                                )
                            }
                        }

                        Box(
                            modifier = Modifier.width(layout.paneGapDp.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            if (showHingeGuide && layout.posture == FoldPosture.Book) {
                                Box(
                                    modifier = Modifier
                                        .width(2.dp)
                                        .height(220.dp)
                                        .background(palette.accent.copy(alpha = 0.4f)),
                                )
                            }
                        }

                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            InkCurlSectionHeader(
                                title = "Jump Back In",
                                subtitle = "Recently sampled before keeping",
                            )
                            jumpBackIn.forEach { story ->
                                JumpBackInCard(
                                    story = story,
                                    onOpen = { onOpenReader(story) },
                                    onKeep = { pendingKeepStory = story },
                                )
                            }
                        }
                    }
                } else {
                    Column(verticalArrangement = Arrangement.spacedBy(18.dp)) {
                        if (jumpBackIn.isNotEmpty()) {
                            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                InkCurlSectionHeader(
                                    title = "Jump Back In",
                                    subtitle = "Recently sampled stories (Sample)",
                                )
                                jumpBackIn.forEach { story ->
                                    JumpBackInCard(
                                        story = story,
                                        onOpen = { onOpenReader(story) },
                                        onKeep = { pendingKeepStory = story },
                                    )
                                }
                            }
                        }

                        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            InkCurlSectionHeader(
                                title = "Your Sources",
                                subtitle = "Local & configured sample sources",
                            )
                            scopedSources.forEach { src ->
                                SourceDirectoryCard(
                                    source = src,
                                    onClick = { onSelectSource(src.id) },
                                )
                            }
                        }
                    }
                }
            }
        } else {
            // Search / Source Results View
            if (simulateSourceError) {
                item(key = "error_card") {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .matteCard()
                            .padding(14.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.ErrorOutline,
                            contentDescription = null,
                            tint = palette.warning,
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Open Graphic Classics (Sample) timed out",
                                style = MaterialTheme.typography.titleSmall,
                                color = palette.inkPrimary,
                            )
                            Text(
                                text = "Other configured sources remain unaffected.",
                                style = MaterialTheme.typography.bodySmall,
                                color = palette.inkSecondary,
                            )
                        }
                        OutlinedButton(onClick = onRetryError) {
                            Icon(
                                imageVector = Icons.Outlined.Refresh,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp),
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Retry")
                        }
                    }
                }
            }

            if (groupedResults.isEmpty() || groupedResults.all { it.second.isEmpty() }) {
                item(key = "empty_search") {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .matteCard()
                            .padding(20.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(
                            text = "No matching stories found",
                            style = MaterialTheme.typography.titleMedium,
                            color = palette.inkPrimary,
                        )
                        Text(
                            text = "Try broadening the Manga/Comics filter or clearing the source filter.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = palette.inkSecondary,
                        )
                        OutlinedButton(
                            onClick = {
                                onQueryChange("")
                                onSelectSource(null)
                                onScopeChange(DiscoveryScope.All)
                            },
                        ) {
                            Text("Reset discovery search")
                        }
                    }
                }
            } else {
                groupedResults.forEach { (source, hits) ->
                    item(key = "source_result_${source.id}") {
                        SourceResultGroup(
                            source = source,
                            stories = hits,
                            columns = layout.discoveryResultColumns(),
                            onOpen = onOpenReader,
                            onKeepClick = { story -> pendingKeepStory = story },
                        )
                    }
                }
            }
        }
    }

    pendingKeepStory?.let { story ->
        KeepStoryBottomSheet(
            story = story,
            onDismiss = { pendingKeepStory = null },
            onConfirm = { shelf, policy ->
                onKeepStory(story.id, shelf, policy)
                pendingKeepStory = null
            },
        )
    }
}

@Composable
private fun SourceDirectoryCard(
    source: SampleSource,
    onClick: () -> Unit,
) {
    val palette = MaterialTheme.inkCurl
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = 56.dp)
            .matteCard(radius = InkCurlRadius.chip)
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            imageVector = if (source.isLocal) Icons.Outlined.FolderOpen else Icons.Outlined.PushPin,
            contentDescription = null,
            tint = if (source.isPinned) palette.accent else palette.inkSecondary,
            modifier = Modifier.size(20.dp),
        )
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                text = source.name,
                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                color = palette.inkPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = "${source.language} · ${source.medium?.label ?: "Manga & Comics"}",
                style = MaterialTheme.typography.bodySmall,
                color = palette.inkSecondary,
            )
        }
        Text(
            text = "Browse →",
            style = MaterialTheme.typography.labelLarge,
            color = palette.accent,
        )
    }
}

@Composable
private fun JumpBackInCard(
    story: SampleStory,
    onOpen: () -> Unit,
    onKeep: () -> Unit,
) {
    val palette = MaterialTheme.inkCurl
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .matteCard()
            .clickable(onClick = onOpen)
            .padding(12.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(modifier = Modifier.width(64.dp)) {
            EditorialCoverArt(story = story)
        }
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(
                text = story.title,
                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                color = palette.inkPrimary,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = "${story.sourceName} · ${story.lastReadLabel ?: "Sampled"}",
                style = MaterialTheme.typography.bodySmall,
                color = palette.inkSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(modifier = Modifier.height(2.dp))
            KeepActionButton(
                isKept = story.isKept,
                onClick = onKeep,
            )
        }
    }
}

@Composable
private fun SourceResultGroup(
    source: SampleSource,
    stories: List<SampleStory>,
    columns: Int,
    onOpen: (SampleStory) -> Unit,
    onKeepClick: (SampleStory) -> Unit,
) {
    val palette = MaterialTheme.inkCurl
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = source.name,
                style = MaterialTheme.typography.titleMedium,
                color = palette.inkPrimary,
                modifier = Modifier.weight(1f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = "${stories.size} ${if (stories.size == 1) "title" else "titles"}",
                style = MaterialTheme.typography.labelMedium,
                color = palette.inkSecondary,
            )
        }

        if (stories.isEmpty()) {
            Text(
                text = "No results in this source.",
                style = MaterialTheme.typography.bodySmall,
                color = palette.inkMuted,
            )
        } else {
            val rows = stories.chunked(columns)
            Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                rows.forEach { rowItems ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        rowItems.forEach { story ->
                            Column(
                                modifier = Modifier
                                    .weight(1f)
                                    .clickable { onOpen(story) },
                                verticalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                EditorialCoverArt(story = story)
                                Text(
                                    text = story.title,
                                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                                    color = palette.inkPrimary,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    text = "${story.creator} · ${story.formatLabel}",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = palette.inkSecondary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                KeepActionButton(
                                    isKept = story.isKept,
                                    onClick = { onKeepClick(story) },
                                    modifier = Modifier.fillMaxWidth(),
                                )
                            }
                        }
                        repeat(columns - rowItems.size) {
                            Spacer(modifier = Modifier.weight(1f))
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun KeepActionButton(
    isKept: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val palette = MaterialTheme.inkCurl
    val shape = RoundedCornerShape(InkCurlRadius.pill)
    Surface(
        modifier = modifier
            .defaultMinSize(minHeight = 40.dp)
            .clip(shape)
            .clickable(onClick = onClick),
        shape = shape,
        color = if (isKept) palette.accentSoft else palette.accent,
        border = if (isKept) BorderStroke(1.dp, palette.accent.copy(alpha = 0.5f)) else null,
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center,
        ) {
            Icon(
                imageVector = if (isKept) Icons.Outlined.BookmarkAdded else Icons.Outlined.BookmarkAdd,
                contentDescription = null,
                tint = if (isKept) palette.accent else palette.onAccent,
                modifier = Modifier.size(16.dp),
            )
            Spacer(modifier = Modifier.width(6.dp))
            Text(
                text = if (isKept) "Kept" else "Keep",
                style = MaterialTheme.typography.labelLarge,
                color = if (isKept) palette.accent else palette.onAccent,
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun KeepStoryBottomSheet(
    story: SampleStory,
    onDismiss: () -> Unit,
    onConfirm: (String, DownloadPolicy) -> Unit,
) {
    val palette = MaterialTheme.inkCurl
    var selectedShelf by remember(story.id) { mutableStateOf(story.shelf) }
    var selectedPolicy by remember(story.id) { mutableStateOf(story.downloadPolicy) }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = palette.cardSurface,
        contentColor = palette.inkPrimary,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Text(
                text = if (story.isKept) "Manage Kept Story" else "Keep in Library",
                style = MaterialTheme.typography.titleLarge,
                color = palette.inkPrimary,
            )
            Text(
                text = "${story.title} · ${story.sourceName}",
                style = MaterialTheme.typography.bodyMedium,
                color = palette.inkSecondary,
            )

            Text(
                text = "SHELF CATEGORY",
                style = MaterialTheme.typography.labelMedium,
                color = palette.inkMuted,
            )
            Row(
                modifier = Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                SampleLabCatalog.shelves.filter { it != "All Shelves" }.forEach { shelf ->
                    InkCurlFilterChip(
                        label = shelf,
                        selected = selectedShelf == shelf,
                        onClick = { selectedShelf = shelf },
                    )
                }
            }

            Text(
                text = "DOWNLOAD BEHAVIOR (KEEPDOWNLOADS MODEL)",
                style = MaterialTheme.typography.labelMedium,
                color = palette.inkMuted,
            )
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                DownloadPolicy.entries.forEach { policy ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(InkCurlRadius.chip))
                            .clickable { selectedPolicy = policy }
                            .padding(vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(
                            selected = selectedPolicy == policy,
                            onClick = { selectedPolicy = policy },
                        )
                        Column {
                            Text(
                                text = policy.label,
                                style = MaterialTheme.typography.bodyMedium,
                                color = palette.inkPrimary,
                            )
                            Text(
                                text = policy.detail,
                                style = MaterialTheme.typography.bodySmall,
                                color = palette.inkSecondary,
                            )
                        }
                    }
                }
            }

            Button(
                onClick = { onConfirm(selectedShelf, selectedPolicy) },
                modifier = Modifier
                    .fillMaxWidth()
                    .defaultMinSize(minHeight = InkCurlSpacing.minTouchTarget),
                colors = ButtonDefaults.buttonColors(
                    containerColor = palette.accent,
                    contentColor = palette.onAccent,
                ),
            ) {
                Text(if (story.isKept) "Save Keep Settings" else "Keep & Add to Library")
            }
        }
    }
}
