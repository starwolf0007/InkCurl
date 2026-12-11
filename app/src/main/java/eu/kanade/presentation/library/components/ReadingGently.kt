package eu.kanade.presentation.library.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import eu.kanade.presentation.theme.inkCurlAccent
import eu.kanade.presentation.theme.paperElevatedColor
import eu.kanade.presentation.theme.warmHeatHighColor
import eu.kanade.presentation.theme.warmHeatMidColor
import eu.kanade.presentation.theme.warmNavIndicatorColor
import eu.kanade.presentation.theme.warmProgressTrackColor
import tachiyomi.domain.history.model.HistoryWithRelations
import java.time.ZoneId
import java.util.Date
import kotlin.math.roundToInt

/** One genre's reading heat over the last 7 days (oldest day first). */
@Immutable
data class GenreHeatRow(
    val genre: String,
    /** Chapters read per day, 7 entries, oldest first. */
    val dayCounts: List<Int>,
    /** Heat level per day, 0 (none) .. 4 (most), same order as [dayCounts]. */
    val intensities: List<Int>,
)

/**
 * Aggregated, guilt-free reading stats for the "Your reading, gently" card.
 * Descriptive only — no streaks, no scores. Computed locally from History;
 * the posture tile from the prototype is deliberately absent because reading
 * posture is not recorded per session anywhere in the app.
 */
@Immutable
data class ReadingStats(
    val chaptersThisWeek: Int,
    val sittingsThisWeek: Int,
    /** Null when no page data exists for this week's chapters. */
    val avgPagesPerSitting: Int?,
    val genreRows: List<GenreHeatRow>,
)

object ReadingStatsCalculator {

    const val WEEK_DAYS = 7
    const val GENRE_WINDOW_DAYS = 90
    const val TOP_GENRES = 4
    const val MAX_HEAT = 4
    private const val SESSION_GAP_MS = 30L * 60L * 1000L

    /**
     * @param history reading history, already Family-Mode filtered by the caller
     * @param genresByManga genre names per manga id (library metadata)
     * @param pagesByChapter last page read per chapter id, for this week's chapters
     * @return null when there is no reading at all inside the genre window
     */
    fun compute(
        history: List<HistoryWithRelations>,
        genresByManga: Map<Long, List<String>>,
        pagesByChapter: Map<Long, Long>,
        now: Date = Date(),
    ): ReadingStats? {
        val zone = ZoneId.systemDefault()
        val today = now.toInstant().atZone(zone).toLocalDate()
        val weekStart = today.minusDays((WEEK_DAYS - 1).toLong())
        val genreStart = today.minusDays((GENRE_WINDOW_DAYS - 1).toLong())

        val dated = history.mapNotNull { entry ->
            val readAt = entry.readAt ?: return@mapNotNull null
            val date = readAt.toInstant().atZone(zone).toLocalDate()
            if (date.isBefore(genreStart) || date.isAfter(today)) return@mapNotNull null
            Triple(entry, readAt, date)
        }
        if (dated.isEmpty()) return null

        val week = dated.filter { !it.third.isBefore(weekStart) }

        // Sittings: runs of reads separated by more than the session gap.
        val weekSorted = week.sortedBy { it.second.time }
        var sittings = 0
        var previousTime: Long? = null
        for ((_, readAt, _) in weekSorted) {
            val prev = previousTime
            if (prev == null || readAt.time - prev > SESSION_GAP_MS) {
                sittings++
            }
            previousTime = readAt.time
        }

        // Pages per sitting from the week's distinct chapters (a chapter read
        // twice still contributes its pages once).
        val weekChapterIds = week.mapTo(mutableSetOf()) { it.first.chapterId }
        val pages = weekChapterIds.sumOf { pagesByChapter[it] ?: 0L }
        val avgPages = if (pages > 0 && sittings > 0) {
            (pages.toDouble() / sittings).roundToInt().coerceAtLeast(1)
        } else {
            null
        }

        // Genre totals over the wide window decide which genres get a row.
        val genreTotals = mutableMapOf<String, Int>()
        for ((entry, _, _) in dated) {
            val genres = genresByManga[entry.mangaId].orEmpty()
            for (genre in genres) {
                genreTotals[genre] = (genreTotals[genre] ?: 0) + 1
            }
        }
        val topGenres = genreTotals.entries
            .sortedWith(compareByDescending<Map.Entry<String, Int>> { it.value }.thenBy { it.key })
            .take(TOP_GENRES)
            .map { it.key }

        val days = (0 until WEEK_DAYS).map { weekStart.plusDays(it.toLong()) }
        val dayCountsByGenre = topGenres.map { genre ->
            days.map { day ->
                week.count { (entry, _, date) ->
                    date == day && genre in genresByManga[entry.mangaId].orEmpty()
                }
            }
        }
        val maxCell = dayCountsByGenre.maxOfOrNull { it.maxOrNull() ?: 0 } ?: 0
        val heatRows = topGenres.mapIndexed { index, genre ->
            val counts = dayCountsByGenre[index]
            GenreHeatRow(
                genre = genre,
                dayCounts = counts,
                intensities = counts.map { count -> heatIntensity(count, maxCell) },
            )
        }

        return ReadingStats(
            chaptersThisWeek = week.size,
            sittingsThisWeek = sittings,
            avgPagesPerSitting = avgPages,
            genreRows = heatRows,
        )
    }

    internal fun heatIntensity(count: Int, maxCell: Int): Int {
        if (count <= 0 || maxCell <= 0) return 0
        return ((count * MAX_HEAT + maxCell - 1) / maxCell).coerceIn(1, MAX_HEAT)
    }
}

@Composable
fun ReadingGentlyCard(
    stats: ReadingStats,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(
            text = "Your reading, gently",
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.padding(start = 8.dp, end = 8.dp),
        )
        BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
            val wide = maxWidth >= 560.dp
            if (wide) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    ThisWeekTile(stats = stats, modifier = Modifier.weight(1f))
                    if (stats.genreRows.isNotEmpty()) {
                        GenresTile(stats = stats, modifier = Modifier.weight(1f))
                    }
                }
            } else {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    ThisWeekTile(stats = stats, modifier = Modifier.fillMaxWidth())
                    if (stats.genreRows.isNotEmpty()) {
                        GenresTile(stats = stats, modifier = Modifier.fillMaxWidth())
                    }
                }
            }
        }
    }
}

@Composable
private fun ThisWeekTile(
    stats: ReadingStats,
    modifier: Modifier = Modifier,
) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.paperElevatedColor,
        modifier = modifier,
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text(
                text = "This week",
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Row(verticalAlignment = Alignment.Bottom) {
                Text(
                    text = stats.chaptersThisWeek.toString(),
                    style = MaterialTheme.typography.headlineMedium,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = if (stats.chaptersThisWeek == 1) "chapter" else "chapters",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(bottom = 4.dp),
                )
            }
            Text(
                text = thisWeekSubText(stats),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

private fun thisWeekSubText(stats: ReadingStats): String {
    val avg = stats.avgPagesPerSitting
    return when {
        stats.chaptersThisWeek == 0 ->
            "A quiet week — your books are patient."
        avg != null && stats.sittingsThisWeek <= 1 ->
            "About $avg pages in one sitting."
        avg != null ->
            "About $avg pages per sitting, across ${stats.sittingsThisWeek} sittings."
        stats.sittingsThisWeek <= 1 ->
            "All in one sitting."
        else ->
            "Across ${stats.sittingsThisWeek} sittings."
    }
}

@Composable
private fun GenresTile(
    stats: ReadingStats,
    modifier: Modifier = Modifier,
) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.paperElevatedColor,
        modifier = modifier,
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Text(
                text = "Genres lately",
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            stats.genreRows.forEach { row ->
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Text(
                        text = row.genre,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.width(86.dp),
                    )
                    row.intensities.forEach { level ->
                        Box(
                            modifier = Modifier
                                .size(12.dp)
                                .clip(RoundedCornerShape(3.dp))
                                .background(heatColor(level)),
                        )
                    }
                }
            }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                modifier = Modifier.padding(top = 2.dp),
            ) {
                Text(
                    text = "Less",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                (0..ReadingStatsCalculator.MAX_HEAT).forEach { level ->
                    Box(
                        modifier = Modifier
                            .size(8.dp)
                            .clip(RoundedCornerShape(2.dp))
                            .background(heatColor(level)),
                    )
                }
                Text(
                    text = "More",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun heatColor(level: Int): Color = when (level) {
    0 -> MaterialTheme.warmProgressTrackColor.copy(alpha = 0.45f)
    1 -> MaterialTheme.warmNavIndicatorColor
    2 -> MaterialTheme.warmHeatMidColor
    3 -> MaterialTheme.warmHeatHighColor
    else -> MaterialTheme.inkCurlAccent
}
