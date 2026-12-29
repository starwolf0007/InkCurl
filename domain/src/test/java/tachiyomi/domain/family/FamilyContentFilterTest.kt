package tachiyomi.domain.family

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class FamilyContentFilterTest {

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
        author: String? = "Some Author",
        artist: String? = null,
        genres: List<String>? = listOf("Action", "Adventure"),
        description: String? = "A fine adventure.",
        trackerAdult: Boolean? = null,
        metadataExpected: Boolean = true,
    ) = FamilyTitleInput(
        mangaId = mangaId,
        sourceId = sourceId,
        isLocal = isLocal,
        title = title,
        author = author,
        artist = artist,
        genres = genres,
        description = description,
        trackerAdult = trackerAdult,
        metadataExpected = metadataExpected,
    )

    private fun reason(
        config: FamilyFilterConfig = this.config,
        classification: SourceClassification = SourceClassification.SAFE,
        input: FamilyTitleInput = title(),
    ): FamilyBlockReason? {
        return (FamilyContentFilter.evaluate(config, classification, input) as? FamilyVerdict.Hidden)?.reason
    }

    @Test
    fun `family mode off shows everything`() {
        val off = config.copy(enabled = false)
        assertEquals(
            FamilyVerdict.Visible,
            FamilyContentFilter.evaluate(off, SourceClassification.ADULT, title(genres = listOf("Hentai"))),
        )
    }

    @Test
    fun `approved safe source with clean metadata is visible`() {
        assertEquals(FamilyVerdict.Visible, FamilyContentFilter.evaluate(config, SourceClassification.SAFE, title()))
        assertTrue(FamilyContentFilter.isVisible(config, SourceClassification.MIXED, title(sourceId = 11L)))
    }

    @Test
    fun `non-approved source is absent`() {
        assertEquals(FamilyBlockReason.SOURCE_NOT_APPROVED, reason(input = title(sourceId = 42L)))
    }

    @Test
    fun `unknown classification never clears even when the id was approved`() {
        // e.g. the extension was uninstalled after approval
        assertEquals(
            FamilyBlockReason.SOURCE_NOT_APPROVED,
            reason(classification = SourceClassification.UNKNOWN, input = title(sourceId = 10L)),
        )
    }

    @Test
    fun `adult classified source hides every title and cannot be approved`() {
        assertEquals(FamilyBlockReason.SOURCE_ADULT, reason(classification = SourceClassification.ADULT))
        assertFalse(FamilyContentFilter.isApprovable(SourceClassification.ADULT))
        assertFalse(FamilyContentFilter.isApprovable(SourceClassification.UNKNOWN))
        assertTrue(FamilyContentFilter.isApprovable(SourceClassification.SAFE))
        assertTrue(FamilyContentFilter.isApprovable(SourceClassification.MIXED))
    }

    @Test
    fun `adult genre tokens hide the title inside an approved source`() {
        for (genre in listOf("Hentai", "erotica", "SMUT", "Ecchi", "18+", "Mature", "Adult Romance", "Doujinshi")) {
            assertEquals(
                FamilyBlockReason.ADULT_METADATA,
                reason(input = title(genres = listOf("Action", genre))),
                "genre=$genre",
            )
        }
    }

    @Test
    fun `hard adult findings beat source approval`() {
        // Even from an approved MIXED source, a flagged title is removed.
        assertEquals(
            FamilyBlockReason.ADULT_METADATA,
            reason(classification = SourceClassification.MIXED, input = title(sourceId = 11L, genres = listOf("NSFW"))),
        )
    }

    @Test
    fun `tracker adult flag hides, missing tracker record gives no verdict either way`() {
        assertEquals(FamilyBlockReason.TRACKER_ADULT, reason(input = title(trackerAdult = true)))
        assertEquals(FamilyVerdict.Visible, FamilyContentFilter.evaluate(config, SourceClassification.SAFE, title(trackerAdult = null)))
        assertEquals(FamilyVerdict.Visible, FamilyContentFilter.evaluate(config, SourceClassification.SAFE, title(trackerAdult = false)))
    }

    @Test
    fun `parent keyword block wins over approvals and matches author too`() {
        assertEquals(FamilyBlockReason.PARENT_BLOCKED, reason(input = title(title = "The Cursed Tome of Ages")))
        assertEquals(FamilyBlockReason.PARENT_BLOCKED, reason(input = title(author = "Cursed Tome Society")))
        // …including over a local-title approval
        assertEquals(
            FamilyBlockReason.PARENT_BLOCKED,
            reason(input = title(mangaId = 99L, sourceId = 0L, isLocal = true, title = "Cursed Tome (local)")),
        )
    }

    @Test
    fun `local titles are hidden until individually approved`() {
        assertEquals(
            FamilyBlockReason.LOCAL_TITLE_NOT_APPROVED,
            reason(input = title(mangaId = 5L, sourceId = 0L, isLocal = true, genres = null, description = null)),
        )
        // Approved local titles skip the unknown-metadata gate (the parent reviewed the title itself)
        assertEquals(
            FamilyVerdict.Visible,
            FamilyContentFilter.evaluate(
                config,
                SourceClassification.UNKNOWN,
                title(mangaId = 99L, sourceId = 0L, isLocal = true, genres = null, description = null),
            ),
        )
    }

    @Test
    fun `approved sources remain visible without metadata at every stage`() {
        for (classification in listOf(SourceClassification.SAFE, SourceClassification.MIXED)) {
            for (metadataExpected in listOf(true, false)) {
                assertEquals(
                    FamilyVerdict.Visible,
                    FamilyContentFilter.evaluate(
                        config,
                        classification,
                        title(genres = null, description = null, metadataExpected = metadataExpected),
                    ),
                )
            }
        }
        val missingMetadata = title(genres = emptyList(), description = "  ")
        assertEquals(FamilyBlockReason.SOURCE_NOT_APPROVED, reason(input = missingMetadata.copy(sourceId = 77L)))
        assertEquals(FamilyBlockReason.SOURCE_NOT_APPROVED, reason(classification = SourceClassification.UNKNOWN, input = missingMetadata))
        assertEquals(FamilyBlockReason.SOURCE_ADULT, reason(classification = SourceClassification.ADULT, input = missingMetadata))
        assertEquals(FamilyBlockReason.PARENT_BLOCKED, reason(input = missingMetadata.copy(title = "Cursed Tome")))
        assertEquals(FamilyBlockReason.TRACKER_ADULT, reason(input = missingMetadata.copy(trackerAdult = true)))
    }

    @Test
    fun `listing-stage results rely on source classification not metadata presence`() {
        // Search/browse/storefront results carry no genres or description
        // until a details fetch; from an approved safe source they show.
        assertEquals(
            FamilyVerdict.Visible,
            FamilyContentFilter.evaluate(
                config,
                SourceClassification.SAFE,
                title(genres = null, description = null, metadataExpected = false),
            ),
        )
        // An explicit adult signal still hides a listing-stage result.
        assertEquals(
            FamilyBlockReason.ADULT_METADATA,
            reason(input = title(genres = listOf("Hentai"), metadataExpected = false)),
        )
        // And the source gates still apply at listing stage.
        assertEquals(
            FamilyBlockReason.SOURCE_NOT_APPROVED,
            reason(
                classification = SourceClassification.SAFE,
                input = title(sourceId = 77L, genres = null, description = null, metadataExpected = false),
            ),
        )
    }

    @Test
    fun `approved network title is visible even when its source is not allowlisted`() {
        val withTitle = config.copy(approvedTitleIds = setOf(501L))
        // Source 77 is NOT in approvedSourceIds, yet mangaId 501 is visible.
        assertEquals(
            FamilyVerdict.Visible,
            FamilyContentFilter.evaluate(
                withTitle,
                SourceClassification.SAFE,
                title(mangaId = 501L, sourceId = 77L),
            ),
        )
        // Approval clears unknown metadata only after the source has a
        // known non-adult classification. Cold-start UNKNOWN is blocked.
        assertEquals(
            FamilyVerdict.Visible,
            FamilyContentFilter.evaluate(
                withTitle,
                SourceClassification.SAFE,
                title(mangaId = 501L, sourceId = 77L, genres = null, description = null),
            ),
        )
        assertEquals(
            FamilyBlockReason.SOURCE_NOT_APPROVED,
            reason(
                config = withTitle,
                classification = SourceClassification.UNKNOWN,
                input = title(mangaId = 501L, sourceId = 77L, genres = null, description = null),
            ),
        )
        // A different title on the same unapproved source stays hidden.
        assertEquals(
            FamilyBlockReason.SOURCE_NOT_APPROVED,
            reason(
                config = withTitle,
                classification = SourceClassification.SAFE,
                input = title(mangaId = 502L, sourceId = 77L),
            ),
        )
    }

    @Test
    fun `parent keyword blocks and hard adult signals beat approvedTitleIds`() {
        val withTitle = config.copy(approvedTitleIds = setOf(501L))
        // Parent keyword block wins over approvedTitleIds.
        assertEquals(
            FamilyBlockReason.PARENT_BLOCKED,
            reason(
                config = withTitle,
                classification = SourceClassification.SAFE,
                input = title(mangaId = 501L, sourceId = 77L, title = "The Cursed Tome Returns"),
            ),
        )
        // Hard adult genre wins over approvedTitleIds.
        assertEquals(
            FamilyBlockReason.ADULT_METADATA,
            reason(
                config = withTitle,
                classification = SourceClassification.MIXED,
                input = title(mangaId = 501L, sourceId = 77L, genres = listOf("Action", "Hentai")),
            ),
        )
        // Tracker adult flag wins over approvedTitleIds.
        assertEquals(
            FamilyBlockReason.TRACKER_ADULT,
            reason(
                config = withTitle,
                classification = SourceClassification.SAFE,
                input = title(mangaId = 501L, sourceId = 77L, trackerAdult = true),
            ),
        )
        // Adult-classified source wins over approvedTitleIds.
        assertEquals(
            FamilyBlockReason.SOURCE_ADULT,
            reason(
                config = withTitle,
                classification = SourceClassification.ADULT,
                input = title(mangaId = 501L, sourceId = 77L),
            ),
        )
    }
}
