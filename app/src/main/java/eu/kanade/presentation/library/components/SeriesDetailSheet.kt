package eu.kanade.presentation.library.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import eu.kanade.presentation.theme.paperBackground
import eu.kanade.presentation.util.formatChapterNumber
import mihon.icons.materialsymbols.MaterialSymbols
import mihon.icons.materialsymbols.rounded.Bookmark
import mihon.icons.materialsymbols.rounded.Close
import tachiyomi.domain.chapter.model.Chapter
import tachiyomi.domain.manga.model.Manga
import tachiyomi.domain.manga.model.MangaCover

@Immutable
data class SurroundingChapterRow(
    val chapter: Chapter,
    val numberLabel: String,
    val subtitle: String,
    val isCurrent: Boolean,
    val isRead: Boolean,
    val isDownloaded: Boolean,
    val isNextUp: Boolean,
)

@Immutable
data class SeriesDetailSheetData(
    val manga: Manga,
    val categoryLabel: String,
    val totalChapters: Long,
    val downloadedCount: Int,
    val unreadCount: Long,
    val lastReadChapterLabel: String?,
    val lastReadPageNumber: Int?,
    val nextUpChapter: Chapter?,
    val nextUpChapterLabel: String?,
    val surroundingChapters: List<SurroundingChapterRow>,
    val learnedAspect: Float?,
)

fun buildSurroundingChapterRows(
    chapters: List<Chapter>,
    downloadedChapterIds: Set<Long>,
    lastReadChapterId: Long?,
    nextUpChapterId: Long?,
): List<SurroundingChapterRow> {
    if (chapters.isEmpty()) return emptyList()

    val ordered = if (chapters.any { it.isRecognizedNumber }) {
        chapters.sortedWith(
            compareBy<Chapter>(
                { !it.isRecognizedNumber },
                { if (it.isRecognizedNumber) it.chapterNumber else Double.MAX_VALUE },
            ),
        )
    } else {
        chapters
    }

    val anchorIndex = when {
        lastReadChapterId != null -> ordered.indexOfFirst { it.id == lastReadChapterId }
        nextUpChapterId != null -> ordered.indexOfFirst { it.id == nextUpChapterId }
        else -> ordered.indexOfLast { it.read }
    }.let { index ->
        if (index >= 0) index else 0
    }

    val window = if (ordered.size <= 5) {
        ordered
    } else {
        val idealStart = (anchorIndex - 2).coerceAtLeast(0)
        val endExclusive = (idealStart + 5).coerceAtMost(ordered.size)
        val start = (endExclusive - 5).coerceAtLeast(0)
        ordered.subList(start, endExclusive)
    }

    return window.map { chapter ->
        val numberLabel = if (chapter.isRecognizedNumber) {
            "Ch. ${formatChapterNumber(chapter.chapterNumber)}"
        } else {
            chapter.name.trim().ifBlank { "Chapter" }
        }
        val subtitle = if (chapter.isRecognizedNumber) {
            val trimmedName = chapter.name.trim()
            if (trimmedName.isNotBlank() && !trimmedName.equals(numberLabel, ignoreCase = true)) {
                trimmedName
            } else {
                chapter.scanlator?.trim().orEmpty()
            }
        } else {
            chapter.scanlator?.trim().orEmpty()
        }
        SurroundingChapterRow(
            chapter = chapter,
            numberLabel = numberLabel,
            subtitle = subtitle,
            isCurrent = lastReadChapterId != null && chapter.id == lastReadChapterId,
            isRead = chapter.read,
            isDownloaded = chapter.id in downloadedChapterIds,
            isNextUp = nextUpChapterId != null && chapter.id == nextUpChapterId,
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SeriesDetailSheetModal(
    data: SeriesDetailSheetData,
    onDismiss: () -> Unit,
    onResumeClick: (Chapter?) -> Unit,
    onKeepClick: () -> Unit,
    onTryPageFitClick: () -> Unit,
    onChapterClick: (Chapter) -> Unit,
    modifier: Modifier = Modifier,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        contentColor = MaterialTheme.colorScheme.onSurface,
        modifier = modifier,
    ) {
        SeriesDetailPaneContent(
            data = data,
            showCloseButton = true,
            onClose = onDismiss,
            onResumeClick = onResumeClick,
            onKeepClick = onKeepClick,
            onTryPageFitClick = onTryPageFitClick,
            onChapterClick = onChapterClick,
        )
    }
}

@Composable
fun SeriesDetailPaneContent(
    data: SeriesDetailSheetData,
    showCloseButton: Boolean,
    onClose: () -> Unit,
    onResumeClick: (Chapter?) -> Unit,
    onKeepClick: () -> Unit,
    onTryPageFitClick: () -> Unit,
    onChapterClick: (Chapter) -> Unit,
    modifier: Modifier = Modifier,
) {
    val scrollState = rememberScrollState()
    val creatorLine = listOfNotNull(
        data.manga.author?.trim()?.takeIf { it.isNotBlank() },
        data.manga.artist?.trim()?.takeIf { it.isNotBlank() },
    ).distinct().joinToString(" · ")

    Column(
        modifier = modifier
            .fillMaxWidth()
            .verticalScroll(scrollState)
            .padding(horizontal = 20.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        // 1. Split top banner. The cover keeps its true shape (standing rule:
        // covers are never cropped) — it renders at its learned aspect, height-
        // capped at the banner height and width-capped at ~55% of the banner,
        // letterboxed on the paper background; the text panel takes the rest.
        // Unknown aspect falls back to an equal split, still Fit, never Crop.
        // No ancestor clip on the banner: a fitted cover that exactly fills
        // its slot would lose its corners to the rounding, and covers are
        // never cropped. The banner background draws the rounded silhouette
        // itself, the text panel rounds only its own outer (end) corners,
        // and the cover keeps its true square shape.
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxWidth()
                .height(196.dp)
                .background(MaterialTheme.colorScheme.surfaceContainerHigh, RoundedCornerShape(16.dp)),
        ) {
            val bannerWidthDp = maxWidth.value
            Row(modifier = Modifier.fillMaxSize()) {
            val coverModel = MangaCover(
                mangaId = data.manga.id,
                sourceId = data.manga.source,
                isMangaFavorite = data.manga.favorite,
                url = data.manga.thumbnailUrl,
                lastModified = data.manga.coverLastModified,
            )
            val coverWidth = bannerCoverWidthDp(
                bannerWidthDp = bannerWidthDp,
                bannerHeightDp = 196f,
                learnedAspect = data.learnedAspect,
            )
            if (coverWidth != null) {
                Box(
                    modifier = Modifier
                        .width(coverWidth.dp)
                        .fillMaxHeight()
                        .background(MaterialTheme.paperBackground),
                    contentAlignment = Alignment.Center,
                ) {
                    AsyncImage(
                        model = coverModel,
                        contentDescription = data.manga.title,
                        contentScale = ContentScale.Fit,
                        modifier = Modifier.fillMaxSize(),
                    )
                }
            } else {
                AsyncImage(
                    model = coverModel,
                    contentDescription = data.manga.title,
                    contentScale = ContentScale.Fit,
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .background(MaterialTheme.paperBackground),
                )
            }

            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .background(
                        MaterialTheme.colorScheme.surfaceContainerHighest,
                        RoundedCornerShape(topEnd = 16.dp, bottomEnd = 16.dp),
                    ),
            ) {
                if (showCloseButton) {
                    Surface(
                        shape = CircleShape,
                        color = MaterialTheme.colorScheme.surfaceContainer.copy(alpha = 0.85f),
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .padding(8.dp)
                            .size(32.dp),
                    ) {
                        IconButton(
                            onClick = onClose,
                            modifier = Modifier.fillMaxSize(),
                        ) {
                            Icon(
                                imageVector = MaterialSymbols.Rounded.Close,
                                contentDescription = "Close",
                                tint = MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier.size(18.dp),
                            )
                        }
                    }
                }

                Column(
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .fillMaxWidth()
                        .background(
                            Brush.verticalGradient(
                                colors = listOf(
                                    MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = 0f),
                                    MaterialTheme.colorScheme.scrim.copy(alpha = 0.28f),
                                ),
                            ),
                        )
                        .padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    Text(
                        text = "Where you left off",
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.primary,
                    )
                    Text(
                        text = "${data.lastReadChapterLabel ?: "Start"} · Page ${data.lastReadPageNumber ?: 1}",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            }
        }

        // Put the existing reading action immediately below the cover banner.
        Button(
            onClick = { onResumeClick(data.nextUpChapter) },
            shape = RoundedCornerShape(50),
            colors = ButtonDefaults.buttonColors(
                containerColor = MaterialTheme.colorScheme.primary,
                contentColor = MaterialTheme.colorScheme.onPrimary,
            ),
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 50.dp),
        ) {
            Text(
                text = "Resume • ${data.nextUpChapterLabel ?: data.lastReadChapterLabel ?: "Start"}",
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }

        // Keep the nearby chapters ahead of metadata and secondary actions.
        if (data.surroundingChapters.isNotEmpty()) {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = "Around where you left off",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface,
                )

                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    data.surroundingChapters.forEach { row ->
                        SurroundingChapterItem(
                            row = row,
                            onClick = { onChapterClick(row.chapter) },
                        )
                    }
                }
            }
        }

        // Metadata and synopsis
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            if (data.categoryLabel.isNotBlank()) {
                Text(
                    text = data.categoryLabel.uppercase(),
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
            Text(
                text = data.manga.title,
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface,
            )
            if (creatorLine.isNotBlank()) {
                Text(
                    text = creatorLine,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Text(
                text = "${data.totalChapters} chapters · ${data.downloadedCount} downloaded · ${data.unreadCount} unread",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            val description = data.manga.description?.trim().orEmpty()
            if (description.isNotBlank()) {
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = description,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 4,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }

        // Reading status
        Surface(
            shape = RoundedCornerShape(12.dp),
            color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.35f),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text(
                text = buildStatusCalloutText(data),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
            )
        }

        // Keep secondary actions available without pushing reading actions down.
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            val pillBorder = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
            val pillColors = ButtonDefaults.outlinedButtonColors(
                contentColor = MaterialTheme.colorScheme.onSurface,
            )

            OutlinedButton(
                onClick = onKeepClick,
                shape = RoundedCornerShape(50),
                border = pillBorder,
                colors = pillColors,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp),
            ) {
                Icon(
                    imageVector = MaterialSymbols.Rounded.Bookmark,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = "Keep",
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Medium,
                )
            }

            OutlinedButton(
                onClick = onTryPageFitClick,
                shape = RoundedCornerShape(50),
                border = pillBorder,
                colors = pillColors,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp),
            ) {
                Text(
                    text = "Try page fit",
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Medium,
                )
            }

            OutlinedButton(
                onClick = onClose,
                shape = RoundedCornerShape(50),
                border = pillBorder,
                colors = pillColors,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp),
            ) {
                Text(
                    text = "Back to library",
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Medium,
                )
            }
        }

        Spacer(modifier = Modifier.height(12.dp))
    }
}

@Composable
private fun SurroundingChapterItem(
    row: SurroundingChapterRow,
    onClick: () -> Unit,
) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(10.dp),
        color = if (row.isCurrent) {
            MaterialTheme.colorScheme.surfaceContainerHigh
        } else {
            MaterialTheme.colorScheme.surfaceContainerLow
        },
        border = if (row.isCurrent) {
            BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
        } else {
            null
        },
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Text(
                    text = row.numberLabel,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = if (row.isCurrent || row.isNextUp) {
                        FontWeight.SemiBold
                    } else {
                        FontWeight.Medium
                    },
                    color = if (row.isRead && !row.isCurrent) {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    } else {
                        MaterialTheme.colorScheme.onSurface
                    },
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (row.subtitle.isNotBlank()) {
                    Text(
                        text = row.subtitle,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }

            val (statusLabel, statusColor, statusWeight) = when {
                row.isCurrent -> Triple(
                    "You are here",
                    MaterialTheme.colorScheme.primary,
                    FontWeight.SemiBold,
                )
                row.isRead -> Triple(
                    "✓ Read",
                    MaterialTheme.colorScheme.onSurfaceVariant,
                    FontWeight.Normal,
                )
                row.isDownloaded -> Triple(
                    "On device",
                    MaterialTheme.colorScheme.primary,
                    FontWeight.Medium,
                )
                else -> Triple(
                    "Online",
                    MaterialTheme.colorScheme.onSurfaceVariant,
                    FontWeight.Normal,
                )
            }

            Text(
                text = statusLabel,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = statusWeight,
                color = statusColor,
                maxLines = 1,
            )
        }
    }
}

/**
 * Width (dp) for the title-card banner cover at its true aspect: the width the
 * cover takes at the full banner height, capped at 55% of the banner width so
 * very wide covers (banners, magazine spreads) still leave room for the text
 * panel. Returns null when the aspect is unknown — the caller then falls back
 * to an equal split with ContentScale.Fit (never Crop).
 */
internal fun bannerCoverWidthDp(
    bannerWidthDp: Float,
    bannerHeightDp: Float,
    learnedAspect: Float?,
): Float? {
    val aspect = learnedAspect?.takeIf { it > 0f } ?: return null
    return minOf(bannerHeightDp * aspect, bannerWidthDp * 0.55f)
}

private fun buildStatusCalloutText(data: SeriesDetailSheetData): String {
    val lastRead = data.lastReadChapterLabel
    val page = data.lastReadPageNumber ?: 1
    val nextUp = data.nextUpChapterLabel
    return when {
        lastRead != null && nextUp != null ->
            "You left off: $lastRead · Page $page — next up, $nextUp."
        lastRead != null && data.unreadCount == 0L ->
            "You left off: $lastRead · Page $page — all caught up."
        lastRead != null ->
            "You left off: $lastRead · Page $page."
        nextUp != null ->
            "Ready to start — next up, $nextUp."
        data.totalChapters == 0L ->
            "No chapters loaded yet."
        else ->
            "All caught up."
    }
}
