package eu.kanade.presentation.library.components

import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.parallel.Execution
import org.junit.jupiter.api.parallel.ExecutionMode
import tachiyomi.domain.history.model.HistoryWithRelations
import tachiyomi.domain.manga.model.MangaCover
import java.util.Calendar
import java.util.Date

@Execution(ExecutionMode.CONCURRENT)
class ReadingStatsCalculatorTest {

    private val now: Date = Calendar.getInstance().apply {
        set(2026, Calendar.DECEMBER, 11, 12, 0, 0)
        set(Calendar.MILLISECOND, 0)
    }.time

    private fun entry(
        mangaId: Long,
        chapterId: Long,
        daysAgo: Int,
        hour: Int = 10,
        minute: Int = 0,
    ): HistoryWithRelations {
        val cal = Calendar.getInstance().apply {
            time = now
            add(Calendar.DAY_OF_YEAR, -daysAgo)
            set(Calendar.HOUR_OF_DAY, hour)
            set(Calendar.MINUTE, minute)
        }
        return HistoryWithRelations(
            id = chapterId,
            chapterId = chapterId,
            mangaId = mangaId,
            title = "Title $mangaId",
            chapterNumber = 1.0,
            readAt = cal.time,
            readDuration = 0L,
            coverData = MangaCover(
                mangaId = mangaId,
                sourceId = 1L,
                isMangaFavorite = true,
                url = "",
                lastModified = 0L,
            ),
        )
    }

    @Test
    fun `No reading in the window returns null`() {
        ReadingStatsCalculator.compute(
            history = listOf(entry(mangaId = 1, chapterId = 1, daysAgo = 120)),
            genresByManga = mapOf(1L to listOf("Action")),
            pagesByChapter = emptyMap(),
            now = now,
        ) shouldBe null

        ReadingStatsCalculator.compute(
            history = emptyList(),
            genresByManga = emptyMap(),
            pagesByChapter = emptyMap(),
            now = now,
        ) shouldBe null
    }

    @Test
    fun `Chapters this week counts only the last seven days`() {
        val stats = ReadingStatsCalculator.compute(
            history = listOf(
                entry(mangaId = 1, chapterId = 1, daysAgo = 0),
                entry(mangaId = 1, chapterId = 2, daysAgo = 6),
                entry(mangaId = 1, chapterId = 3, daysAgo = 7),
                entry(mangaId = 1, chapterId = 4, daysAgo = 30),
            ),
            genresByManga = mapOf(1L to listOf("Action")),
            pagesByChapter = emptyMap(),
            now = now,
        )!!
        stats.chaptersThisWeek shouldBe 2
    }

    @Test
    fun `Sittings split on gaps over thirty minutes`() {
        val stats = ReadingStatsCalculator.compute(
            history = listOf(
                entry(mangaId = 1, chapterId = 1, daysAgo = 0, hour = 9, minute = 0),
                entry(mangaId = 1, chapterId = 2, daysAgo = 0, hour = 9, minute = 20),
                entry(mangaId = 1, chapterId = 3, daysAgo = 0, hour = 12, minute = 0),
            ),
            genresByManga = emptyMap(),
            pagesByChapter = emptyMap(),
            now = now,
        )!!
        stats.sittingsThisWeek shouldBe 2
        stats.chaptersThisWeek shouldBe 3
    }

    @Test
    fun `Pages per sitting averages distinct chapters over sittings`() {
        val stats = ReadingStatsCalculator.compute(
            history = listOf(
                entry(mangaId = 1, chapterId = 1, daysAgo = 0, hour = 9),
                entry(mangaId = 1, chapterId = 2, daysAgo = 0, hour = 12),
                // Same chapter re-read in the second sitting: pages count once.
                entry(mangaId = 1, chapterId = 2, daysAgo = 0, hour = 12, minute = 30),
            ),
            genresByManga = emptyMap(),
            pagesByChapter = mapOf(1L to 20L, 2L to 40L),
            now = now,
        )!!
        stats.sittingsThisWeek shouldBe 2
        stats.avgPagesPerSitting shouldBe 30
    }

    @Test
    fun `No page data leaves the average null`() {
        val stats = ReadingStatsCalculator.compute(
            history = listOf(entry(mangaId = 1, chapterId = 1, daysAgo = 0)),
            genresByManga = emptyMap(),
            pagesByChapter = emptyMap(),
            now = now,
        )!!
        stats.avgPagesPerSitting shouldBe null
    }

    @Test
    fun `Genre rows rank by ninety day totals and heat maps the week`() {
        val history = mutableListOf<HistoryWithRelations>()
        // Comedy: heavy 90-day history (20 chapters, 30 days ago), none this week.
        repeat(20) { i ->
            history += entry(mangaId = 2, chapterId = 100L + i, daysAgo = 30)
        }
        // Action: 3 chapters today, 1 yesterday.
        repeat(3) { i ->
            history += entry(mangaId = 1, chapterId = 200L + i, daysAgo = 0)
        }
        history += entry(mangaId = 1, chapterId = 210, daysAgo = 1)

        val stats = ReadingStatsCalculator.compute(
            history = history,
            genresByManga = mapOf(
                1L to listOf("Action"),
                2L to listOf("Comedy"),
            ),
            pagesByChapter = emptyMap(),
            now = now,
        )!!
        stats.genreRows.map { it.genre } shouldBe listOf("Comedy", "Action")
        val action = stats.genreRows.first { it.genre == "Action" }
        action.dayCounts.size shouldBe 7
        action.dayCounts.last() shouldBe 3
        action.dayCounts[5] shouldBe 1
        // Max cell is 3, so today saturates the heat scale.
        action.intensities.last() shouldBe 4
        action.intensities[5] shouldBe 2
        val comedy = stats.genreRows.first { it.genre == "Comedy" }
        comedy.dayCounts.all { it == 0 } shouldBe true
        comedy.intensities.all { it == 0 } shouldBe true
    }

    @Test
    fun `Heat intensity scales and clamps`() {
        ReadingStatsCalculator.heatIntensity(0, 5) shouldBe 0
        ReadingStatsCalculator.heatIntensity(5, 0) shouldBe 0
        ReadingStatsCalculator.heatIntensity(5, 5) shouldBe 4
        ReadingStatsCalculator.heatIntensity(1, 5) shouldBe 1
        ReadingStatsCalculator.heatIntensity(3, 5) shouldBe 3
    }

    @Test
    fun `Entries without a read date are ignored`() {
        val undated = entry(mangaId = 1, chapterId = 1, daysAgo = 0).copy(readAt = null)
        ReadingStatsCalculator.compute(
            history = listOf(undated),
            genresByManga = mapOf(1L to listOf("Action")),
            pagesByChapter = emptyMap(),
            now = now,
        ) shouldBe null
    }
}
