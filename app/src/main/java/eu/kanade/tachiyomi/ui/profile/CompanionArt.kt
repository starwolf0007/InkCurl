package eu.kanade.tachiyomi.ui.profile

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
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
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
import eu.kanade.tachiyomi.data.profile.ReaderPersona
import java.io.File
import kotlin.math.cos
import kotlin.math.sin

/**
 * Engraved ink-and-gold medallion palette — strictly scoped to companion artwork
 * and circular milestone medallions per the InkCurl design system.
 */
private object MedallionInk {
    val GoldLight = Color(0xFFD4AF5A)
    val GoldDeep = Color(0xFF8E6F2E)
    val IvoryLine = Color(0xFFF2EFE9)
    val ObsidianDisc = Color(0xFF141216)
    val EmberGlow = Color(0xFF2D1712)
    val MoonAura = Color(0xFF22202A)
}

/**
 * Displays either a private on-device custom picture or the engraved ink-and-gold
 * companion medallion whose linework flourishes evolve across stages 1..6.
 * Zero blur modifiers — safe on 6 GB TCL tablets.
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
    val customBitmap = remember(customAvatarPath) {
        customAvatarPath?.takeIf { File(it).isFile }?.let { path ->
            runCatching { BitmapFactory.decodeFile(path)?.asImageBitmap() }.getOrNull()
        }
    }
    val ringBrush = if (locked) {
        Brush.sweepGradient(listOf(MaterialTheme.colorScheme.outlineVariant, MaterialTheme.colorScheme.outline))
    } else {
        Brush.linearGradient(listOf(MedallionInk.GoldLight, MedallionInk.GoldDeep, MedallionInk.GoldLight))
    }

    Box(
        modifier = modifier
            .size(size)
            .clip(CircleShape)
            .background(if (locked) MaterialTheme.colorScheme.surfaceContainer else MedallionInk.ObsidianDisc)
            .border(width = if (size >= 88.dp) 2.5.dp else 1.75.dp, brush = ringBrush, shape = CircleShape),
        contentAlignment = Alignment.Center,
    ) {
        if (customBitmap != null && !locked) {
            Image(
                bitmap = customBitmap,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize().clip(CircleShape),
            )
        } else {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val alpha = if (locked) 0.36f else 1f
                scale(this.size.width / 64f, this.size.height / 64f, pivot = Offset.Zero) {
                    drawStageBackdrop(stageNumber, locked)
                    // Inner engraved ring
                    drawCircle(
                        color = (if (locked) Color.Gray else MedallionInk.GoldDeep).copy(alpha = 0.7f),
                        radius = 27f,
                        center = Offset(32f, 32f),
                        style = Stroke(width = 1f),
                    )
                    when (persona) {
                        ReaderPersona.Fox -> drawEngravedFox(stageNumber, alpha)
                        ReaderPersona.Ninja -> drawEngravedNinja(stageNumber, alpha)
                        ReaderPersona.Wizard -> drawEngravedWizard(stageNumber, alpha)
                        ReaderPersona.Lantern -> drawEngravedLantern(stageNumber, alpha)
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
                    colors = listOf(MedallionInk.GoldLight.copy(alpha = 0.92f), MedallionInk.GoldDeep),
                    center = Offset(center.x - radius * 0.25f, center.y - radius * 0.25f),
                    radius = radius * 1.4f,
                ),
                radius = radius,
                center = center,
            )
            drawCircle(
                color = MedallionInk.ObsidianDisc.copy(alpha = 0.55f),
                radius = radius * 0.80f,
                center = center,
                style = Stroke(width = 1.5.dp.toPx()),
            )
        } else {
            drawCircle(color = MedallionInk.ObsidianDisc.copy(alpha = 0.45f), radius = radius, center = center)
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

        val glyphColor = if (unlocked) MedallionInk.ObsidianDisc else Color.Gray.copy(alpha = 0.7f)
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
                        if (unlocked) MedallionInk.GoldLight else MedallionInk.ObsidianDisc,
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

private fun DrawScope.drawStageBackdrop(stage: Int, locked: Boolean) {
    val bg = when {
        locked -> Color(0xFF1A191D)
        stage >= 5 -> Color(0xFF1A1610)
        stage >= 3 -> MedallionInk.MoonAura
        stage == 2 -> MedallionInk.EmberGlow
        else -> MedallionInk.ObsidianDisc
    }
    drawCircle(bg, radius = 32f, center = Offset(32f, 32f))
    if (!locked && stage >= 3) {
        // Moonlit crescent halo
        drawCircle(MedallionInk.GoldLight.copy(alpha = 0.22f), radius = 16f, center = Offset(32f, 24f))
        drawCircle(bg, radius = 13f, center = Offset(37f, 21f))
    }
    if (!locked && stage >= 5) {
        // Celestial constellation dots
        for (i in 0 until 8) {
            val angle = i * (Math.PI / 4.0)
            val px = 32f + (22f * cos(angle)).toFloat()
            val py = 32f + (22f * sin(angle)).toFloat()
            drawCircle(MedallionInk.GoldLight.copy(alpha = 0.8f), radius = 1.1f, center = Offset(px, py))
        }
    }
}

private fun DrawScope.drawEngravedFox(stage: Int, alpha: Float) {
    val gold = MedallionInk.GoldLight.copy(alpha = alpha)
    val ivory = MedallionInk.IvoryLine.copy(alpha = alpha)
    val deep = MedallionInk.GoldDeep.copy(alpha = alpha)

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
    drawLine(MedallionInk.ObsidianDisc, Offset(27f, 29f), Offset(30f, 30.5f), 1.5f, StrokeCap.Round)
    drawLine(MedallionInk.ObsidianDisc, Offset(37f, 29f), Offset(34f, 30.5f), 1.5f, StrokeCap.Round)
    drawCircle(MedallionInk.ObsidianDisc, radius = 1.4f, center = Offset(32f, 35f))
    // Body / shimenawa collar
    drawLine(gold, Offset(24f, 41f), Offset(40f, 41f), 2.2f, StrokeCap.Round)
    drawCircle(gold, radius = 2.4f, center = Offset(32f, 43.5f))
}

private fun DrawScope.drawEngravedNinja(stage: Int, alpha: Float) {
    val gold = MedallionInk.GoldLight.copy(alpha = alpha)
    val ivory = MedallionInk.IvoryLine.copy(alpha = alpha)
    val deep = MedallionInk.GoldDeep.copy(alpha = alpha)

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
    drawPath(hood, MedallionInk.ObsidianDisc)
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

private fun DrawScope.drawEngravedWizard(stage: Int, alpha: Float) {
    val gold = MedallionInk.GoldLight.copy(alpha = alpha)
    val ivory = MedallionInk.IvoryLine.copy(alpha = alpha)
    val deep = MedallionInk.GoldDeep.copy(alpha = alpha)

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
    drawPath(cone, MedallionInk.ObsidianDisc)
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

private fun DrawScope.drawEngravedLantern(stage: Int, alpha: Float) {
    val gold = MedallionInk.GoldLight.copy(alpha = alpha)
    val ivory = MedallionInk.IvoryLine.copy(alpha = alpha)
    val deep = MedallionInk.GoldDeep.copy(alpha = alpha)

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
