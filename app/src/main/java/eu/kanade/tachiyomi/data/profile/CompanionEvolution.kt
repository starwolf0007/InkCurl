package eu.kanade.tachiyomi.data.profile

/**
 * Pure progression, companion evolution, milestone medallions, and personal-best
 * streak calculation engine.
 *
 * Tone invariant: strictly encouraging. Streaks record the reader's personal best
 * and never display punitive countdowns or zero-shaming messages.
 */
internal data class CompanionStage(
    val stageNumber: Int,
    val unlockLevel: Int,
    val title: String,
    val unlockHint: String,
)

internal data class XpProgress(
    val level: Int,
    val currentLevelXp: Long,
    val nextLevelXpRequired: Long,
    val fraction: Float,
)

internal enum class MilestoneCategory {
    MILESTONE,
    STORY_MOMENT,
}

internal data class MilestoneDefinition(
    val id: String,
    val title: String,
    val subtitle: String,
    val category: MilestoneCategory,
    val targetValue: Long,
    val xpReward: Long,
)

internal data class MilestoneStatus(
    val definition: MilestoneDefinition,
    val unlocked: Boolean,
    val progressFraction: Float,
    val currentValue: Long,
)

internal object CompanionEvolution {
    const val MAX_LEVEL = 50
    const val XP_PER_LEVEL = 250L

    val FOX_STAGES = listOf(
        CompanionStage(1, 1, "Spirit Cub", "Begin your reading journey"),
        CompanionStage(2, 5, "Ember Fox", "Reach Level 5"),
        CompanionStage(3, 10, "Moonlit Guardian", "Reach Level 10"),
        CompanionStage(4, 20, "Nine-Tailed Fox", "Reach Level 20"),
        CompanionStage(5, 35, "Celestial Kitsune", "Reach Level 35"),
        CompanionStage(6, 50, "Legendary Fox Deity", "Reach Level 50"),
    )

    val NINJA_STAGES = listOf(
        CompanionStage(1, 1, "Paper Scout", "Begin your reading journey"),
        CompanionStage(2, 5, "Ink Runner", "Reach Level 5"),
        CompanionStage(3, 10, "Night Reader", "Reach Level 10"),
        CompanionStage(4, 20, "Silent Archivist", "Reach Level 20"),
        CompanionStage(5, 35, "Shadow Chronicler", "Reach Level 35"),
        CompanionStage(6, 50, "Grand Ink Shinobi", "Reach Level 50"),
    )

    val WIZARD_STAGES = listOf(
        CompanionStage(1, 1, "Folio Apprentice", "Begin your reading journey"),
        CompanionStage(2, 5, "Candle Scholar", "Reach Level 5"),
        CompanionStage(3, 10, "Margin Sage", "Reach Level 10"),
        CompanionStage(4, 20, "Astral Librarian", "Reach Level 20"),
        CompanionStage(5, 35, "Archmage of Volumes", "Reach Level 35"),
        CompanionStage(6, 50, "Elder Folio Sovereign", "Reach Level 50"),
    )

    val LANTERN_STAGES = listOf(
        CompanionStage(1, 1, "Warm Wick", "Begin your reading journey"),
        CompanionStage(2, 5, "Paper Glow", "Reach Level 5"),
        CompanionStage(3, 10, "Porch Beacon", "Reach Level 10"),
        CompanionStage(4, 20, "Shrine Lantern", "Reach Level 20"),
        CompanionStage(5, 35, "Solstice Lamp", "Reach Level 35"),
        CompanionStage(6, 50, "Eternal Reading Light", "Reach Level 50"),
    )

    fun stagesFor(persona: ReaderPersona): List<CompanionStage> = when (persona) {
        ReaderPersona.Fox -> FOX_STAGES
        ReaderPersona.Ninja -> NINJA_STAGES
        ReaderPersona.Wizard -> WIZARD_STAGES
        ReaderPersona.Lantern -> LANTERN_STAGES
    }

    fun stageForLevel(persona: ReaderPersona, level: Int): CompanionStage =
        stagesFor(persona).lastOrNull { level >= it.unlockLevel } ?: stagesFor(persona).first()

    fun computeTotalXp(
        chaptersRead: Long,
        titlesCount: Int,
        personalBestStreakDays: Int,
        badgeBonusXp: Long = 0L,
    ): Long {
        val safeChapters = chaptersRead.coerceAtLeast(0L)
        val safeTitles = titlesCount.coerceAtLeast(0).toLong()
        val safeStreak = personalBestStreakDays.coerceAtLeast(0).toLong()
        return safeChapters * 15L + safeTitles * 40L + safeStreak * 25L + badgeBonusXp.coerceAtLeast(0L)
    }

    fun xpProgress(totalXp: Long): XpProgress {
        val safeXp = totalXp.coerceAtLeast(0L)
        val rawLevel = (safeXp / XP_PER_LEVEL).toInt() + 1
        val level = rawLevel.coerceIn(1, MAX_LEVEL)
        if (level >= MAX_LEVEL) {
            return XpProgress(
                level = MAX_LEVEL,
                currentLevelXp = XP_PER_LEVEL,
                nextLevelXpRequired = XP_PER_LEVEL,
                fraction = 1f,
            )
        }
        val within = safeXp % XP_PER_LEVEL
        return XpProgress(
            level = level,
            currentLevelXp = within,
            nextLevelXpRequired = XP_PER_LEVEL,
            fraction = (within.toFloat() / XP_PER_LEVEL.toFloat()).coerceIn(0f, 1f),
        )
    }

    /**
     * Computes the reader's **personal-best** consecutive day streak from a set of
     * distinct epoch days (`epochMillis / 86_400_000L`). Never resets to zero to shame
     * the reader after a break.
     */
    fun computePersonalBestStreakDays(
        readEpochDays: Collection<Long>,
        previousBest: Int = 0,
    ): Int {
        val sorted = readEpochDays.distinct().sorted()
        var best = previousBest.coerceAtLeast(0)
        var current = 0
        var prevDay: Long? = null
        for (day in sorted) {
            if (prevDay != null && day == prevDay + 1L) {
                current += 1
            } else {
                current = 1
            }
            if (current > best) best = current
            prevDay = day
        }
        return best
    }

    val MILESTONES: List<MilestoneDefinition> = listOf(
        MilestoneDefinition("first_chapter", "First Chapter", "Open your reading log", MilestoneCategory.MILESTONE, 1, 50),
        MilestoneDefinition("ten_series", "10 Series", "Collect 10 titles in library", MilestoneCategory.MILESTONE, 10, 120),
        MilestoneDefinition("hundred_chapters", "100 Chapters", "Read 100 chapters", MilestoneCategory.MILESTONE, 100, 200),
        MilestoneDefinition("five_hundred_chapters", "500 Chapters", "Read 500 chapters", MilestoneCategory.MILESTONE, 500, 350),
        MilestoneDefinition("thousand_chapters", "1,000 Chapters", "Archival milestone", MilestoneCategory.MILESTONE, 1_000, 500),
        MilestoneDefinition("best_streak_7", "7-Day Best", "Reach a 7-day personal best", MilestoneCategory.MILESTONE, 7, 150),
        MilestoneDefinition("midnight_archivist", "Midnight Archivist", "Enjoy 3+ genres across your shelf", MilestoneCategory.STORY_MOMENT, 3, 150),
        MilestoneDefinition("curator_eye", "Curator's Eye", "Follow 3+ writers you love", MilestoneCategory.STORY_MOMENT, 3, 150),
        MilestoneDefinition("long_session", "Unrushed Evening", "Read 2+ hours total", MilestoneCategory.STORY_MOMENT, 120, 150),
    )

    fun evaluateMilestones(
        chaptersRead: Long,
        titlesCount: Int,
        personalBestStreakDays: Int,
        genreCount: Int,
        authorCount: Int,
        readDurationMinutes: Long,
    ): List<MilestoneStatus> = MILESTONES.map { def ->
        val current = when (def.id) {
            "first_chapter", "hundred_chapters", "five_hundred_chapters", "thousand_chapters" -> chaptersRead.coerceAtLeast(0L)
            "ten_series" -> titlesCount.coerceAtLeast(0).toLong()
            "best_streak_7" -> personalBestStreakDays.coerceAtLeast(0).toLong()
            "midnight_archivist" -> genreCount.coerceAtLeast(0).toLong()
            "curator_eye" -> authorCount.coerceAtLeast(0).toLong()
            "long_session" -> readDurationMinutes.coerceAtLeast(0L)
            else -> 0L
        }
        val fraction = (current.toFloat() / def.targetValue.coerceAtLeast(1L).toFloat()).coerceIn(0f, 1f)
        MilestoneStatus(
            definition = def,
            unlocked = current >= def.targetValue,
            progressFraction = fraction,
            currentValue = current,
        )
    }

    /** Converts epoch milliseconds to a local-timezone calendar epoch day. */
    fun epochMillisToLocalEpochDay(millis: Long): Long =
        java.time.Instant.ofEpochMilli(millis)
            .atZone(java.time.ZoneId.systemDefault())
            .toLocalDate()
            .toEpochDay()

    /** Returns total bonus XP for previously earned milestone IDs. */
    fun badgeBonusXp(earnedBadgeIds: Set<String>): Long =
        MILESTONES.filter { it.id in earnedBadgeIds }.sumOf { it.xpReward }

    /** Returns milestones newly unlocked relative to [alreadyEarnedIds]. */
    fun newlyUnlocked(
        statuses: List<MilestoneStatus>,
        alreadyEarnedIds: Set<String>,
    ): List<MilestoneStatus> = statuses.filter { it.unlocked && it.definition.id !in alreadyEarnedIds }
}
