package tachiyomi.domain.family

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

/**
 * The cover splash consumes the same Family Mode verdict as every other
 * surface: a hidden title's cover must never reach the splash — the splash
 * shows the neutral surface instead. These tests pin that gate.
 */
class CoverSplashPolicyTest {

    private val config = FamilyFilterConfig(
        enabled = true,
        approvedSourceIds = setOf(10L, 11L),
        approvedLocalTitleIds = setOf(99L),
        blockedKeywords = setOf("cursed tome"),
    )

    private fun title(
        mangaId: Long = 1L,
        sourceId: Long = 10L,
        isLocal: Boolean = false,
        title: String = "A Perfectly Fine Series",
        genres: List<String>? = listOf("Action", "Adventure"),
        description: String? = "A fine adventure.",
        trackerAdult: Boolean? = null,
    ) = FamilyTitleInput(
        mangaId = mangaId,
        sourceId = sourceId,
        isLocal = isLocal,
        title = title,
        author = "Some Author",
        artist = null,
        genres = genres,
        description = description,
        trackerAdult = trackerAdult,
    )

    private fun content(
        config: FamilyFilterConfig = this.config,
        classification: SourceClassification = SourceClassification.SAFE,
        input: FamilyTitleInput = title(),
    ): CoverSplashContent = CoverSplashPolicy.contentFor(config, classification, input)

    @Test
    fun `family mode off always shows the cover`() {
        val off = config.copy(enabled = false)
        assertEquals(
            CoverSplashContent.COVER,
            content(config = off, classification = SourceClassification.ADULT, input = title(genres = listOf("Hentai"))),
        )
    }

    @Test
    fun `visible title shows its cover`() {
        assertEquals(CoverSplashContent.COVER, content())
        assertEquals(CoverSplashContent.COVER, content(classification = SourceClassification.MIXED, input = title(sourceId = 11L)))
    }

    @Test
    fun `adult genre title gets the neutral splash`() {
        assertEquals(CoverSplashContent.NEUTRAL, content(input = title(genres = listOf("Action", "Erotica"))))
    }

    @Test
    fun `tracker adult title gets the neutral splash`() {
        assertEquals(CoverSplashContent.NEUTRAL, content(input = title(trackerAdult = true)))
    }

    @Test
    fun `adult classified source gets the neutral splash`() {
        assertEquals(CoverSplashContent.NEUTRAL, content(classification = SourceClassification.ADULT))
    }

    @Test
    fun `unapproved source gets the neutral splash`() {
        assertEquals(CoverSplashContent.NEUTRAL, content(input = title(sourceId = 42L)))
    }

    @Test
    fun `unknown classification gets the neutral splash even for an approved id`() {
        // Extensions not loaded yet (the gate's fail-closed start) or the
        // extension was uninstalled after approval: no cover on a guess.
        assertEquals(CoverSplashContent.NEUTRAL, content(classification = SourceClassification.UNKNOWN))
    }

    @Test
    fun `parent blocked keyword gets the neutral splash`() {
        assertEquals(CoverSplashContent.NEUTRAL, content(input = title(title = "The Cursed Tome of Ages")))
    }

    @Test
    fun `unapproved local title gets the neutral splash, approved local shows its cover`() {
        assertEquals(
            CoverSplashContent.NEUTRAL,
            content(input = title(mangaId = 7L, isLocal = true, sourceId = 0L)),
        )
        assertEquals(
            CoverSplashContent.COVER,
            content(input = title(mangaId = 99L, isLocal = true, sourceId = 0L)),
        )
    }

    @Test
    fun `no metadata uses parent source clearance while unknown and unapproved sources stay neutral`() {
        val unrated = title(genres = null, description = null)
        assertEquals(CoverSplashContent.COVER, content(input = unrated))
        assertEquals(CoverSplashContent.NEUTRAL, content(input = unrated.copy(sourceId = 42L)))
        assertEquals(CoverSplashContent.NEUTRAL, content(classification = SourceClassification.UNKNOWN, input = unrated))
        assertEquals(CoverSplashContent.NEUTRAL, content(classification = SourceClassification.ADULT, input = unrated))
        assertEquals(CoverSplashContent.NEUTRAL, content(input = unrated.copy(title = "The Cursed Tome")))
        assertEquals(CoverSplashContent.NEUTRAL, content(input = unrated.copy(trackerAdult = true)))
    }
}
