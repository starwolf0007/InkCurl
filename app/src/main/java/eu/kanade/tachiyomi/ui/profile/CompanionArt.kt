package eu.kanade.tachiyomi.ui.profile

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImagePainter
import coil3.compose.rememberAsyncImagePainter
import coil3.request.ImageRequest
import coil3.request.crossfade
import eu.kanade.tachiyomi.data.profile.ReaderPersona
import java.io.File
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Medallion palette derived strictly from contrasting MaterialTheme / archival paper
 * foreground-background pairs — preserves visibility across Mihon themes including
 * Monochrome light and dark (where `primary == onSurface`).
 */
@Immutable
private data class MedallionPalette(
    val accentLight: Color,
    val accentDeep: Color,
    val lineLight: Color,
    val disc: Color,
    val stageWarmBg: Color,
    val stageDeepBg: Color,
    val lockedDisc: Color,
    val lockedLine: Color,
)

@Composable
private fun rememberMedallionPalette(): MedallionPalette {
    val scheme = MaterialTheme.colorScheme
    return remember(scheme) {
        MedallionPalette(
            accentLight = scheme.primary,
            accentDeep = scheme.tertiary,
            lineLight = scheme.primary,
            disc = scheme.onPrimary,
            stageWarmBg = scheme.onPrimaryContainer,
            stageDeepBg = scheme.onPrimary,
            lockedDisc = scheme.surfaceContainer,
            lockedLine = scheme.outline,
        )
    }
}

/**
 * Displays either a private on-device custom picture (loaded asynchronously with bounded
 * dimensions via Coil) or the engraved theme-tokenized companion medallion whose linework
 * flourishes evolve across stages 1..6. Keeps the persona medallion visible while loading
 * or if decoding fails. Zero blur modifiers — safe on 6 GB TCL tablets.
 */
@Composable
internal fun CompanionMedallion(
    persona: ReaderPersona,
    stageNumber: Int,
    modifier: Modifier = Modifier,
    size: Dp = 64.dp,
    customAvatarPath: String? = null,
    locked: Boolean = false,
) {
    val palette = rememberMedallionPalette()
    val scheme = MaterialTheme.colorScheme
    val context = LocalContext.current
    val sizePx = with(LocalDensity.current) { size.toPx().roundToInt().coerceAtLeast(1) }
    val ringBrush = if (locked) {
        Brush.sweepGradient(listOf(scheme.outlineVariant, scheme.outline))
    } else {
        Brush.linearGradient(listOf(palette.accentLight, palette.accentDeep, palette.accentLight))
    }
    val hasCustomAvatar = !customAvatarPath.isNullOrBlank() && !locked
    val avatarRequest = remember(context, customAvatarPath, sizePx, hasCustomAvatar) {
        if (hasCustomAvatar) {
            ImageRequest.Builder(context)
                .data(File(customAvatarPath))
                .size(sizePx)
                .crossfade(false)
                .build()
        } else {
            null
        }
    }
    val avatarPainter = if (avatarRequest != null) {
        rememberAsyncImagePainter(model = avatarRequest)
    } else {
        null
    }
    val avatarState = avatarPainter?.let {
        val collected by it.state.collectAsState()
        collected
    }
    val showCustomAvatar = avatarPainter != null && avatarState is AsyncImagePainter.State.Success

    Box(
        modifier = modifier
            .size(size)
            .clip(CircleShape)
            .background(if (locked) palette.lockedDisc else palette.disc)
            .border(width = if (size >= 88.dp) 2.5.dp else 1.75.dp, brush = ringBrush, shape = CircleShape),
        contentAlignment = Alignment.Center,
    ) {
        if (showCustomAvatar) {
            Image(
                painter = avatarPainter,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize().clip(CircleShape),
            )
        } else {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val alpha = if (locked) 0.36f else 1f
                scale(this.size.width / 64f, this.size.height / 64f, pivot = Offset.Zero) {
                    drawStageBackdrop(palette, stageNumber, locked)
                    // Inner engraved ring
                    drawCircle(
                        color = (if (locked) palette.lockedLine else palette.accentDeep).copy(alpha = 0.7f),
                        radius = 27f,
                        center = Offset(32f, 32f),
                        style = Stroke(width = 1f),
                    )
                    when (persona) {
                        ReaderPersona.Fox -> drawEngravedFox(palette, stageNumber, alpha)
                        ReaderPersona.Ninja -> drawEngravedNinja(palette, stageNumber, alpha)
                        ReaderPersona.Wizard -> drawEngravedWizard(palette, stageNumber, alpha)
                        ReaderPersona.Lantern -> drawEngravedLantern(palette, stageNumber, alpha)
                    }
                }
            }
        }
    }
}

@Composable
internal fun MilestoneMedallion(
    unlocked: Boolean,
    progressFraction: Float,
    iconKind: String,
    modifier: Modifier = Modifier,
    size: Dp = 64.dp,
) {
    val palette = rememberMedallionPalette()
    val activeAccent = MaterialTheme.colorScheme.primary
    val trackColor = MaterialTheme.colorScheme.outlineVariant
    Canvas(modifier = modifier.size(size)) {
        val strokePx = 3.dp.toPx()
        val inset = strokePx / 2f
        val arcSize = Size(this.size.width - strokePx, this.size.height - strokePx)
        val center = Offset(this.size.width / 2f, this.size.height / 2f)
        val radius = this.size.minDimension / 2f - strokePx

        if (unlocked) {
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(palette.accentLight.copy(alpha = 0.92f), palette.accentDeep),
                    center = Offset(center.x - radius * 0.25f, center.y - radius * 0.25f),
                    radius = radius * 1.4f,
                ),
                radius = radius,
                center = center,
            )
            drawCircle(
                color = palette.disc.copy(alpha = 0.55f),
                radius = radius * 0.80f,
                center = center,
                style = Stroke(width = 1.5.dp.toPx()),
            )
        } else {
            drawCircle(color = palette.lockedDisc, radius = radius, center = center)
            drawArc(
                color = trackColor,
                startAngle = -90f,
                sweepAngle = 360f,
                useCenter = false,
                topLeft = Offset(inset, inset),
                size = arcSize,
                style = Stroke(width = strokePx, cap = StrokeCap.Round),
            )
            if (progressFraction > 0f) {
                drawArc(
                    color = activeAccent,
                    startAngle = -90f,
                    sweepAngle = 360f * progressFraction.coerceIn(0f, 1f),
                    useCenter = false,
                    topLeft = Offset(inset, inset),
                    size = arcSize,
                    style = Stroke(width = strokePx, cap = StrokeCap.Round),
                )
            }
        }

        val glyphColor = if (unlocked) palette.lineLight else palette.lockedLine.copy(alpha = 0.8f)
        scale(this.size.width / 64f, this.size.height / 64f, pivot = Offset.Zero) {
            when {
                iconKind.contains("streak") -> {
                    val flame = Path().apply {
                        moveTo(32f, 18f)
                        quadraticTo(42f, 29f, 38f, 40f)
                        quadraticTo(32f, 46f, 26f, 40f)
                        quadraticTo(22f, 31f, 32f, 18f)
                        close()
                    }
                    drawPath(flame, glyphColor, style = Stroke(2.4f, join = StrokeJoin.Round))
                }
                iconKind.contains("midnight") || iconKind.contains("evening") -> {
                    drawCircle(glyphColor, 9f, Offset(30f, 32f))
                    drawCircle(
                        if (unlocked) palette.accentLight else palette.lockedDisc,
                        8f,
                        Offset(35f, 28f),
                    )
                }
                iconKind.contains("curator") || iconKind.contains("series") -> {
                    drawRoundRect(
                        glyphColor,
                        topLeft = Offset(22f, 20f),
                        size = Size(20f, 24f),
                        cornerRadius = CornerRadius(3f, 3f),
                        style = Stroke(2.2f),
                    )
                    drawLine(glyphColor, Offset(28f, 20f), Offset(28f, 44f), 2f)
                }
                else -> {
                    // Open engraved book emblem
                    val book = Path().apply {
                        moveTo(19f, 24f)
                        quadraticTo(25f, 22f, 32f, 26f)
                        quadraticTo(39f, 22f, 45f, 24f)
                        lineTo(45f, 40f)
                        quadraticTo(39f, 38f, 32f, 42f)
                        quadraticTo(25f, 38f, 19f, 40f)
                        close()
                    }
                    drawPath(book, glyphColor, style = Stroke(2.2f, join = StrokeJoin.Round))
                    drawLine(glyphColor, Offset(32f, 26f), Offset(32f, 42f), 1.8f)
                }
            }
        }
    }
}

private fun DrawScope.drawStageBackdrop(palette: MedallionPalette, stage: Int, locked: Boolean) {
    val bg = when {
        locked -> palette.lockedDisc
        stage >= 5 -> palette.stageDeepBg
        stage >= 3 -> palette.stageWarmBg
        stage == 2 -> palette.stageWarmBg.copy(alpha = 0.88f)
        else -> palette.disc
    }
    drawCircle(bg, radius = 32f, center = Offset(32f, 32f))
    if (!locked && stage >= 3) {
        // Moonlit crescent halo
        drawCircle(palette.accentLight.copy(alpha = 0.22f), radius = 16f, center = Offset(32f, 24f))
        drawCircle(bg, radius = 13f, center = Offset(37f, 21f))
    }
    if (!locked && stage >= 5) {
        // Celestial constellation dots
        for (i in 0 until 8) {
            val angle = i * (Math.PI / 4.0)
            val px = 32f + (22f * cos(angle)).toFloat()
            val py = 32f + (22f * sin(angle)).toFloat()
            drawCircle(palette.accentLight.copy(alpha = 0.8f), radius = 1.1f, center = Offset(px, py))
        }
    }
}

private fun DrawScope.drawEngravedFox(palette: MedallionPalette, stage: Int, alpha: Float) {
    val gold = palette.accentLight.copy(alpha = alpha)
    val ivory = palette.lineLight.copy(alpha = alpha)
    val deep = palette.accentDeep.copy(alpha = alpha)

    // Unfurling tails (scales from 1 tail at stage 1 up to 7 ornate rays at stage 4+)
    val tailCount = when {
        stage >= 4 -> 5
        stage >= 2 -> 3
        else -> 1
    }
    for (i in 0 until tailCount) {
        val spread = (i - (tailCount - 1) / 2f) * 7f
        val tail = Path().apply {
            moveTo(32f, 48f)
            quadraticTo(32f + spread * 2.1f, 36f, 32f + spread * 2.6f, 22f + kotlin.math.abs(spread) * 0.4f)
        }
        drawPath(tail, if (i % 2 == 0) gold else ivory, style = Stroke(width = 2.6f, cap = StrokeCap.Round))
    }
    // Fox silhouette ears + mask
    val head = Path().apply {
        moveTo(22f, 24f)
        lineTo(25f, 15f)
        lineTo(30f, 22f)
        lineTo(34f, 22f)
        lineTo(39f, 15f)
        lineTo(42f, 24f)
        quadraticTo(42f, 34f, 32f, 39f)
        quadraticTo(22f, 34f, 22f, 24f)
        close()
    }
    drawPath(head, ivory)
    drawPath(head, deep, style = Stroke(width = 1.2f, join = StrokeJoin.Round))
    // Engraved forehead seal & eyes
    drawCircle(gold, radius = 1.6f, center = Offset(32f, 25f))
    drawLine(palette.disc, Offset(27f, 29f), Offset(30f, 30.5f), 1.5f, StrokeCap.Round)
    drawLine(palette.disc, Offset(37f, 29f), Offset(34f, 30.5f), 1.5f, StrokeCap.Round)
    drawCircle(palette.disc, radius = 1.4f, center = Offset(32f, 35f))
    // Body / shimenawa collar
    drawLine(gold, Offset(24f, 41f), Offset(40f, 41f), 2.2f, StrokeCap.Round)
    drawCircle(gold, radius = 2.4f, center = Offset(32f, 43.5f))
}

private fun DrawScope.drawEngravedNinja(palette: MedallionPalette, stage: Int, alpha: Float) {
    val gold = palette.accentLight.copy(alpha = alpha)
    val ivory = palette.lineLight.copy(alpha = alpha)
    val deep = palette.accentDeep.copy(alpha = alpha)

    // Crossed ink scrolls / katana hilt behind shoulders
    if (stage >= 2) {
        drawLine(gold, Offset(18f, 18f), Offset(46f, 46f), 1.8f, StrokeCap.Round)
    }
    // Hooded head & scarf
    drawCircle(ivory.copy(alpha = alpha * 0.22f), radius = 13f, center = Offset(32f, 26f))
    val hood = Path().apply {
        moveTo(19f, 32f)
        quadraticTo(19f, 14f, 32f, 14f)
        quadraticTo(45f, 14f, 45f, 32f)
        lineTo(42f, 42f)
        lineTo(22f, 42f)
        close()
    }
    drawPath(hood, palette.disc)
    drawPath(hood, gold, style = Stroke(width = 1.8f, join = StrokeJoin.Round))
    // Headband & eyes
    drawLine(gold, Offset(22f, 24f), Offset(42f, 24f), 2.2f, StrokeCap.Round)
    drawCircle(ivory, radius = 1.6f, center = Offset(28f, 29f))
    drawCircle(ivory, radius = 1.6f, center = Offset(36f, 29f))
    // Flowing scarf
    val scarf = Path().apply {
        moveTo(20f, 42f)
        quadraticTo(32f, 38f, 44f, 42f)
        quadraticTo(38f, 49f, 24f, 50f)
        close()
    }
    drawPath(scarf, deep)
    drawPath(scarf, gold, style = Stroke(width = 1.2f))
}

private fun DrawScope.drawEngravedWizard(palette: MedallionPalette, stage: Int, alpha: Float) {
    val gold = palette.accentLight.copy(alpha = alpha)
    val ivory = palette.lineLight.copy(alpha = alpha)
    val deep = palette.accentDeep.copy(alpha = alpha)

    // Hat brim & pointed crown
    val hat = Path().apply {
        moveTo(16f, 28f)
        quadraticTo(32f, 24f, 48f, 28f)
        quadraticTo(32f, 32f, 16f, 28f)
        close()
    }
    val cone = Path().apply {
        moveTo(22f, 27f)
        lineTo(32f, 10f)
        lineTo(42f, 27f)
        close()
    }
    drawPath(cone, palette.disc)
    drawPath(cone, gold, style = Stroke(width = 1.8f, join = StrokeJoin.Round))
    drawPath(hat, deep)
    drawPath(hat, gold, style = Stroke(width = 1.5f))
    // Star on hat
    drawCircle(ivory, radius = 1.8f, center = Offset(32f, 19f))
    // Glasses / eyes & flowing beard
    drawCircle(ivory, radius = 3.2f, center = Offset(27f, 34f), style = Stroke(1.3f))
    drawCircle(ivory, radius = 3.2f, center = Offset(37f, 34f), style = Stroke(1.3f))
    val beard = Path().apply {
        moveTo(22f, 37f)
        quadraticTo(32f, 56f, 42f, 37f)
        quadraticTo(32f, 41f, 22f, 37f)
        close()
    }
    drawPath(beard, ivory)
    if (stage >= 3) {
        drawLine(gold, Offset(46f, 16f), Offset(46f, 50f), 1.8f, StrokeCap.Round)
        drawCircle(gold, radius = 3f, center = Offset(46f, 15f))
    }
}

private fun DrawScope.drawEngravedLantern(palette: MedallionPalette, stage: Int, alpha: Float) {
    val gold = palette.accentLight.copy(alpha = alpha)
    val ivory = palette.lineLight.copy(alpha = alpha)
    val deep = palette.accentDeep.copy(alpha = alpha)

    if (stage >= 2) {
        drawCircle(gold.copy(alpha = alpha * 0.18f), radius = 20f, center = Offset(32f, 33f))
    }
    // Top hook & cap
    drawLine(gold, Offset(32f, 10f), Offset(32f, 18f), 2f, StrokeCap.Round)
    drawRoundRect(deep, topLeft = Offset(23f, 18f), size = Size(18f, 4f), cornerRadius = CornerRadius(2f, 2f))
    // Lantern body
    drawRoundRect(
        color = ivory.copy(alpha = alpha * 0.9f),
        topLeft = Offset(20f, 22f),
        size = Size(24f, 22f),
        cornerRadius = CornerRadius(8f, 8f),
    )
    drawRoundRect(
        color = gold,
        topLeft = Offset(20f, 22f),
        size = Size(24f, 22f),
        cornerRadius = CornerRadius(8f, 8f),
        style = Stroke(width = 2f),
    )
    // Rib lines
    drawLine(deep, Offset(28f, 22f), Offset(28f, 44f), 1.3f)
    drawLine(deep, Offset(36f, 22f), Offset(36f, 44f), 1.3f)
    // Flame core
    drawCircle(gold, radius = 4f, center = Offset(32f, 33f))
    // Base & tassel
    drawRoundRect(deep, topLeft = Offset(23f, 44f), size = Size(18f, 4f), cornerRadius = CornerRadius(2f, 2f))
    drawLine(gold, Offset(32f, 48f), Offset(32f, 54f), 2f, StrokeCap.Round)
}
