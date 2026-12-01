package eu.kanade.tachiyomi.ui.browse.source.globalsearch

import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import cafe.adriel.voyager.core.screen.Screen
import cafe.adriel.voyager.navigator.LocalNavigator
import cafe.adriel.voyager.navigator.currentOrThrow
import dev.zacsweers.metrox.viewmodel.metroViewModel
import eu.kanade.presentation.browse.GetNewStoriesScreen
import eu.kanade.presentation.category.components.ChangeCategoryDialog
import eu.kanade.presentation.components.KeepSheet
import eu.kanade.presentation.components.TabContent
import eu.kanade.presentation.manga.DuplicateMangaDialog
import eu.kanade.presentation.util.rememberAdaptiveWindowLayout
import eu.kanade.presentation.util.rememberTabletUiMode
import eu.kanade.tachiyomi.ui.browse.source.browse.BrowseSourceScreen
import eu.kanade.tachiyomi.ui.category.CategoryScreen
import eu.kanade.tachiyomi.ui.manga.MangaScreen
import kotlinx.coroutines.flow.collectLatest
import mihon.feature.migration.dialog.MigrateMangaDialog
import tachiyomi.core.common.i18n.stringResource
import tachiyomi.i18n.MR

@Composable
fun Screen.getNewStoriesTab(
    onOpenSourcesTab: () -> Unit = {},
): TabContent {
    val navigator = LocalNavigator.currentOrThrow
    val context = LocalContext.current
    val viewModel = metroViewModel<GetNewStoriesViewModel>()
    val state by viewModel.state.collectAsStateWithLifecycle()
    val discoverySources by viewModel.discoverySources.collectAsStateWithLifecycle()
    val domainSourcesById by viewModel.domainSourcesById.collectAsStateWithLifecycle()
    val jumpBackIn by viewModel.jumpBackIn.collectAsStateWithLifecycle()
    val keepDialog by viewModel.keepDialog.collectAsStateWithLifecycle()

    return TabContent(
        // Short tab label ("Browse") — the screen header already carries the full
        // "Get New Stories" name, so the tab row never needs to ellipsise it.
        titleRes = MR.strings.label_browse,
        content = { contentPadding, snackbarHostState ->
            val tabletUiMode = rememberTabletUiMode()
            val adaptiveLayout = rememberAdaptiveWindowLayout(tabletUiMode = tabletUiMode)
            val discoveryListState = rememberLazyListState()
            val resultsListState = rememberLazyListState()

            LaunchedEffect(Unit) {
                viewModel.events.collectLatest { event ->
                    when (event) {
                        is GetNewStoriesViewModel.Event.Kept -> {
                            snackbarHostState.showSnackbar(
                                context.stringResource(MR.strings.get_new_stories_kept_snackbar, event.title),
                            )
                        }
                    }
                }
            }

            GetNewStoriesScreen(
                state = state,
                discoverySources = discoverySources,
                domainSourcesById = domainSourcesById,
                jumpBackIn = jumpBackIn,
                contentPadding = contentPadding,
                adaptiveLayout = adaptiveLayout,
                discoveryListState = discoveryListState,
                resultsListState = resultsListState,
                onChangeSearchQuery = viewModel::updateSearchQuery,
                onSearch = { viewModel.search() },
                onClearSearch = viewModel::clearSearch,
                onChangeSearchFilter = viewModel::setSourceFilter,
                onToggleOnlyResults = viewModel::toggleFilterResults,
                onRetrySource = viewModel::retrySource,
                getManga = { viewModel.getManga(it) },
                onClickSource = {
                    navigator.push(BrowseSourceScreen(it.id, state.searchQuery))
                },
                onClickDiscoverySource = { sourceId ->
                    navigator.push(BrowseSourceScreen(sourceId, null))
                },
                onOpenSourcesTab = onOpenSourcesTab,
                onClickItem = { navigator.push(MangaScreen(it.id, true)) },
                onLongClickItem = { navigator.push(MangaScreen(it.id, true)) },
                onClickKeepManga = viewModel::keep,
                onClickJumpBackIn = { navigator.push(MangaScreen(it)) },
                getLearnedAspect = viewModel::learnedCoverAspect,
                onAspectLearned = viewModel::onCoverAspectLearned,
            )

            val onDismissKeep = viewModel::dismissKeepDialog
            when (val dialog = keepDialog) {
                is GetNewStoriesViewModel.KeepDialog.Keep -> {
                    KeepSheet(
                        title = dialog.title,
                        onDismissRequest = onDismissKeep,
                        onConfirm = { behavior, remember ->
                            viewModel.confirmKeep(dialog.mangaId, behavior, remember)
                        },
                    )
                }
                is GetNewStoriesViewModel.KeepDialog.DuplicateManga -> {
                    DuplicateMangaDialog(
                        duplicates = dialog.duplicates,
                        onDismissRequest = onDismissKeep,
                        onConfirm = { viewModel.addFavorite(dialog.manga) },
                        onOpenManga = { navigator.push(MangaScreen(it.id)) },
                        onMigrate = { viewModel.showMigrateDialog(dialog.manga, it) },
                    )
                }
                is GetNewStoriesViewModel.KeepDialog.ChangeCategory -> {
                    ChangeCategoryDialog(
                        initialSelection = dialog.initialSelection,
                        onDismissRequest = onDismissKeep,
                        onEditCategories = { navigator.push(CategoryScreen()) },
                        onConfirm = { include, _ ->
                            viewModel.moveMangaToCategoriesAndAddToLibrary(dialog.manga, include)
                        },
                    )
                }
                is GetNewStoriesViewModel.KeepDialog.Migrate -> {
                    MigrateMangaDialog(
                        current = dialog.current,
                        target = dialog.target,
                        onClickTitle = { navigator.push(MangaScreen(dialog.current.id)) },
                        onDismissRequest = onDismissKeep,
                    )
                }
                null -> {}
            }
        },
    )
}
