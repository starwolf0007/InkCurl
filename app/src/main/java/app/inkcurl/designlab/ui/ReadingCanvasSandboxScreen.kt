package app.inkcurl.designlab.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.dp
import app.inkcurl.designlab.adaptive.AdaptiveLabLayout
import app.inkcurl.designlab.adaptive.FoldPosture
import app.inkcurl.designlab.model.SampleStory
import app.inkcurl.designlab.theme.InkCurlFilterChip
import app.inkcurl.designlab.theme.InkCurlRadius
import app.inkcurl.designlab.theme.InkCurlSectionHeader
import app.inkcurl.designlab.theme.inkCurl
import app.inkcurl.designlab.theme.matteCard

enum class CanvasFitMode(val label: String) {
    AutoBook("Auto Spread / Single"),
    SinglePage("Single Whole Page"),
    WideDouble("Wide Spread"),
    TallVertical("Tall Vertical"),
}

@Composable
fun ReadingCanvasSandboxScreen(
    story: SampleStory,
    layout: AdaptiveLabLayout,
    fitMode: CanvasFitMode,
    onFitModeChange: (CanvasFitMode) -> Unit,
    isRtl: Boolean,
    onToggleRtl: () -> Unit,
    currentPage: Int,
    onPageChange: (Int) -> Unit,
    zoomLevel: Float,
    onZoomChange: (Float) -> Unit,
    showHingeGuide: Boolean,
    modifier: Modifier = Modifier,
) {
    val palette = MaterialTheme.inkCurl
    val hPad = layout.horizontalPaddingDp.dp
    val showSpread = when (fitMode) {
        CanvasFitMode.AutoBook -> layout.useTwoPane || layout.posture == FoldPosture.Book
        CanvasFitMode.WideDouble -> true
        CanvasFitMode.SinglePage, CanvasFitMode.TallVertical -> false
    }
    val nextPage = (currentPage + 1).coerceAtMost(story.totalPagesInChapter)
    val leftPageNum = if (isRtl) nextPage else currentPage
    val rightPageNum = if (isRtl) currentPage else nextPage

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = hPad, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        InkCurlSectionHeader(
            title = "Reading Canvas Concept",
            subtitle = "Stage C Concept Sandbox (Prototype Only — Not Production WebGPU)",
        )

        // Reading continuity telemetry strip (proves state survival across fold/unfold/resize)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .matteCard(radius = InkCurlRadius.chip)
                .padding(horizontal = 14.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "${story.title} · Ch. ${story.readChapters.coerceAtLeast(1)}",
                    style = MaterialTheme.typography.titleSmall,
                    color = palette.inkPrimary,
                )
                Text(
                    text = if (showSpread) {
                        "Paired spread p.$leftPageNum–$rightPageNum · ${if (isRtl) "RTL Manga" else "LTR Comics"} · ${"%.1f".format(zoomLevel)}×"
                    } else {
                        "Single whole page p.$currentPage/${story.totalPagesInChapter} · ${if (isRtl) "RTL" else "LTR"} · ${"%.1f".format(zoomLevel)}×"
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = palette.inkSecondary,
                )
            }
            Text(
                text = if (layout.posture == FoldPosture.Book) "Hinge-Aware" else "${layout.widthDp}dp",
                style = MaterialTheme.typography.labelMedium,
                color = palette.accent,
            )
        }

        // Fit & direction controls
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            CanvasFitMode.entries.forEach { mode ->
                InkCurlFilterChip(
                    label = mode.label,
                    selected = fitMode == mode,
                    onClick = { onFitModeChange(mode) },
                )
            }
            InkCurlFilterChip(
                label = if (isRtl) "Direction: RTL (Manga)" else "Direction: LTR (Comics)",
                selected = true,
                onClick = onToggleRtl,
            )
        }

        // Artwork viewport (whole artwork preserved without cropping)
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .matteCard()
                .padding(14.dp),
            contentAlignment = Alignment.Center,
        ) {
            if (showSpread) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    EditorialComicPagePlate(
                        pageNumber = leftPageNum,
                        story = story,
                        isRightPage = false,
                        modifier = Modifier.weight(1f),
                    )
                    // Physical hinge gap respected only when Book posture provides hinge bounds
                    val centerGap = if (layout.posture == FoldPosture.Book && layout.hingeWidthDp > 0) {
                        layout.hingeWidthDp.dp
                    } else {
                        4.dp
                    }
                    Box(
                        modifier = Modifier.width(centerGap),
                        contentAlignment = Alignment.Center,
                    ) {
                        if (showHingeGuide && layout.posture == FoldPosture.Book) {
                            Box(
                                modifier = Modifier
                                    .width(2.dp)
                                    .height(200.dp)
                                    .background(palette.accent.copy(alpha = 0.45f)),
                            )
                        }
                    }
                    EditorialComicPagePlate(
                        pageNumber = rightPageNum,
                        story = story,
                        isRightPage = true,
                        modifier = Modifier.weight(1f),
                    )
                }
            } else {
                val ratio = if (fitMode == CanvasFitMode.TallVertical) 0.52f else story.aspectRatio.coerceIn(0.65f, 1.3f)
                Box(
                    modifier = Modifier
                        .fillMaxWidth(if (layout.useTwoPane) 0.56f else 0.92f)
                        .aspectRatio(ratio),
                ) {
                    EditorialComicPagePlate(
                        pageNumber = currentPage,
                        story = story,
                        isRightPage = false,
                        modifier = Modifier.fillMaxSize(),
                    )
                }
            }
        }

        // Page turn & zoom controls
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            OutlinedButton(
                onClick = {
                    val step = if (showSpread) 2 else 1
                    onPageChange((currentPage - step).coerceAtLeast(1))
                },
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
            ) {
                Icon(Icons.AutoMirrored.Outlined.KeyboardArrowLeft, contentDescription = null)
                Text("Prev")
            }

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Zoom continuity: ${"%.2f".format(zoomLevel)}×",
                    style = MaterialTheme.typography.labelMedium,
                    color = palette.inkSecondary,
                )
                Slider(
                    value = zoomLevel,
                    onValueChange = onZoomChange,
                    valueRange = 1.0f..2.5f,
                )
            }

            OutlinedButton(
                onClick = {
                    val step = if (showSpread) 2 else 1
                    onPageChange((currentPage + step).coerceAtMost(story.totalPagesInChapter))
                },
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
            ) {
                Text("Next")
                Icon(Icons.AutoMirrored.Outlined.KeyboardArrowRight, contentDescription = null)
            }
        }
    }
}

@Composable
private fun EditorialComicPagePlate(
    pageNumber: Int,
    story: SampleStory,
    isRightPage: Boolean,
    modifier: Modifier = Modifier,
) {
    val palette = MaterialTheme.inkCurl
    val shape = RoundedCornerShape(4.dp)
    Box(
        modifier = modifier
            .aspectRatio(0.70f)
            .clip(shape)
            .background(Color(0xFFFAF6EE))
            .border(0.75.dp, palette.coverFrame, shape),
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val pad = size.width * 0.08f
            val innerW = size.width - pad * 2
            val innerH = size.height - pad * 2
            val gutter = size.width * 0.035f
            val ink = Color(0xFF1D1B18)

            // Subtle book spine shadow near inner binding
            val spineX = if (isRightPage) 0f else size.width - size.width * 0.05f
            drawRect(
                color = Color.Black.copy(alpha = 0.05f),
                topLeft = Offset(spineX, 0f),
                size = Size(size.width * 0.05f, size.height),
            )

            // Crisp manga/comic panel layout preserving clean ink lines
            val topH = innerH * 0.42f
            val bottomH = innerH - topH - gutter
            val leftW = innerW * 0.46f
            val rightW = innerW - leftW - gutter

            // Top establishing panel
            drawRect(
                color = story.primaryColor.copy(alpha = if (pageNumber % 2 == 0) 0.14f else 0.22f),
                topLeft = Offset(pad, pad),
                size = Size(innerW, topH),
            )
            drawRect(
                color = ink,
                topLeft = Offset(pad, pad),
                size = Size(innerW, topH),
                style = Stroke(width = 2f),
            )
            drawCircle(
                color = story.accentColor.copy(alpha = 0.7f),
                radius = topH * 0.26f,
                center = Offset(pad + innerW * (if (pageNumber % 2 == 0) 0.72f else 0.3f), pad + topH * 0.5f),
            )

            // Bottom-left panel
            val bottomTop = pad + topH + gutter
            drawRect(
                color = story.secondaryColor,
                topLeft = Offset(pad, bottomTop),
                size = Size(leftW, bottomH),
            )
            drawRect(
                color = ink,
                topLeft = Offset(pad, bottomTop),
                size = Size(leftW, bottomH),
                style = Stroke(width = 2f),
            )

            // Bottom-right panel
            drawRect(
                color = story.primaryColor.copy(alpha = 0.10f),
                topLeft = Offset(pad + leftW + gutter, bottomTop),
                size = Size(rightW, bottomH),
            )
            drawRect(
                color = ink,
                topLeft = Offset(pad + leftW + gutter, bottomTop),
                size = Size(rightW, bottomH),
                style = Stroke(width = 2f),
            )
        }
        Text(
            text = "p.$pageNumber",
            style = MaterialTheme.typography.labelMedium,
            color = Color(0xFF5A554E),
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = 4.dp),
        )
    }
}
