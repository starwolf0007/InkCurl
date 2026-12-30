package eu.kanade.tachiyomi.ui.more

import androidx.compose.animation.graphics.res.animatedVectorResource
import androidx.compose.animation.graphics.res.rememberAnimatedVectorPainter
import androidx.compose.animation.graphics.vector.AnimatedImageVector
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import cafe.adriel.voyager.navigator.LocalNavigator
import cafe.adriel.voyager.navigator.Navigator
import cafe.adriel.voyager.navigator.currentOrThrow
import cafe.adriel.voyager.navigator.tab.LocalTabNavigator
import cafe.adriel.voyager.navigator.tab.TabOptions
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.ContributesIntoMap
import dev.zacsweers.metro.Inject
import dev.zacsweers.metrox.viewmodel.ViewModelKey
import dev.zacsweers.metrox.viewmodel.metroViewModel
import eu.kanade.core.preference.asState
import eu.kanade.domain.base.BasePreferences
import eu.kanade.domain.family.FamilyModeGate
import eu.kanade.presentation.more.MoreProfileSnapshot
import eu.kanade.presentation.more.MoreScreen
import eu.kanade.presentation.more.settings.screen.SettingsSearchScreen
import eu.kanade.presentation.util.Tab
import eu.kanade.tachiyomi.R
import eu.kanade.tachiyomi.data.download.DownloadManager
import eu.kanade.tachiyomi.data.profile.CompanionEvolution
import eu.kanade.tachiyomi.data.profile.ReaderPersona
import eu.kanade.tachiyomi.data.profile.ReaderProfileStore
import eu.kanade.tachiyomi.ui.category.CategoryScreen
import eu.kanade.tachiyomi.ui.download.DownloadQueueScreen
import eu.kanade.tachiyomi.ui.profile.ReaderProfileScreen
import eu.kanade.tachiyomi.ui.setting.SettingsScreen
import eu.kanade.tachiyomi.ui.stats.StatsScreen
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import tachiyomi.domain.history.interactor.GetHistory
import tachiyomi.domain.manga.interactor.GetLibraryManga
import tachiyomi.i18n.*
import tachiyomi.i18n.MR
import tachiyomi.presentation.core.i18n.stringResource

private const val MILLIS_PER_DAY = 86_400_000L

data object MoreTab : Tab {

    override val options: TabOptions
        @Composable
        get() {
            val isSelected = LocalTabNavigator.current.current.key == key
            val image = AnimatedImageVector.animatedVectorResource(R.drawable.anim_more_enter)
            return TabOptions(
                index = 4u,
                title = stringResource(MR.strings.label_more),
                icon = rememberAnimatedVectorPainter(image, isSelected),
            )
        }

    override suspend fun onReselect(navigator: Navigator) {
        navigator.push(SettingsScreen())
    }

    @Composable
    override fun Content() {
        val navigator = LocalNavigator.currentOrThrow
        val viewModel = metroViewModel<MoreViewModel>()
        val downloadQueueState by viewModel.downloadQueueState.collectAsState()
        val summary by viewModel.summaryState.collectAsState()
        val profileSnapshot by viewModel.profileState.collectAsState()
        androidx.compose.runtime.LaunchedEffect(Unit) {
            viewModel.refresh()
        }
        MoreScreen(
            downloadQueueStateProvider = { downloadQueueState },
            profileSnapshot = profileSnapshot,
            libraryTitlesCount = summary?.libraryTitles,
            downloadedChaptersCount = summary?.downloadedChapters,
            downloadedOnly = viewModel.downloadedOnly,
            onDownloadedOnlyChange = { viewModel.downloadedOnly = it },
            incognitoMode = viewModel.incognitoMode,
            onIncognitoModeChange = { viewModel.incognitoMode = it },
            onClickSearchSettings = { navigator.push(SettingsSearchScreen()) },
            onClickDownloadQueue = { navigator.push(DownloadQueueScreen) },
            onClickCategories = { navigator.push(CategoryScreen()) },
            onClickStats = { navigator.push(StatsScreen()) },
            onClickReaderProfile = { navigator.push(ReaderProfileScreen()) },
            onClickBackupAndRestore = { navigator.push(SettingsScreen(SettingsScreen.Destination.DataAndStorage)) },
            onClickAppearance = { navigator.push(SettingsScreen(SettingsScreen.Destination.Appearance)) },
            onClickReaderAndDisplay = { navigator.push(SettingsScreen(SettingsScreen.Destination.Reader)) },
            onClickDataAndStorage = { navigator.push(SettingsScreen(SettingsScreen.Destination.DataAndStorage)) },
            onClickAbout = { navigator.push(SettingsScreen(SettingsScreen.Destination.About)) },
        )
    }
}

@Inject
@ViewModelKey
@ContributesIntoMap(AppScope::class)
internal class MoreViewModel(
    private val downloadManager: DownloadManager,
    private val getLibraryManga: GetLibraryManga,
    private val getHistory: GetHistory,
    private val profileStore: ReaderProfileStore,
    private val familyModeGate: FamilyModeGate,
    preferences: BasePreferences,
) : ViewModel() {

    var downloadedOnly by preferences.downloadedOnly.asState(viewModelScope)
    var incognitoMode by preferences.incognitoMode.asState(viewModelScope)

    private var _downloadQueueState: MutableStateFlow<DownloadQueueState> = MutableStateFlow(DownloadQueueState.Stopped)
    val downloadQueueState: StateFlow<DownloadQueueState> = _downloadQueueState.asStateFlow()

    private val _summaryState = MutableStateFlow<MoreSummary?>(null)
    val summaryState: StateFlow<MoreSummary?> = _summaryState.asStateFlow()

    private val _profileState = MutableStateFlow(MoreProfileSnapshot())
    val profileState: StateFlow<MoreProfileSnapshot> = _profileState.asStateFlow()

    init {
        refresh()
    }

    fun refresh() {
        viewModelScope.launch(Dispatchers.IO) {
            runCatching {
                val visibleLibrary = getLibraryManga.await()
                    .filter { familyModeGate.isVisible(it.manga) }
                    .distinctBy { it.id }
                val titles = visibleLibrary.size
                val chaptersRead = visibleLibrary.sumOf { it.readCount }
                val downloaded = downloadManager.getDownloadCount()
                _summaryState.value = MoreSummary(
                    libraryTitles = titles,
                    downloadedChapters = downloaded,
                )
                val activeProfile = profileStore.read()
                val readEpochDays = visibleLibrary
                    .flatMap { manga -> runCatching { getHistory.await(manga.id) }.getOrDefault(emptyList()) }
                    .mapNotNull { it.readAt?.time?.takeIf { at -> at > 0L }?.div(MILLIS_PER_DAY) }
                val bestStreak = CompanionEvolution.computePersonalBestStreakDays(
                    readEpochDays = readEpochDays,
                    previousBest = activeProfile.personalBestStreakDays,
                )
                val earnedIds = activeProfile.earnedBadges.mapTo(mutableSetOf()) { it.id }
                val badgeBonusXp = CompanionEvolution.badgeBonusXp(earnedIds)
                val totalXp = CompanionEvolution.computeTotalXp(
                    chaptersRead = chaptersRead,
                    titlesCount = titles,
                    personalBestStreakDays = bestStreak,
                    badgeBonusXp = badgeBonusXp,
                )
                val xp = CompanionEvolution.xpProgress(totalXp)
                val stage = CompanionEvolution.stageForLevel(activeProfile.persona, xp.level)
                _profileState.value = MoreProfileSnapshot(
                    displayName = activeProfile.displayName,
                    persona = activeProfile.persona,
                    customAvatarPath = activeProfile.customAvatarPath,
                    stageNumber = stage.stageNumber,
                    rankTitle = stage.title,
                    level = xp.level,
                    currentLevelXp = xp.currentLevelXp,
                    nextLevelXpRequired = xp.nextLevelXpRequired,
                    xpFraction = xp.fraction,
                    titlesCount = titles,
                    chaptersRead = chaptersRead,
                    bestStreakDays = bestStreak,
                )
            }
        }
    }

    init {
        viewModelScope.launch {
            combine(
                downloadManager.isDownloaderRunning,
                downloadManager.queueState,
            ) { isRunning, downloadQueue -> Pair(isRunning, downloadQueue.size) }
                .collectLatest { (isDownloading, downloadQueueSize) ->
                    val pendingDownloadExists = downloadQueueSize != 0
                    _downloadQueueState.value = when {
                        !pendingDownloadExists -> DownloadQueueState.Stopped
                        !isDownloading -> DownloadQueueState.Paused(downloadQueueSize)
                        else -> DownloadQueueState.Downloading(downloadQueueSize)
                    }
                }
        }
    }
}

sealed interface DownloadQueueState {
    data object Stopped : DownloadQueueState
    data class Paused(val pending: Int) : DownloadQueueState
    data class Downloading(val pending: Int) : DownloadQueueState
}

data class MoreSummary(
    val libraryTitles: Int,
    val downloadedChapters: Int,
)
