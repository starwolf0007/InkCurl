package eu.kanade.presentation.more

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.tooling.preview.PreviewLightDark
import androidx.compose.ui.unit.dp
import eu.kanade.presentation.theme.TachiyomiPreviewTheme
import eu.kanade.presentation.theme.inkCurlAccent
import eu.kanade.presentation.theme.paperEdgeDeepColor
import eu.kanade.presentation.theme.paperElevatedColor
import eu.kanade.presentation.theme.warmProgressTrackColor
import eu.kanade.tachiyomi.ui.more.NewUpdateScreenModel

/**
 * The curling-page animation shown while the in-app updater downloads (and
 * once it has downloaded, ready to install). It echoes the app icon's open
 * book: the right page's top corner peels back as the real download
 * progresses, with a vermilion accent at the lifted tip and a thin progress
 * track underneath.
 *
 * The animation is deliberately progress-driven, not time-driven: there is
 * no looping motion, so it stays calm and never fakes completion — the curl
 * and the track both sit exactly at [progress]. With reduced motion on, the
 * page stays flat and only the track fills.
 *
 * Decorative only: the download percentage is already announced by the
 * update screen's button text, so this Canvas carries no semantics.
 */
@Composable
fun UpdateDownloadAnimation(
    progress: Int,
    reduceMotion: Boolean,
    modifier: Modifier = Modifier,
) {
    val pageFill = MaterialTheme.paperElevatedColor
    val pageUnderside = MaterialTheme.paperEdgeDeepColor
    val outline = MaterialTheme.colorScheme.outline
    val faintLine = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.16f)
    val accent = MaterialTheme.inkCurlAccent
    val trackColor = MaterialTheme.warmProgressTrackColor
    val fraction = curlFractionForProgress(progress)
    // Reduced motion: flat pages, honest track only.
    val curl = if (reduceMotion) 0f else fraction

    Canvas(modifier = modifier.size(132.dp, 96.dp)) {
        val w = size.width
        val h = size.height
        val bookTop = 0f
        val bookBottom = h * 0.76f
        val bookHeight = bookBottom - bookTop
        val pageWidth = w * 0.46f
        val leftX = w * 0.02f
        val rightX = w * 0.52f
        val spineX = w * 0.5f
        val corner = 6.dp.toPx()
        val stroke = 1.dp.toPx()
        val lineHeight = 3.dp.toPx()

        // Left page.
        drawRoundRect(
            color = pageFill,
            topLeft = Offset(leftX, bookTop),
            size = androidx.compose.ui.geometry.Size(pageWidth, bookHeight),
            cornerRadius = CornerRadius(corner, corner),
        )
        drawRoundRect(
            color = outline,
            topLeft = Offset(leftX, bookTop),
            size = androidx.compose.ui.geometry.Size(pageWidth, bookHeight),
            cornerRadius = CornerRadius(corner, corner),
            style = Stroke(width = stroke),
        )

        // Right page.
        drawRoundRect(
            color = pageFill,
            topLeft = Offset(rightX, bookTop),
            size = androidx.compose.ui.geometry.Size(pageWidth, bookHeight),
            cornerRadius = CornerRadius(corner, corner),
        )
        drawRoundRect(
            color = outline,
            topLeft = Offset(rightX, bookTop),
            size = androidx.compose.ui.geometry.Size(pageWidth, bookHeight),
            cornerRadius = CornerRadius(corner, corner),
            style = Stroke(width = stroke),
        )

        // Centre spine.
        drawLine(
            color = outline,
            start = Offset(spineX, bookTop + corner),
            end = Offset(spineX, bookBottom - corner),
            strokeWidth = stroke,
            alpha = 0.6f,
        )

        // Faint text lines on both pages.
        val lineWidth = pageWidth * 0.62f
        val lineXs = listOf(leftX + pageWidth * 0.16f, rightX + pageWidth * 0.16f)
        val lineYs = listOf(0.22f, 0.40f, 0.58f).map { bookTop + bookHeight * it }
        for (lineX in lineXs) {
            for (lineY in lineYs) {
                drawRoundRect(
                    color = faintLine,
                    topLeft = Offset(lineX, lineY),
                    size = androidx.compose.ui.geometry.Size(lineWidth, lineHeight),
                    cornerRadius = CornerRadius(lineHeight / 2f, lineHeight / 2f),
                )
            }
        }

        // Curling top-right corner of the right page: the peel grows with
        // real download progress.
        if (curl > 0f) {
            val cornerX = rightX + pageWidth
            val anchorTop = Offset(cornerX - curl * pageWidth * 0.55f, bookTop)
            val anchorRight = Offset(cornerX, bookTop + curl * bookHeight * 0.55f)
            val liftedTip = Offset(
                cornerX - curl * pageWidth * 0.34f,
                bookTop - curl * bookHeight * 0.30f,
            )
            val flap = Path().apply {
                moveTo(anchorTop.x, anchorTop.y)
                quadraticTo(liftedTip.x, liftedTip.y, anchorRight.x, anchorRight.y)
                lineTo(cornerX, bookTop)
                close()
            }
            drawPath(path = flap, color = pageUnderside)
            drawPath(path = flap, color = outline, style = Stroke(width = stroke))
            // Vermilion mark at the lifted tip, echoing the icon's accent.
            drawCircle(
                color = accent,
                radius = 3.dp.toPx(),
                center = liftedTip,
            )
        }

        // Honest progress track underneath the book.
        val trackY = h * 0.88f
        val trackHeight = 4.dp.toPx()
        val trackLeft = w * 0.10f
        val trackWidth = w * 0.80f
        drawRoundRect(
            color = trackColor,
            topLeft = Offset(trackLeft, trackY),
            size = androidx.compose.ui.geometry.Size(trackWidth, trackHeight),
            cornerRadius = CornerRadius(trackHeight / 2f, trackHeight / 2f),
        )
        drawRoundRect(
            color = accent,
            topLeft = Offset(trackLeft, trackY),
            size = androidx.compose.ui.geometry.Size(trackWidth * fraction, trackHeight),
            cornerRadius = CornerRadius(trackHeight / 2f, trackHeight / 2f),
        )
    }
}

/** Download percent (0-100) as a clamped 0-1 fraction driving the curl and track. */
fun curlFractionForProgress(progress: Int): Float {
    return (progress.coerceIn(0, 100) / 100f)
}

/**
 * The animation belongs to the active download/install window: while the APK
 * is downloading, and once it is downloaded and waiting for install. It is
 * hidden on the plain "update available" and "download failed" states.
 */
fun isUpdateAnimationVisible(stage: NewUpdateScreenModel.Stage): Boolean {
    return stage == NewUpdateScreenModel.Stage.Downloading ||
        stage == NewUpdateScreenModel.Stage.Downloaded
}

@PreviewLightDark
@Composable
private fun UpdateDownloadAnimationPreview() {
    TachiyomiPreviewTheme {
        UpdateDownloadAnimation(progress = 45, reduceMotion = false)
    }
}
