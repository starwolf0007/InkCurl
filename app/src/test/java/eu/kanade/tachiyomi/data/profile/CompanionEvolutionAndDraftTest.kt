package eu.kanade.tachiyomi.data.profile

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import tachiyomi.domain.library.model.LibraryManga
import tachiyomi.domain.manga.model.Manga

class CompanionEvolutionAndDraftTest {

    @Test
    fun `draft single-save commits normalized values without mutating original`() {
        val original = ReaderProfile(
            id = "bryan",
            displayName = "Bryan",
            persona = ReaderPersona.Fox,
        )
        val draft = ReaderProfileDraft.fromProfile(original).copy(
            displayName = "  Bryan\nHanbury  ",
            persona = ReaderPersona.Wizard,
            customAvatarPath = "/noBackup/profile_avatars/bryan.img",
        )

        assertTrue(draft.hasChangesFrom(original))
        assertTrue(draft.isNameValid)

        val saved = draft.applyTo(original)
        assertEquals("Bryan Hanbury", saved.displayName)
        assertEquals(ReaderPersona.Wizard, saved.persona)
        assertEquals("/noBackup/profile_avatars/bryan.img", saved.customAvatarPath)
        // Original stays untouched (Cancel safety)
        assertEquals("Bryan", original.displayName)
        assertEquals(ReaderPersona.Fox, original.persona)
        assertEquals(null, original.customAvatarPath)
        assertFalse(draft.hasChangesFrom(saved))
    }

    @Test
    fun `draft validates Unicode display name code points`() {
        val exactLimit = "狐".repeat(ReaderProfile.MAX_NAME_LENGTH)
        val overLimit = "狐".repeat(ReaderProfile.MAX_NAME_LENGTH + 1)
        val base = ReaderProfile(id = "u1")

        assertTrue(ReaderProfileDraft.fromProfile(base).copy(displayName = exactLimit).isNameValid)
        assertFalse(ReaderProfileDraft.fromProfile(base).copy(displayName = overLimit).isNameValid)
    }

    @Test
    fun `multi-profile snapshot isolates family members cleanly`() {
        val bryan = ReaderProfile(
            id = "bryan",
            displayName = "Bryan",
            persona = ReaderPersona.Fox,
            personalBestStreakDays = 14,
            totalXp = 5_000L,
            earnedBadges = listOf(ReaderBadge("first_chapter", 100L)),
        )
        val patrick = ReaderProfile(
            id = "patrick",
            displayName = "Patrick",
            persona = ReaderPersona.Ninja,
            personalBestStreakDays = 3,
            totalXp = 300L,
            earnedBadges = emptyList(),
        )
        val snapshot = ReaderProfilesSnapshot(
            activeProfileId = "patrick",
            profiles = listOf(bryan, patrick),
        )

        assertEquals("patrick", snapshot.activeProfile.id)
        assertEquals(ReaderPersona.Ninja, snapshot.activeProfile.persona)
        assertTrue(snapshot.activeProfile.earnedBadges.isEmpty())

        val bryanUpdated = ReaderProfileDraft.fromProfile(bryan)
            .copy(persona = ReaderPersona.Lantern)
            .applyTo(bryan)
        assertEquals(ReaderPersona.Lantern, bryanUpdated.persona)
        assertEquals(ReaderPersona.Ninja, patrick.persona)
        assertEquals(14, bryanUpdated.personalBestStreakDays)
        assertEquals(3, patrick.personalBestStreakDays)
    }

    @Test
    fun `personal best streak deduplicates days and never resets after breaks`() {
        assertEquals(0, CompanionEvolution.computePersonalBestStreakDays(emptyList()))
        assertEquals(
            4,
            CompanionEvolution.computePersonalBestStreakDays(
                readEpochDays = listOf(10, 11, 11, 12, 13, 20, 21),
            ),
        )
        // Taking a break never lowers the recorded personal best
        assertEquals(
            12,
            CompanionEvolution.computePersonalBestStreakDays(
                readEpochDays = listOf(100, 101),
                previousBest = 12,
            ),
        )
    }

    @Test
    fun `companion evolution maps all six stages across every persona`() {
        val levels = listOf(1, 5, 10, 20, 35, 50)
        for (persona in ReaderPersona.entries) {
            val stages = levels.map { CompanionEvolution.stageForLevel(persona, it) }
            assertEquals(listOf(1, 2, 3, 4, 5, 6), stages.map { it.stageNumber })
        }
        assertEquals("Spirit Cub", CompanionEvolution.stageForLevel(ReaderPersona.Fox, 1).title)
        assertEquals("Ember Fox", CompanionEvolution.stageForLevel(ReaderPersona.Fox, 5).title)
        assertEquals("Moonlit Guardian", CompanionEvolution.stageForLevel(ReaderPersona.Fox, 10).title)
        assertEquals("Nine-Tailed Fox", CompanionEvolution.stageForLevel(ReaderPersona.Fox, 20).title)
        assertEquals("Celestial Kitsune", CompanionEvolution.stageForLevel(ReaderPersona.Fox, 35).title)
        assertEquals("Legendary Fox Deity", CompanionEvolution.stageForLevel(ReaderPersona.Fox, 50).title)
    }

    @Test
    fun `xp progress computes fraction and caps at max level`() {
        val lv1 = CompanionEvolution.xpProgress(0L)
        assertEquals(1, lv1.level)
        assertEquals(0f, lv1.fraction)

        val lv2Half = CompanionEvolution.xpProgress(CompanionEvolution.XP_PER_LEVEL + 125L)
        assertEquals(2, lv2Half.level)
        assertEquals(0.5f, lv2Half.fraction, 0.001f)

        val maxed = CompanionEvolution.xpProgress(CompanionEvolution.XP_PER_LEVEL * 200L)
        assertEquals(CompanionEvolution.MAX_LEVEL, maxed.level)
        assertEquals(1f, maxed.fraction)
    }

    @Test
    fun `milestone evaluation and newlyUnlocked filter already earned badges`() {
        val statuses = CompanionEvolution.evaluateMilestones(
            chaptersRead = 120,
            titlesCount = 12,
            personalBestStreakDays = 7,
            genreCount = 4,
            authorCount = 2,
            readDurationMinutes = 150,
        )
        val fresh = CompanionEvolution.newlyUnlocked(
            statuses = statuses,
            alreadyEarnedIds = setOf("first_chapter", "ten_series"),
        )
        val freshIds = fresh.map { it.definition.id }.toSet()
        assertFalse("first_chapter" in freshIds)
        assertFalse("ten_series" in freshIds)
        assertTrue("hundred_chapters" in freshIds)
        assertTrue("best_streak_7" in freshIds)
        assertTrue("midnight_archivist" in freshIds)
        assertTrue("long_session" in freshIds)
        assertFalse("curator_eye" in freshIds)
        assertFalse("five_hundred_chapters" in freshIds)
    }

    @Test
    fun `readerProfileExtendedStats tracks titles artists and best streak`() {
        val library = listOf(
            LibraryManga(
                manga = Manga.create().copy(
                    id = 1L,
                    title = "Volume A",
                    author = "Writer One",
                    artist = "Artist Ink",
                    genre = listOf("Fantasy", "Slice of Life"),
                ),
                totalChapters = 20L,
                readCount = 12L,
                bookmarkCount = 0L,
                latestUpload = 0L,
                chapterFetchedAt = 0L,
                lastRead = 0L,
                categories = listOf(0L),
            ),
        )
        val extended = readerProfileExtendedStats(
            library = library,
            durationMillis = 3_600_000L,
            personalBestStreakDays = 9,
        )
        assertEquals(1, extended.titlesCount)
        assertEquals(12L, extended.libraryChaptersRead)
        assertEquals(listOf("Artist Ink"), extended.favoriteArtists)
        assertEquals(listOf("Writer One"), extended.favoriteAuthors)
        assertEquals(9, extended.personalBestStreakDays)
    }
}
