package eu.kanade.tachiyomi.ui.browse.source.globalsearch

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import cafe.adriel.voyager.core.screen.Screen
import cafe.adriel.voyager.navigator.LocalNavigator
import cafe.adriel.voyager.navigator.currentOrThrow
import dev.zacsweers.metrox.viewmodel.metroViewModel
import eu.kanade.presentation.browse.GetNewStoriesScreen
import eu.kanade.presentation.components.TabContent
import eu.kanade.tachiyomi.ui.browse.source.browse.BrowseSourceScreen
import eu.kanade.tachiyomi.ui.manga.MangaScreen
import tachiyomi.i18n.MR

@Composable
fun Screen.getNewStoriesTab(): TabContent {
    val navigator = LocalNavigator.currentOrThrow
    val viewModel = metroViewModel<GetNewStoriesViewModel>()
    val state by viewModel.state.collectAsStateWithLifecycle()
    val jumpBackIn by viewModel.jumpBackIn.collectAsStateWithLifecycle()

    return TabContent(
        // Short tab label ("Browse") — the screen header already carries the full
        // "Get New Stories" name, so the tab row never needs to ellipsise it.
        titleRes = MR.strings.label_browse,
        content = { contentPadding, _ ->
            GetNewStoriesScreen(
                state = state,
                jumpBackIn = jumpBackIn,
                contentPadding = contentPadding,
                onChangeSearchQuery = viewModel::updateSearchQuery,
                onSearch = { viewModel.search() },
                onChangeSearchFilter = viewModel::setSourceFilter,
                getManga = { viewModel.getManga(it) },
                onClickSource = {
                    navigator.push(BrowseSourceScreen(it.id, state.searchQuery))
                },
                onClickItem = { navigator.push(MangaScreen(it.id, true)) },
                onLongClickItem = { navigator.push(MangaScreen(it.id, true)) },
                onClickJumpBackIn = { navigator.push(MangaScreen(it)) },
            )
        },
    )
}
