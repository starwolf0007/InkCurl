package eu.kanade.tachiyomi.ui.stats

import androidx.compose.ui.util.fastDistinctBy
import androidx.compose.ui.util.fastFilter
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.ContributesIntoMap
import dev.zacsweers.metro.Inject
import dev.zacsweers.metro.binding
import dev.zacsweers.metrox.viewmodel.ViewModelKey
import eu.kanade.core.util.fastCountNot
import eu.kanade.domain.family.FamilyModeGate
import eu.kanade.presentation.more.stats.StatsCompanionSummary
import eu.kanade.presentation.more.stats.StatsMilestoneItem
import eu.kanade.presentation.more.stats.StatsScreenState
import eu.kanade.presentation.more.stats.data.StatsData
import eu.kanade.tachiyomi.data.download.DownloadManager
import eu.kanade.tachiyomi.data.profile.CompanionEvolution
import eu.kanade.tachiyomi.data.profile.MilestoneCategory
import eu.kanade.tachiyomi.data.profile.ReaderBadge
import eu.kanade.tachiyomi.data.profile.ReaderProfileStore
import eu.kanade.tachiyomi.data.profile.readerProfileExtendedStats
import eu.kanade.tachiyomi.data.track.TrackerManager
import eu.kanade.tachiyomi.source.model.SManga
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import tachiyomi.domain.history.interactor.GetHistory
import tachiyomi.domain.history.interactor.GetTotalReadDuration
import tachiyomi.domain.library.model.LibraryManga
import tachiyomi.domain.library.service.LibraryPreferences
import tachiyomi.domain.library.service.LibraryPreferences.Companion.MANGA_HAS_UNREAD
import tachiyomi.domain.library.service.LibraryPreferences.Companion.MANGA_NON_COMPLETED
import tachiyomi.domain.library.service.LibraryPreferences.Companion.MANGA_NON_READ
import tachiyomi.domain.manga.interactor.GetLibraryManga
import tachiyomi.domain.track.interactor.GetTracks
import tachiyomi.domain.track.model.Track
import tachiyomi.source.local.isLocal

private const val MILLIS_PER_DAY = 86_400_000L

@Inject
@ViewModelKey
@ContributesIntoMap(AppScope::class, binding = binding<ViewModel>())
class StatsViewModel internal constructor(
    private val downloadManager: DownloadManager,
    private val getLibraryManga: GetLibraryManga,
    private val getTotalReadDuration: GetTotalReadDuration,
    private val getHistory: GetHistory,
    private val getTracks: GetTracks,
    private val preferences: LibraryPreferences,
    private val trackerManager: TrackerManager,
    private val familyModeGate: FamilyModeGate,
    private val profileStore: ReaderProfileStore,
) : ViewModel() {

    val state: StateFlow<StatsScreenState>
        field = MutableStateFlow<StatsScreenState>(StatsScreenState.Loading)

    private val loggedInTrackers by lazy { trackerManager.loggedInTrackers() }

    init {
        viewModelScope.launch(Dispatchers.IO) {
            // An unresolved local identity must not create a fabricated profile
            // or publish a shareable summary. Leave the gate/store untouched.
            val profile = try {
                profileStore.read()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                state.update { StatsScreenState.ProfileUnavailable }
                return@launch
            }
            // Family Mode: stats count only eligible titles.
            val libraryManga = getLibraryManga.await()
                .filter { familyModeGate.isVisible(it.manga) }

            val distinctLibraryManga = libraryManga.fastDistinctBy { it.id }

            val mangaTrackMap = getMangaTrackMap(distinctLibraryManga)
            val scoredMangaTrackerMap = getScoredMangaTrackMap(mangaTrackMap)

            val meanScore = getTrackMeanScore(scoredMangaTrackerMap)
            val totalReadDuration = getTotalReadDuration.await()

            val overviewStatData = StatsData.Overview(
                libraryMangaCount = distinctLibraryManga.size,
                completedMangaCount = distinctLibraryManga.count {
                    it.manga.status.toInt() == SManga.COMPLETED && it.unreadCount == 0L
                },
                totalReadDuration = totalReadDuration,
            )

            val titlesStatData = StatsData.Titles(
                globalUpdateItemCount = getGlobalUpdateItemCount(libraryManga),
                startedMangaCount = distinctLibraryManga.count { it.hasStarted },
                localMangaCount = distinctLibraryManga.count { it.manga.isLocal() },
            )

            val readChapterCount = distinctLibraryManga.sumOf { it.readCount }
            val chaptersStatData = StatsData.Chapters(
                totalChapterCount = distinctLibraryManga.sumOf { it.totalChapters }.toInt(),
                readChapterCount = readChapterCount.toInt(),
                downloadCount = downloadManager.getDownloadCount(),
            )

            val trackersStatData = StatsData.Trackers(
                trackedTitleCount = mangaTrackMap.count { it.value.isNotEmpty() },
                meanScore = meanScore,
                trackerCount = loggedInTrackers.size,
            )

            val readEpochDays = distinctLibraryManga
                .flatMap { manga -> runCatching { getHistory.await(manga.id) }.getOrDefault(emptyList()) }
                .mapNotNull { it.readAt?.time?.takeIf { at -> at > 0L }?.div(MILLIS_PER_DAY) }
            val bestStreak = CompanionEvolution.computePersonalBestStreakDays(
                readEpochDays = readEpochDays,
                previousBest = profile.personalBestStreakDays,
            )
            val extendedStats = readerProfileExtendedStats(
                library = distinctLibraryManga,
                durationMillis = totalReadDuration,
                personalBestStreakDays = bestStreak,
            )
            val genreCount = distinctLibraryManga
                .flatMap { it.manga.genre.orEmpty() }
                .map(String::trim)
                .filter(String::isNotEmpty)
                .distinctBy(String::lowercase)
                .size
            val authorCount = distinctLibraryManga
                .mapNotNull { it.manga.author?.trim()?.takeIf(String::isNotEmpty) }
                .distinctBy(String::lowercase)
                .size

            val milestoneStatuses = CompanionEvolution.evaluateMilestones(
                chaptersRead = readChapterCount,
                titlesCount = distinctLibraryManga.size,
                personalBestStreakDays = bestStreak,
                genreCount = genreCount,
                authorCount = authorCount,
                readDurationMinutes = totalReadDuration / 60_000L,
            )
            val earnedIds = profile.earnedBadges.mapTo(mutableSetOf()) { it.id }
            val freshUnlocks = CompanionEvolution.newlyUnlocked(milestoneStatuses, earnedIds)

            val now = System.currentTimeMillis()
            val updatedBadges = if (freshUnlocks.isNotEmpty()) {
                profile.earnedBadges + freshUnlocks.map { ReaderBadge(it.definition.id, now) }
            } else {
                profile.earnedBadges
            }
            val updatedBadgeIds = updatedBadges.mapTo(mutableSetOf()) { it.id }
            val badgeBonusXp = CompanionEvolution.badgeBonusXp(updatedBadgeIds)
            val totalXp = CompanionEvolution.computeTotalXp(
                chaptersRead = readChapterCount,
                titlesCount = distinctLibraryManga.size,
                personalBestStreakDays = bestStreak,
                badgeBonusXp = badgeBonusXp,
            )
            if (freshUnlocks.isNotEmpty() || totalXp != profile.totalXp || bestStreak != profile.personalBestStreakDays) {
                runCatching {
                    profileStore.updateProgression(profile.id) { current ->
                        val mergedIds = current.earnedBadges.mapTo(mutableSetOf()) { it.id }
                        val newToAdd = updatedBadges.filter { it.id !in mergedIds }
                        current.copy(
                            personalBestStreakDays = maxOf(current.personalBestStreakDays, bestStreak),
                            totalXp = totalXp,
                            earnedBadges = current.earnedBadges + newToAdd,
                        )
                    }
                }
            }

            val xp = CompanionEvolution.xpProgress(totalXp)
            val stage = CompanionEvolution.stageForLevel(profile.persona, xp.level)
            val companionSummary = StatsCompanionSummary(
                displayName = profile.displayName.ifBlank { profile.persona.displayName },
                personaKey = profile.persona.key,
                customAvatarPath = profile.customAvatarPath,
                stageNumber = stage.stageNumber,
                stageTitle = stage.title,
                level = xp.level,
                currentLevelXp = xp.currentLevelXp,
                nextLevelXpRequired = xp.nextLevelXpRequired,
                xpFraction = xp.fraction,
                bestStreakDays = bestStreak,
                favoriteGenres = extendedStats.favoriteGenres,
                favoriteAuthors = extendedStats.favoriteAuthors,
                favoriteArtists = extendedStats.favoriteArtists,
            )
            val milestoneItems = milestoneStatuses.map { status ->
                val retainedUnlocked = status.unlocked || status.definition.id in updatedBadgeIds
                StatsMilestoneItem(
                    id = status.definition.id,
                    title = status.definition.title,
                    subtitle = status.definition.subtitle,
                    isStoryMoment = status.definition.category == MilestoneCategory.STORY_MOMENT,
                    unlocked = retainedUnlocked,
                    progressFraction = if (retainedUnlocked) 1f else status.progressFraction,
                    currentValue = status.currentValue,
                    targetValue = status.definition.targetValue,
                    xpReward = status.definition.xpReward,
                )
            }
            val unlockToast = freshUnlocks.firstOrNull()?.let { first ->
                milestoneItems.firstOrNull { it.id == first.definition.id }
            }

            state.update {
                StatsScreenState.Success(
                    overview = overviewStatData,
                    titles = titlesStatData,
                    chapters = chaptersStatData,
                    trackers = trackersStatData,
                    companion = companionSummary,
                    milestones = milestoneItems,
                    newlyUnlocked = unlockToast,
                )
            }
        }
    }

    fun dismissUnlockToast() {
        state.update { current ->
            if (current is StatsScreenState.Success) {
                current.copy(newlyUnlocked = null)
            } else {
                current
            }
        }
    }

    private fun getGlobalUpdateItemCount(libraryManga: List<LibraryManga>): Int {
        val includedCategories = preferences.updateCategories.get().map { it.toLong() }
        val excludedCategories = preferences.updateCategoriesExclude.get().map { it.toLong() }
        val updateRestrictions = preferences.autoUpdateMangaRestrictions.get()

        return libraryManga.filter {
            val included = includedCategories.isEmpty() || it.categories.intersect(includedCategories).isNotEmpty()
            val excluded = it.categories.intersect(excludedCategories).isNotEmpty()
            included && !excluded
        }
            .fastCountNot {
                (MANGA_NON_COMPLETED in updateRestrictions && it.manga.status.toInt() == SManga.COMPLETED) ||
                    (MANGA_HAS_UNREAD in updateRestrictions && it.unreadCount != 0L) ||
                    (MANGA_NON_READ in updateRestrictions && it.totalChapters > 0 && !it.hasStarted)
            }
    }

    private suspend fun getMangaTrackMap(libraryManga: List<LibraryManga>): Map<Long, List<Track>> {
        val loggedInTrackerIds = loggedInTrackers.map { it.id }.toHashSet()
        return libraryManga.associate { manga ->
            val tracks = getTracks.await(manga.id)
                .fastFilter { it.trackerId in loggedInTrackerIds }

            manga.id to tracks
        }
    }

    private fun getScoredMangaTrackMap(mangaTrackMap: Map<Long, List<Track>>): Map<Long, List<Track>> {
        return mangaTrackMap.mapNotNull { (mangaId, tracks) ->
            val trackList = tracks.mapNotNull { track ->
                track.takeIf { it.score > 0.0 }
            }
            if (trackList.isEmpty()) return@mapNotNull null
            mangaId to trackList
        }.toMap()
    }

    private fun getTrackMeanScore(scoredMangaTrackMap: Map<Long, List<Track>>): Double {
        return scoredMangaTrackMap
            .map { (_, tracks) ->
                tracks.map(::get10PointScore).average()
            }
            .fastFilter { !it.isNaN() }
            .average()
    }

    private fun get10PointScore(track: Track): Double {
        val service = trackerManager.get(track.trackerId)!!
        return service.get10PointScore(track)
    }
}
