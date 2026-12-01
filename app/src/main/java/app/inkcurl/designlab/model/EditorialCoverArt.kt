package app.inkcurl.designlab.model

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.inkcurl.designlab.theme.InkCurlRadius
import app.inkcurl.designlab.theme.inkCurl

/**
 * Renders an art-forward, whole-artwork editorial cover preserving the story's original aspect ratio
 * with zero forced cropping, zero stretching, and zero overlaid badge clutter.
 */
@Composable
fun EditorialCoverArt(
    story: SampleStory,
    modifier: Modifier = Modifier,
    radius: Dp = InkCurlRadius.cover,
) {
    val palette = MaterialTheme.inkCurl
    val shape = RoundedCornerShape(radius)

    Box(
        modifier = modifier
            .fillMaxWidth()
            .aspectRatio(story.aspectRatio)
            .clip(shape)
            .border(0.75.dp, palette.coverFrame, shape),
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            // Base rag-paper cover stock
            drawRect(color = story.secondaryColor)

            // Subtle book spine crease on the left edge
            drawRect(
                color = Color.Black.copy(alpha = 0.08f),
                topLeft = Offset.Zero,
                size = Size(size.width * 0.035f, size.height),
            )
            drawLine(
                color = Color.Black.copy(alpha = 0.14f),
                start = Offset(size.width * 0.035f, 0f),
                end = Offset(size.width * 0.035f, size.height),
                strokeWidth = 1f,
            )

            // Inner editorial print frame
            val inset = size.minDimension * 0.085f
            val artTopLeft = Offset(inset + size.width * 0.02f, inset)
            val artSize = Size(
                width = (size.width - inset * 2 - size.width * 0.02f).coerceAtLeast(10f),
                height = (size.height - inset * 2).coerceAtLeast(10f),
            )

            drawMotif(
                motif = story.motif,
                topLeft = artTopLeft,
                artSize = artSize,
                primary = story.primaryColor,
                secondary = story.secondaryColor,
                accent = story.accentColor,
            )

            // Crisp hairline border around inner print plate
            drawRect(
                color = story.primaryColor.copy(alpha = 0.45f),
                topLeft = artTopLeft,
                size = artSize,
                style = Stroke(width = 1.2f),
            )
        }
    }
}

private fun DrawScope.drawMotif(
    motif: CoverMotif,
    topLeft: Offset,
    artSize: Size,
    primary: Color,
    secondary: Color,
    accent: Color,
) {
    val left = topLeft.x
    val top = topLeft.y
    val w = artSize.width
    val h = artSize.height

    when (motif) {
        CoverMotif.AtelierArch -> {
            drawRect(color = primary, topLeft = topLeft, size = artSize)
            // Warm architectural arch & sun disc
            drawCircle(
                color = accent,
                radius = w * 0.28f,
                center = Offset(left + w * 0.52f, top + h * 0.34f),
            )
            drawRoundRect(
                color = secondary,
                topLeft = Offset(left + w * 0.24f, top + h * 0.44f),
                size = Size(w * 0.52f, h * 0.56f),
                cornerRadius = CornerRadius(w * 0.26f, w * 0.26f),
            )
            drawRect(
                color = primary.copy(alpha = 0.85f),
                topLeft = Offset(left + w * 0.37f, top + h * 0.58f),
                size = Size(w * 0.26f, h * 0.42f),
            )
            // Editorial Japanese vertical seal block
            drawRect(
                color = accent,
                topLeft = Offset(left + w * 0.78f, top + h * 0.09f),
                size = Size(w * 0.11f, h * 0.24f),
            )
        }

        CoverMotif.LigneClaireCity -> {
            drawRect(color = primary, topLeft = topLeft, size = Size(w, h * 0.62f))
            drawRect(
                color = accent.copy(alpha = 0.25f),
                topLeft = Offset(left, top + h * 0.62f),
                size = Size(w, h * 0.38f),
            )
            // Geometric European ligne-claire towers
            val towers = listOf(
                Triple(0.08f, 0.36f, 0.18f),
                Triple(0.30f, 0.20f, 0.22f),
                Triple(0.56f, 0.28f, 0.19f),
                Triple(0.77f, 0.42f, 0.16f),
            )
            towers.forEachIndexed { idx, (rx, ry, rw) ->
                val col = if (idx == 1) accent else secondary
                drawRect(
                    color = col,
                    topLeft = Offset(left + w * rx, top + h * ry),
                    size = Size(w * rw, h * (1f - ry)),
                )
                drawRect(
                    color = primary,
                    topLeft = Offset(left + w * rx, top + h * ry),
                    size = Size(w * rw, h * (1f - ry)),
                    style = Stroke(width = 1.6f),
                )
            }
            // Horizon line
            drawLine(
                color = primary,
                start = Offset(left, top + h * 0.68f),
                end = Offset(left + w, top + h * 0.68f),
                strokeWidth = 2f,
            )
        }

        CoverMotif.WoodblockWave -> {
            drawRect(color = secondary, topLeft = topLeft, size = artSize)
            drawCircle(
                color = accent,
                radius = w * 0.22f,
                center = Offset(left + w * 0.68f, top + h * 0.26f),
            )
            // Layered woodblock wave curves
            for (layer in 0..2) {
                val baseY = top + h * (0.50f + layer * 0.14f)
                val wavePath = Path().apply {
                    moveTo(left, top + h)
                    lineTo(left, baseY)
                    cubicTo(
                        left + w * 0.28f,
                        baseY - h * 0.14f,
                        left + w * 0.56f,
                        baseY + h * 0.12f,
                        left + w,
                        baseY - h * 0.05f,
                    )
                    lineTo(left + w, top + h)
                    close()
                }
                drawPath(
                    path = wavePath,
                    color = primary.copy(alpha = 0.45f + layer * 0.24f),
                )
            }
        }

        CoverMotif.NoirHalftone -> {
            drawRect(color = primary, topLeft = topLeft, size = artSize)
            // Diagonal noir spotlight slash
            val beam = Path().apply {
                moveTo(left + w * 0.15f, top)
                lineTo(left + w * 0.62f, top)
                lineTo(left + w, top + h * 0.72f)
                lineTo(left + w * 0.42f, top + h)
                close()
            }
            drawPath(path = beam, color = secondary.copy(alpha = 0.92f))
            // Subtle comic halftone dots in upper corner
            val cols = 6
            val rows = 5
            for (r in 0 until rows) {
                for (c in 0 until cols) {
                    drawCircle(
                        color = accent.copy(alpha = 0.55f),
                        radius = w * 0.018f,
                        center = Offset(
                            left + w * (0.10f + c * 0.075f),
                            top + h * (0.64f + r * 0.065f),
                        ),
                    )
                }
            }
            drawRect(
                color = accent,
                topLeft = Offset(left + w * 0.10f, top + h * 0.14f),
                size = Size(w * 0.52f, h * 0.09f),
            )
        }

        CoverMotif.BotanicalMonograph -> {
            drawRect(color = secondary, topLeft = topLeft, size = artSize)
            drawRect(
                color = primary,
                topLeft = Offset(left, top),
                size = Size(w * 0.34f, h),
            )
            // Leaf silhouette & botanical grid lines
            drawCircle(
                color = primary.copy(alpha = 0.85f),
                radius = h * 0.28f,
                center = Offset(left + w * 0.67f, top + h * 0.46f),
            )
            drawCircle(
                color = accent.copy(alpha = 0.8f),
                radius = h * 0.14f,
                center = Offset(left + w * 0.54f, top + h * 0.62f),
            )
            drawLine(
                color = secondary,
                start = Offset(left + w * 0.67f, top + h * 0.22f),
                end = Offset(left + w * 0.67f, top + h * 0.84f),
                strokeWidth = 2f,
            )
        }

        CoverMotif.SolarAtlas -> {
            drawRect(color = primary, topLeft = topLeft, size = artSize)
            val center = Offset(left + w * 0.5f, top + h * 0.45f)
            drawCircle(color = accent, radius = w * 0.26f, center = center)
            drawCircle(
                color = secondary,
                radius = w * 0.36f,
                center = center,
                style = Stroke(width = 1.6f),
            )
            drawCircle(
                color = secondary.copy(alpha = 0.45f),
                radius = w * 0.44f,
                center = center,
                style = Stroke(width = 1f),
            )
            drawLine(
                color = secondary.copy(alpha = 0.6f),
                start = Offset(left + w * 0.12f, top + h * 0.82f),
                end = Offset(left + w * 0.88f, top + h * 0.82f),
                strokeWidth = 2f,
            )
        }

        CoverMotif.SumiMountain -> {
            drawRect(color = secondary, topLeft = topLeft, size = artSize)
            val peak1 = Path().apply {
                moveTo(left, top + h)
                lineTo(left + w * 0.38f, top + h * 0.34f)
                lineTo(left + w * 0.78f, top + h)
                close()
            }
            val peak2 = Path().apply {
                moveTo(left + w * 0.32f, top + h)
                lineTo(left + w * 0.74f, top + h * 0.46f)
                lineTo(left + w, top + h)
                close()
            }
            drawPath(path = peak1, color = primary)
            drawPath(path = peak2, color = primary.copy(alpha = 0.65f))
            // Vermilion hanko seal
            drawRect(
                color = accent,
                topLeft = Offset(left + w * 0.14f, top + h * 0.12f),
                size = Size(w * 0.13f, w * 0.13f),
            )
        }

        CoverMotif.VerticalScroll -> {
            drawRect(color = primary, topLeft = topLeft, size = artSize)
            // Three sequential tall vertical comic panels
            val panelGap = h * 0.045f
            val panelH = (h - panelGap * 4) / 3f
            val panelColors = listOf(secondary, accent.copy(alpha = 0.88f), secondary.copy(alpha = 0.92f))
            panelColors.forEachIndexed { idx, col ->
                val y = top + panelGap + idx * (panelH + panelGap)
                drawRect(
                    color = col,
                    topLeft = Offset(left + w * 0.12f, y),
                    size = Size(w * 0.76f, panelH),
                )
            }
        }
    }
}
