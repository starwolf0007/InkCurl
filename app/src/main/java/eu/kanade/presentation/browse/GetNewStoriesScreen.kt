package eu.kanade.presentation.browse

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.staggeredgrid.LazyVerticalStaggeredGrid
import androidx.compose.foundation.lazy.staggeredgrid.StaggeredGridCells
import androidx.compose.foundation.lazy.staggeredgrid.StaggeredGridItemSpan
import androidx.compose.foundation.lazy.staggeredgrid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import eu.kanade.presentation.manga.components.BookPresentationFormat
import eu.kanade.presentation.manga.components.COVER_PLACEHOLDER_ASPECT
import eu.kanade.presentation.manga.components.PhysicalBookCover
import eu.kanade.presentation.theme.LocalFloatingNavHeight
import eu.kanade.presentation.theme.glassChrome
import eu.kanade.presentation.theme.inkSelectedChipColors
import eu.kanade.presentation.theme.paperBackground
import eu.kanade.presentation.util.formatChapterNumber
import eu.kanade.tachiyomi.source.Source
import eu.kanade.tachiyomi.ui.browse.source.globalsearch.SearchViewModel
import eu.kanade.tachiyomi.ui.browse.source.globalsearch.SourceFilter
import eu.kanade.tachiyomi.util.lang.toTimestampString
import mihon.icons.materialsymbols.MaterialSymbols
import mihon.icons.materialsymbols.rounded.Search
import tachiyomi.domain.history.model.HistoryWithRelations
import tachiyomi.domain.manga.model.Manga
import tachiyomi.i18n.MR
import tachiyomi.presentation.core.components.adaptive.AdaptiveContentContainer
import tachiyomi.presentation.core.components.adaptive.AdaptiveGridMath
import tachiyomi.presentation.core.i18n.stringResource

/**
 * Get New Stories landing: one fake-glass search pill with the scope line directly under it,
 * 48dp All / Manga / Comics scope chips, and — before any search — an art-forward adaptive
 * multi-column "Jump back in" cover grid of recently sampled titles.
 */
@Composable
fun GetNewStoriesScreen(
    state: SearchViewModel.State,
    jumpBackIn: List<HistoryWithRelations>,
    contentPadding: PaddingValues,
    onChangeSearchQuery: (String?) -> Unit,
    onSearch: () -> Unit,
    onChangeSearchFilter: (SourceFilter) -> Unit,
    getManga: @Composable (Manga) -> State<Manga>,
    onClickSource: (Source) -> Unit,
    onClickItem: (Manga) -> Unit,
    onLongClickItem: (Manga) -> Unit,
    onClickJumpBackIn: (Long) -> Unit,
) {
    val floatingNavHeight = LocalFloatingNavHeight.current
    val bottomClearance = contentPadding.calculateBottomPadding() + floatingNavHeight + 16.dp

    AdaptiveContentContainer(
        modifier = Modifier.background(MaterialTheme.paperBackground),
        maxContentWidth = 960.dp,
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(
                    top = contentPadding.calculateTopPadding(),
                    start = contentPadding.calculateStartPadding(LocalLayoutDirection.current),
                    end = contentPadding.calculateEndPadding(LocalLayoutDirection.current),
                ),
        ) {
            OutlinedTextField(
                value = state.searchQuery ?: "",
                onValueChange = onChangeSearchQuery,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 8.dp)
                    .glassChrome(RoundedCornerShape(28.dp)),
                placeholder = { Text(text = stringResource(MR.strings.action_global_search_hint)) },
                leadingIcon = {
                    Icon(
                        imageVector = MaterialSymbols.Rounded.Search,
                        contentDescription = null,
                    )
                },
                singleLine = true,
                shape = RoundedCornerShape(28.dp),
                colors = OutlinedTextFieldDefaults.colors(
                    unfocusedContainerColor = Color.Transparent,
                    focusedContainerColor = Color.Transparent,
                    unfocusedBorderColor = Color.Transparent,
                    focusedBorderColor = Color.Transparent,
                ),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { onSearch() }),
            )

            val scopeRes = when (state.sourceFilter) {
                SourceFilter.MangaOnly -> MR.strings.get_new_stories_scope_manga
                SourceFilter.ComicsOnly -> MR.strings.get_new_stories_scope_comics
                else -> MR.strings.get_new_stories_scope_all
            }
            Text(
                text = stringResource(scopeRes),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 16.dp),
            )

            Row(
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                FilterChip(
                    selected = state.sourceFilter == SourceFilter.All,
                    onClick = { onChangeSearchFilter(SourceFilter.All) },
                    label = { Text(text = stringResource(MR.strings.all)) },
                    colors = inkSelectedChipColors(),
                    modifier = Modifier.heightIn(min = 48.dp),
                )
                FilterChip(
                    selected = state.sourceFilter == SourceFilter.MangaOnly,
                    onClick = { onChangeSearchFilter(SourceFilter.MangaOnly) },
                    label = { Text(text = stringResource(MR.strings.label_manga)) },
                    colors = inkSelectedChipColors(),
                    modifier = Modifier.heightIn(min = 48.dp),
                )
                FilterChip(
                    selected = state.sourceFilter == SourceFilter.ComicsOnly,
                    onClick = { onChangeSearchFilter(SourceFilter.ComicsOnly) },
                    label = { Text(text = stringResource(MR.strings.label_comics)) },
                    colors = inkSelectedChipColors(),
                    modifier = Modifier.heightIn(min = 48.dp),
                )
            }

            if (state.items.isEmpty()) {
                DiscoveryContent(
                    jumpBackIn = jumpBackIn,
                    bottomPadding = bottomClearance,
                    onClickJumpBackIn = onClickJumpBackIn,
                )
            } else {
                GlobalSearchContent(
                    items = state.filteredItems,
                    contentPadding = PaddingValues(bottom = bottomClearance),
                    getManga = getManga,
                    onClickSource = onClickSource,
                    onClickItem = onClickItem,
                    onLongClickItem = onLongClickItem,
                )
            }
        }
    }
}

@Composable
private fun DiscoveryContent(
    jumpBackIn: List<HistoryWithRelations>,
    bottomPadding: Dp,
    onClickJumpBackIn: (Long) -> Unit,
) {
    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val columns = AdaptiveGridMath.computeColumns(
            availableWidthDp = (maxWidth - 32.dp).value.coerceAtLeast(1f),
            minCardWidthDp = 152f,
            minColumns = 2,
            maxColumns = 5,
        )
        LazyVerticalStaggeredGrid(
            columns = StaggeredGridCells.Fixed(columns),
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(
                start = 16.dp,
                end = 16.dp,
                bottom = bottomPadding,
            ),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalItemSpacing = 14.dp,
        ) {
            item(key = "discovery_hint", span = StaggeredGridItemSpan.FullLine) {
                Text(
                    text = stringResource(MR.strings.get_new_stories_discovery_hint),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(vertical = 6.dp),
                )
            }
            if (jumpBackIn.isNotEmpty()) {
                item(key = "jump_back_in_header", span = StaggeredGridItemSpan.FullLine) {
                    Text(
                        text = stringResource(MR.strings.label_jump_back_in),
                        style = MaterialTheme.typography.titleMedium.copy(
                            fontSize = 18.sp,
                            fontWeight = FontWeight.SemiBold,
                        ),
                        modifier = Modifier.padding(top = 12.dp, bottom = 4.dp),
                    )
                }
                items(jumpBackIn, key = { it.mangaId }) { entry ->
                    JumpBackInCard(
                        entry = entry,
                        onClick = { onClickJumpBackIn(entry.mangaId) },
                    )
                }
            }
        }
    }
}

@Composable
private fun JumpBackInCard(
    entry: HistoryWithRelations,
    onClick: () -> Unit,
) {
    var aspect by remember(entry.mangaId) { mutableFloatStateOf(COVER_PLACEHOLDER_ASPECT) }
    val readAt = remember(entry.readAt) { entry.readAt?.toTimestampString() ?: "" }

    Column(
        modifier = Modifier
            .clip(RoundedCornerShape(12.dp))
            .clickable(onClick = onClick)
            .padding(4.dp),
    ) {
        PhysicalBookCover(
            data = entry.coverData,
            aspectRatio = aspect,
            format = BookPresentationFormat.BOOK,
            modifier = Modifier.fillMaxWidth(),
            onAspectLearned = { learned -> aspect = learned },
        )
        Text(
            text = entry.title,
            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Medium),
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(top = 6.dp),
        )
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
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(top = 2.dp),
        )
    }
}
