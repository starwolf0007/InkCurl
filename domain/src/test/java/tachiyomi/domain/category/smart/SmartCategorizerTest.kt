package tachiyomi.domain.category.smart

import eu.kanade.tachiyomi.source.model.SManga
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import tachiyomi.domain.category.model.Category
import tachiyomi.domain.library.model.LibraryManga
import tachiyomi.domain.manga.model.Manga

class SmartCategorizerTest {

    private val now = 1_700_000_000_000L
    private val hour = 60L * 60L * 1000L
    private val day = 24L * hour

    private fun sampleManga(
        id: Long,
        title: String,
        status: Int = SManga.ONGOING,
        source: Long = 10L,
        genres: List<String> = emptyList(),
        categories: List<Long> = listOf(Category.UNCATEGORIZED_ID),
        totalChapters: Long = 20L,
        readCount: Long = 0L,
        lastRead: Long = 0L,
        lastUpdate: Long = 0L,
        latestUpload: Long = 0L,
    ): LibraryManga = LibraryManga(
        manga = Manga.create().copy(
            id = id,
            title = title,
            status = status.toLong(),
            source = source,
            genre = genres,
            lastUpdate = lastUpdate,
        ),
        categories = categories,
        totalChapters = totalChapters,
        readCount = readCount,
        bookmarkCount = 0L,
        latestUpload = latestUpload,
        chapterFetchedAt = 0L,
        lastRead = lastRead,
    )

    @Test
    fun `default rules classify reading completed on-hiatus and plan-to-read deterministically`() {
        val library = listOf(
            sampleManga(id = 1, title = "Active Series", status = SManga.ONGOING, readCount = 5, totalChapters = 20),
            sampleManga(id = 2, title = "Finished Series", status = SManga.COMPLETED, readCount = 20, totalChapters = 20),
            sampleManga(id = 3, title = "Hiatus Series", status = SManga.ON_HIATUS, readCount = 10, totalChapters = 30),
            sampleManga(id = 4, title = "Unread Series", status = SManga.ONGOING, readCount = 0, totalChapters = 15),
        )

        val plan = SmartCategorizer.preview(
            library = library,
            categories = listOf(Category(0L, "Default", 0L, 0L)),
            rules = SmartCategorizer.defaultRules(),
            nowMillis = now,
        )

        assertTrue(plan.hasChanges)
        assertEquals(listOf("Reading", "Completed", "On Hiatus", "Plan to Read"), plan.categoriesToCreate)
        val byId = plan.changes.associateBy { it.mangaId }
        assertEquals(listOf("Reading"), byId.getValue(1).targetCategoryNames)
        assertEquals(listOf("Completed"), byId.getValue(2).targetCategoryNames)
        assertEquals(listOf("On Hiatus"), byId.getValue(3).targetCategoryNames)
        assertEquals(listOf("Plan to Read"), byId.getValue(4).targetCategoryNames)
    }

    @Test
    fun `ON_HIATUS never lands in Dropped even when Dropped rule is enabled`() {
        val hiatus = sampleManga(id = 10, title = "Hunter Hiatus", status = SManga.ON_HIATUS, readCount = 1)
        val cancelled = sampleManga(id = 11, title = "Axed Series", status = SManga.CANCELLED, readCount = 1)

        val rules = listOf(
            SmartCategoryRule(
                id = "dropped",
                kind = SmartCategoryRuleKind.DROPPED,
                targetCategoryName = "Dropped",
                enabled = true,
            ),
            SmartCategoryRule(
                id = "sneaky_genre_dropped",
                kind = SmartCategoryRuleKind.GENRE_MATCH,
                targetCategoryName = "Dropped",
                enabled = true,
                matchGenres = setOf("Action"),
            ),
        )
        val hiatusWithGenre = hiatus.copy(manga = hiatus.manga.copy(genre = listOf("Action")))

        val plan = SmartCategorizer.preview(
            library = listOf(hiatusWithGenre, cancelled),
            categories = emptyList(),
            rules = rules,
            nowMillis = now,
        )

        val byId = plan.changes.associateBy { it.mangaId }
        assertFalse(10L in byId, "ON_HIATUS must never land in Dropped")
        assertEquals(listOf("Dropped"), byId.getValue(11L).targetCategoryNames)
    }

    @Test
    fun `materialized All category is always rejected`() {
        val library = listOf(
            sampleManga(id = 1, title = "Any Series", status = SManga.COMPLETED),
        )
        val rules = listOf(
            SmartCategoryRule(
                id = "bad_all",
                kind = SmartCategoryRuleKind.COMPLETED,
                targetCategoryName = "All",
                enabled = true,
            ),
            SmartCategoryRule(
                id = "bad_all_case",
                kind = SmartCategoryRuleKind.COMPLETED,
                targetCategoryName = "  all  ",
                enabled = true,
            ),
        )

        val plan = SmartCategorizer.preview(
            library = library,
            categories = emptyList(),
            rules = rules,
            nowMillis = now,
        )

        assertFalse(plan.hasChanges)
        assertTrue(plan.categoriesToCreate.isEmpty())
        assertTrue(plan.rejectedReservedTargets.isNotEmpty())
    }

    @Test
    fun `pinned custom categories are locked and never refilled or modified`() {
        val pinnedReading = Category(id = 5L, name = "Reading", order = 0L, flags = Category.PINNED_FLAG)
        val pinnedCustom = Category(id = 6L, name = "Favorites", order = 1L, flags = Category.PINNED_FLAG)
        val library = listOf(
            sampleManga(
                id = 1,
                title = "Pinned Book",
                status = SManga.ONGOING,
                readCount = 4,
                totalChapters = 10,
                categories = listOf(6L),
            ),
            sampleManga(
                id = 2,
                title = "Completed Book",
                status = SManga.COMPLETED,
                readCount = 10,
                totalChapters = 10,
                categories = listOf(6L),
            ),
        )

        val plan = SmartCategorizer.preview(
            library = library,
            categories = listOf(pinnedReading, pinnedCustom),
            rules = SmartCategorizer.defaultRules(),
            nowMillis = now,
        )

        assertEquals(listOf("Reading"), plan.skippedPinnedCategories)
        assertFalse("Reading" in plan.categoriesToCreate)
        val byId = plan.changes.associateBy { it.mangaId }
        assertFalse(1L in byId, "Pinned Reading category must not be refilled")
        // Book 2 keeps its pinned custom category (6L) in previousCategoryIds while adding Completed.
        assertEquals(listOf(6L), byId.getValue(2L).previousCategoryIds)
        assertEquals(listOf("Completed"), byId.getValue(2L).targetCategoryNames)
    }

    @Test
    fun `genre source and recently-updated rules match deterministically`() {
        val library = listOf(
            sampleManga(
                id = 1,
                title = "Space Epic",
                genres = listOf("Sci-Fi", "Action"),
                source = 42L,
                latestUpload = now - 2 * day,
            ),
            sampleManga(
                id = 2,
                title = "Old Drama",
                genres = listOf("Drama"),
                source = 99L,
                latestUpload = now - 20 * day,
            ),
        )
        val rules = listOf(
            SmartCategoryRule(
                id = "scifi",
                kind = SmartCategoryRuleKind.GENRE_MATCH,
                targetCategoryName = "Sci-Fi",
                matchGenres = setOf("sci-fi"),
            ),
            SmartCategoryRule(
                id = "local_src",
                kind = SmartCategoryRuleKind.SOURCE_MATCH,
                targetCategoryName = "My Source",
                matchSourceNameContains = "mangadex",
            ),
            SmartCategoryRule(
                id = "fresh",
                kind = SmartCategoryRuleKind.RECENTLY_UPDATED,
                targetCategoryName = "Recently Updated",
                lookbackWindowMs = 7 * day,
            ),
        )

        val plan = SmartCategorizer.preview(
            library = library,
            categories = emptyList(),
            rules = rules,
            nowMillis = now,
            sourceNamesById = mapOf(42L to "MangaDex", 99L to "Other"),
        )

        assertEquals(1, plan.changes.size)
        assertEquals(
            listOf("Sci-Fi", "My Source", "Recently Updated"),
            plan.changes.first().targetCategoryNames,
        )
    }

    @Test
    fun `category pinned flag does not collide with hidden flag or sort masks`() {
        val base = Category(id = 3L, name = "Custom", order = 2L, flags = 0b01001100L)
        val pinned = base.withPinned(true)
        assertTrue(pinned.isPinned)
        assertFalse(pinned.isHidden)
        val hiddenAndPinned = pinned.withHidden(true)
        assertTrue(hiddenAndPinned.isPinned)
        assertTrue(hiddenAndPinned.isHidden)
        val unpinned = hiddenAndPinned.withPinned(false)
        assertFalse(unpinned.isPinned)
        assertTrue(unpinned.isHidden)
    }
}
