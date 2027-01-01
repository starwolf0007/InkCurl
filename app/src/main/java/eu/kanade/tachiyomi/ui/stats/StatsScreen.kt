package eu.kanade.tachiyomi.ui.stats

import android.content.Intent
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import cafe.adriel.voyager.navigator.LocalNavigator
import cafe.adriel.voyager.navigator.currentOrThrow
import dev.zacsweers.metrox.viewmodel.metroViewModel
import eu.kanade.presentation.components.AppBar
import eu.kanade.presentation.more.stats.StatsScreenContent
import eu.kanade.presentation.more.stats.StatsScreenState
import eu.kanade.presentation.util.Screen
import mihon.icons.materialsymbols.MaterialSymbols
import mihon.icons.materialsymbols.rounded.Share
import tachiyomi.i18n.*
import tachiyomi.i18n.MR
import tachiyomi.presentation.core.components.material.Scaffold
import tachiyomi.presentation.core.i18n.stringResource
import tachiyomi.presentation.core.screens.EmptyScreen
import tachiyomi.presentation.core.screens.LoadingScreen

class StatsScreen : Screen() {

    @Composable
    override fun Content() {
        val navigator = LocalNavigator.currentOrThrow
        val context = LocalContext.current

        val viewModel = metroViewModel<StatsViewModel>()
        val state by viewModel.state.collectAsState()

        Scaffold(
            topBar = { scrollBehavior ->
                AppBar(
                    title = stringResource(MR.strings.label_stats),
                    navigateUp = navigator::pop,
                    scrollBehavior = scrollBehavior,
                    actions = {
                        val success = state as? StatsScreenState.Success
                        if (success != null) {
                            IconButton(
                                onClick = {
                                    val unlockedCount = success.milestones.count { it.unlocked }
                                    val shareText = buildString {
                                        append("${success.companion.displayName} — ")
                                        append("Lv ${success.companion.level} ${success.companion.stageTitle}\n")
                                        append("${success.overview.libraryMangaCount} titles · ")
                                        append("${success.chapters.readChapterCount} chapters read · ")
                                        append("Best streak: ${success.companion.bestStreakDays}d · ")
                                        append("$unlockedCount/${success.milestones.size} medallions earned")
                                    }
                                    val intent = Intent(Intent.ACTION_SEND).apply {
                                        type = "text/plain"
                                        putExtra(Intent.EXTRA_TEXT, shareText)
                                    }
                                    context.startActivity(Intent.createChooser(intent, null))
                                },
                            ) {
                                Icon(
                                    imageVector = MaterialSymbols.Rounded.Share,
                                    contentDescription = "Share reading stats",
                                )
                            }
                        }
                    },
                )
            },
        ) { paddingValues ->
            when (val current = state) {
                StatsScreenState.Loading -> LoadingScreen()
                StatsScreenState.ProfileUnavailable -> EmptyScreen(
                    stringRes = MR.strings.reader_profile_load_failed,
                    modifier = Modifier.padding(paddingValues),
                )
                is StatsScreenState.Success -> StatsScreenContent(
                    state = current,
                    paddingValues = paddingValues,
                    onDismissUnlock = viewModel::dismissUnlockToast,
                )
            }
        }
    }
}
