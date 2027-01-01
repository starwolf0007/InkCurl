package eu.kanade.presentation.more.stats

import androidx.compose.runtime.Immutable
import eu.kanade.presentation.more.stats.data.StatsData

@Immutable
data class StatsMilestoneItem(
    val id: String,
    val title: String,
    val subtitle: String,
    val isStoryMoment: Boolean,
    val unlocked: Boolean,
    val progressFraction: Float,
    val currentValue: Long,
    val targetValue: Long,
    val xpReward: Long,
)

@Immutable
data class StatsCompanionSummary(
    val displayName: String = "",
    val personaKey: String = "fox",
    val customAvatarPath: String? = null,
    val stageNumber: Int = 1,
    val stageTitle: String = "Spirit Cub",
    val level: Int = 1,
    val currentLevelXp: Long = 0L,
    val nextLevelXpRequired: Long = 250L,
    val xpFraction: Float = 0f,
    val bestStreakDays: Int = 0,
    val favoriteGenres: List<String> = emptyList(),
    val favoriteAuthors: List<String> = emptyList(),
    val favoriteArtists: List<String> = emptyList(),
)

sealed interface StatsScreenState {
    @Immutable
    data object Loading : StatsScreenState

    @Immutable
    data object ProfileUnavailable : StatsScreenState

    @Immutable
    data class Success(
        val overview: StatsData.Overview,
        val titles: StatsData.Titles,
        val chapters: StatsData.Chapters,
        val trackers: StatsData.Trackers,
        val companion: StatsCompanionSummary = StatsCompanionSummary(),
        val milestones: List<StatsMilestoneItem> = emptyList(),
        val newlyUnlocked: StatsMilestoneItem? = null,
    ) : StatsScreenState
}
