package eu.kanade.tachiyomi.ui.library

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import cafe.adriel.voyager.navigator.LocalNavigator
import cafe.adriel.voyager.navigator.currentOrThrow
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.ContributesIntoMap
import dev.zacsweers.metro.Inject
import dev.zacsweers.metro.binding
import dev.zacsweers.metrox.viewmodel.ViewModelKey
import dev.zacsweers.metrox.viewmodel.metroViewModel
import eu.kanade.domain.family.FamilyModeGate
import eu.kanade.presentation.components.AppBar
import eu.kanade.presentation.library.components.ReadingGentlyCard
import eu.kanade.presentation.library.components.ReadingStats
import eu.kanade.presentation.theme.paperElevatedColor
import eu.kanade.presentation.util.Screen
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import tachiyomi.domain.chapter.interactor.GetChapter
import tachiyomi.domain.history.interactor.GetHistory
import tachiyomi.domain.manga.interactor.GetLibraryManga
import tachiyomi.presentation.core.components.material.Scaffold
import tachiyomi.presentation.core.screens.LoadingScreen

@Inject
@ViewModelKey
@ContributesIntoMap(AppScope::class, binding = binding<ViewModel>())
class ExtensionTrackViewModel(
    getHistory: GetHistory,
    getLibraryManga: GetLibraryManga,
    getChapter: GetChapter,
    familyModeGate: FamilyModeGate,
) : ViewModel() {

    sealed interface State {
        data object Loading : State
        data class Ready(val stats: ReadingStats?) : State
    }

    val state: StateFlow<State> = readingStatsFlow(
        getHistory = getHistory,
        getLibraryManga = getLibraryManga,
        getChapter = getChapter,
        familyModeGate = familyModeGate,
    )
        .map<ReadingStats?, State> { State.Ready(it) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), State.Loading)
}

/**
 * Extension Track: the home for InkCurl's experimental features — the four
 * ShinKu-inspired ideas from the Library Home prototype. The guilt-free stats
 * ("Your reading, gently") are live here and in Library Home; the rest are
 * listed with their honest status until they land.
 */
class ExtensionTrackScreen : Screen() {

    @Composable
    override fun Content() {
        val navigator = LocalNavigator.currentOrThrow
        val viewModel = metroViewModel<ExtensionTrackViewModel>()
        val state by viewModel.state.collectAsState()

        Scaffold(
            topBar = { scrollBehavior ->
                AppBar(
                    title = "Extension Track",
                    navigateUp = navigator::pop,
                    scrollBehavior = scrollBehavior,
                )
            },
        ) { paddingValues ->
            when (val current = state) {
                ExtensionTrackViewModel.State.Loading -> LoadingScreen(
                    Modifier.padding(paddingValues),
                )
                is ExtensionTrackViewModel.State.Ready -> ExtensionTrackContent(
                    stats = current.stats,
                    modifier = Modifier.padding(paddingValues),
                )
            }
        }
    }
}

@Composable
private fun ExtensionTrackContent(
    stats: ReadingStats?,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(
            text = "Experiments, the InkCurl way",
            style = MaterialTheme.typography.headlineSmall,
            fontWeight = FontWeight.ExtraBold,
            color = MaterialTheme.colorScheme.onSurface,
        )
        Text(
            text = "Four ShinKu ideas, rebuilt the InkCurl way. New ideas live here " +
                "first — the ones that earn it graduate into the rest of the app.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )

        Spacer(modifier = Modifier.height(4.dp))

        if (stats != null) {
            ReadingGentlyCard(stats = stats)
            Spacer(modifier = Modifier.height(4.dp))
        }

        EXTENSION_TRACK_EXPERIMENTS.forEach { experiment ->
            ExperimentRow(experiment = experiment)
        }

        Spacer(modifier = Modifier.height(8.dp))
    }
}

private data class ExtensionExperiment(
    val title: String,
    val status: String,
    val blurb: String,
)

private val EXTENSION_TRACK_EXPERIMENTS = listOf(
    ExtensionExperiment(
        title = "Guilt-free stats",
        status = "Live",
        blurb = "Your reading, gently — descriptive only. No streaks, no scores, no guilt.",
    ),
    ExtensionExperiment(
        title = "Fold-aware resume strip",
        status = "In your Library",
        blurb = "Continue Reading already folds into a mini strip as you scroll Library Home.",
    ),
    ExtensionExperiment(
        title = "Posture-aware dock",
        status = "In the works",
        blurb = "A floating dock that parks Library, Search and Resume under your thumb on wide screens.",
    ),
    ExtensionExperiment(
        title = "Crash recovery",
        status = "In the works",
        blurb = "Reopen right where you left off after a crash — book, chapter and page.",
    ),
)

@Composable
private fun ExperimentRow(experiment: ExtensionExperiment) {
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.paperElevatedColor,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = experiment.title,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.weight(1f),
                )
                Surface(
                    shape = RoundedCornerShape(50),
                    color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.5f),
                ) {
                    Text(
                        text = experiment.status,
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                    )
                }
            }
            Text(
                text = experiment.blurb,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}
