package eu.kanade.presentation.reader.ai

import android.graphics.Bitmap
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import eu.kanade.tachiyomi.ui.reader.ai.PageTextBoxProvider
import eu.kanade.tachiyomi.ui.reader.ai.SafeReaderPageDecoder
import eu.kanade.tachiyomi.ui.reader.model.ReaderPage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import mihon.icons.materialsymbols.MaterialSymbols
import mihon.icons.materialsymbols.rounded.KeyboardArrowLeft
import mihon.icons.materialsymbols.rounded.KeyboardArrowRight
import tachiyomi.domain.ai.vision.LocalPanelAndBubbleSegmenter
import tachiyomi.domain.ai.vision.ReadingOrderDirection
import tachiyomi.domain.ai.vision.RegionKind
import tachiyomi.domain.ai.vision.SegmentedRegion
import tachiyomi.domain.ai.vision.SmartRegionNavigator
import tachiyomi.domain.ai.vision.SwipeDirection
import tachiyomi.i18n.*
import tachiyomi.i18n.MR
import tachiyomi.presentation.core.i18n.stringResource

private enum class ZoomInspectMode { BUBBLES, PANELS }

private data class DecodedRegionCrop(
    val region: SegmentedRegion,
    val bitmap: Bitmap,
)

/**
 * Offline-safe panel & speech-bubble zoom inspector for a reader page.
 * Decodes via [SafeReaderPageDecoder.decodeBitmapUse] (15s timeout, bounded
 * `inSampleSize`, unconditional `finally` recycle) and recycles every preview
 * crop bitmap when the sheet closes. Zero proprietary SDKs, zero blur.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SmartBubbleZoomSheet(
    page: ReaderPage,
    readingDirection: ReadingOrderDirection,
    textBoxProvider: PageTextBoxProvider,
    onDismissRequest: () -> Unit,
    onTranslatePage: (() -> Unit)? = null,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var mode by remember(page) { mutableStateOf(ZoomInspectMode.BUBBLES) }
    var isLoading by remember(page, mode) { mutableStateOf(true) }
    var errorMessage by remember(page, mode) { mutableStateOf<String?>(null) }
    var crops by remember(page, mode) { mutableStateOf<List<DecodedRegionCrop>>(emptyList()) }
    var activeIndex by remember(page, mode) { mutableIntStateOf(0) }

    // Ensure every cropped Bitmap held for preview is recycled on replacement or sheet exit.
    DisposableEffect(crops) {
        val current = crops
        onDispose {
            current.forEach { item ->
                if (!item.bitmap.isRecycled) {
                    item.bitmap.recycle()
                }
            }
        }
    }

    val errorFallbackText = stringResource(MR.strings.ai_panel_zoom_error)

    LaunchedEffect(page, mode, readingDirection) {
        isLoading = true
        errorMessage = null
        activeIndex = 0
        try {
            val loaded = SafeReaderPageDecoder.decodeBitmapUse(page) { source ->
                withContext(Dispatchers.Default) {
                    val w = source.width
                    val h = source.height
                    val pixels = IntArray(w * h)
                    source.getPixels(pixels, 0, w, 0, 0, w, h)

                    val detected = when (mode) {
                        ZoomInspectMode.PANELS -> LocalPanelAndBubbleSegmenter.segmentPanels(
                            pixels = pixels,
                            width = w,
                            height = h,
                            direction = readingDirection,
                        )
                        ZoomInspectMode.BUBBLES -> {
                            val localBubbles = LocalPanelAndBubbleSegmenter.detectSpeechBubbles(
                                pixels = pixels,
                                width = w,
                                height = h,
                                direction = readingDirection,
                            )
                            val ocrBoxes = if (textBoxProvider.isOnDeviceOcrAvailable) {
                                textBoxProvider.detectTextBoxes(source)
                            } else {
                                emptyList()
                            }
                            SmartRegionNavigator.sortByReadingOrder(
                                regions = (localBubbles + ocrBoxes).take(MAX_PREVIEW_CROPS),
                                direction = readingDirection,
                            )
                        }
                    }

                    val capped = detected.take(MAX_PREVIEW_CROPS)
                    capped.mapNotNull { region ->
                        val margin = if (region.kind == RegionKind.PANEL) 0.03f else 0.14f
                        SafeReaderPageDecoder.cropRegionBitmap(source, region.bounds, marginFraction = margin)
                            ?.let { bmp -> DecodedRegionCrop(region = region, bitmap = bmp) }
                    }
                }
            }
            crops = loaded
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Exception) {
            crops = emptyList()
            errorMessage = e.message?.take(200) ?: errorFallbackText
        } finally {
            isLoading = false
        }
    }

    ModalBottomSheet(
        onDismissRequest = onDismissRequest,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        contentColor = MaterialTheme.colorScheme.onSurface,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 20.dp)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = stringResource(MR.strings.ai_panel_zoom_title),
                    style = MaterialTheme.typography.titleLarge,
                )
                if (crops.isNotEmpty()) {
                    Text(
                        text = stringResource(MR.strings.ai_panel_zoom_counter, activeIndex + 1, crops.size),
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(
                    selected = mode == ZoomInspectMode.BUBBLES,
                    onClick = { mode = ZoomInspectMode.BUBBLES },
                    label = { Text(stringResource(MR.strings.ai_panel_zoom_mode_bubbles)) },
                )
                FilterChip(
                    selected = mode == ZoomInspectMode.PANELS,
                    onClick = { mode = ZoomInspectMode.PANELS },
                    label = { Text(stringResource(MR.strings.ai_panel_zoom_mode_panels)) },
                )
            }

            val active = crops.getOrNull(activeIndex)
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 180.dp, max = 360.dp)
                    .pointerInput(crops, activeIndex, readingDirection) {
                        var totalDrag = 0f
                        detectHorizontalDragGestures(
                            onDragStart = { totalDrag = 0f },
                            onHorizontalDrag = { _, dragAmount -> totalDrag += dragAmount },
                            onDragEnd = {
                                if (crops.isEmpty()) return@detectHorizontalDragGestures
                                if (totalDrag < -48f) {
                                    activeIndex = SmartRegionNavigator.findNextBySwipe(
                                        regions = crops.map { it.region },
                                        activeIndex = activeIndex,
                                        swipe = SwipeDirection.LEFT,
                                        direction = readingDirection,
                                    )
                                } else if (totalDrag > 48f) {
                                    activeIndex = SmartRegionNavigator.findNextBySwipe(
                                        regions = crops.map { it.region },
                                        activeIndex = activeIndex,
                                        swipe = SwipeDirection.RIGHT,
                                        direction = readingDirection,
                                    )
                                }
                            },
                        )
                    },
                shape = RoundedCornerShape(16.dp),
                color = MaterialTheme.colorScheme.surfaceContainerLowest,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(12.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    when {
                        isLoading -> Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                            Text(
                                text = stringResource(MR.strings.ai_panel_zoom_loading),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        errorMessage != null -> Text(
                            text = errorMessage!!,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.error,
                        )
                        active == null || active.bitmap.isRecycled -> Text(
                            text = stringResource(MR.strings.ai_panel_zoom_empty),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        else -> Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            val aspect = (active.bitmap.width.toFloat() / active.bitmap.height.coerceAtLeast(1))
                                .coerceIn(0.45f, 3.2f)
                            Image(
                                bitmap = active.bitmap.asImageBitmap(),
                                contentDescription = active.region.extractedText.ifBlank {
                                    stringResource(MR.strings.ai_panel_zoom_title)
                                },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(max = 280.dp)
                                    .aspectRatio(aspect, matchHeightConstraintsFirst = true)
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(MaterialTheme.colorScheme.surface),
                                contentScale = ContentScale.Fit,
                                filterQuality = FilterQuality.High,
                            )
                            if (active.region.extractedText.isNotBlank()) {
                                Text(
                                    text = active.region.extractedText,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    maxLines = 3,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                }
            }

            if (crops.size > 1) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    IconButton(
                        onClick = {
                            activeIndex = (activeIndex - 1).coerceAtLeast(0)
                        },
                        enabled = activeIndex > 0,
                    ) {
                        Icon(
                            imageVector = MaterialSymbols.Rounded.KeyboardArrowLeft,
                            contentDescription = stringResource(MR.strings.ai_panel_zoom_prev),
                        )
                    }
                    OutlinedButton(onClick = onDismissRequest) {
                        Text(stringResource(MR.strings.action_close))
                    }
                    IconButton(
                        onClick = {
                            activeIndex = (activeIndex + 1).coerceAtMost(crops.lastIndex)
                        },
                        enabled = activeIndex < crops.lastIndex,
                    ) {
                        Icon(
                            imageVector = MaterialSymbols.Rounded.KeyboardArrowRight,
                            contentDescription = stringResource(MR.strings.ai_panel_zoom_next),
                        )
                    }
                }
            }

            if (onTranslatePage != null) {
                Button(
                    onClick = onTranslatePage,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(stringResource(MR.strings.ai_panel_zoom_translate_shortcut))
                }
            }
        }
    }
}

private const val MAX_PREVIEW_CROPS = 24
