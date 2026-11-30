package eu.kanade.presentation.browse

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import eu.kanade.tachiyomi.source.Source
import eu.kanade.tachiyomi.ui.browse.source.globalsearch.SearchViewModel
import eu.kanade.tachiyomi.ui.browse.source.globalsearch.SourceFilter
import mihon.icons.materialsymbols.MaterialSymbols
import mihon.icons.materialsymbols.rounded.Search
import tachiyomi.domain.manga.model.Manga
import tachiyomi.i18n.MR
import tachiyomi.presentation.core.i18n.stringResource

/**
 * Get New Stories landing: one search box, All / Manga / Comics scope chips, and a scope line
 * that is always visible so the current search scope is never ambiguous. Results reuse the
 * global-search content list.
 */
@Composable
fun GetNewStoriesScreen(
    state: SearchViewModel.State,
    contentPadding: PaddingValues,
    onChangeSearchQuery: (String?) -> Unit,
    onSearch: () -> Unit,
    onChangeSearchFilter: (SourceFilter) -> Unit,
    getManga: @Composable (Manga) -> State<Manga>,
    onClickSource: (Source) -> Unit,
    onClickItem: (Manga) -> Unit,
    onLongClickItem: (Manga) -> Unit,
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
                .padding(horizontal = 16.dp, vertical = 8.dp),
            placeholder = { Text(text = stringResource(MR.strings.action_global_search_hint)) },
            leadingIcon = {
                Icon(
                    imageVector = MaterialSymbols.Rounded.Search,
                    contentDescription = null,
                )
            },
            singleLine = true,
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(onSearch = { onSearch() }),
        )

        Row(
            modifier = Modifier.padding(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            FilterChip(
                selected = state.sourceFilter == SourceFilter.All,
                onClick = { onChangeSearchFilter(SourceFilter.All) },
                label = { Text(text = stringResource(MR.strings.all)) },
            )
            FilterChip(
                selected = state.sourceFilter == SourceFilter.MangaOnly,
                onClick = { onChangeSearchFilter(SourceFilter.MangaOnly) },
                label = { Text(text = stringResource(MR.strings.label_manga)) },
            )
            FilterChip(
                selected = state.sourceFilter == SourceFilter.ComicsOnly,
                onClick = { onChangeSearchFilter(SourceFilter.ComicsOnly) },
                label = { Text(text = stringResource(MR.strings.label_comics)) },
            )
        }

        val scopeRes = when (state.sourceFilter) {
            SourceFilter.MangaOnly -> MR.strings.get_new_stories_scope_manga
            SourceFilter.ComicsOnly -> MR.strings.get_new_stories_scope_comics
            else -> MR.strings.get_new_stories_scope_all
        }
        Text(
            text = stringResource(scopeRes),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
        )

        GlobalSearchContent(
            items = state.filteredItems,
            contentPadding = PaddingValues(bottom = contentPadding.calculateBottomPadding()),
            getManga = getManga,
            onClickSource = onClickSource,
            onClickItem = onClickItem,
            onLongClickItem = onLongClickItem,
        )
    }
}
