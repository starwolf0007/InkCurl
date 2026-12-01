package eu.kanade.presentation.theme

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * InkCurl matte-editorial design tokens tuned for extended reading comfort across
 * matte paper-like tablets (TCL NXTPAPER) and OLED foldables (Motorola Razr Fold)
 * in Light, Dark, and AMOLED themes.
 *
 * Restraint is intentional: tonal paper stepping and crisp hairlines replace heavy
 * drop shadows, busy gradients, and glare-prone fake glass on redesigned reading surfaces.
 */
@Immutable
data class InkCurlPalette(
    val isLightPaper: Boolean,
    val isAmoled: Boolean,
    val canvas: Color,
    val cardSurface: Color,
    val elevatedSurface: Color,
    val recessedSurface: Color,
    val hairline: Color,
    val coverBorder: Color,
    val inkPrimary: Color,
    val inkSecondary: Color,
    val inkMuted: Color,
    val progressTrack: Color,
    val progressFill: Color,
    val skeletonFill: Color,
    val accentSoftContainer: Color,
    val accentSoftContent: Color,
)

object InkCurlSpacing {
    val Xs: Dp = 4.dp
    val Sm: Dp = 8.dp
    val Md: Dp = 12.dp
    val Lg: Dp = 16.dp
    val Xl: Dp = 24.dp
}

object InkCurlRadius {
    val Cover: Shape = RoundedCornerShape(8.dp)
    val Chip: Shape = RoundedCornerShape(10.dp)
    val Card: Shape = RoundedCornerShape(16.dp)
    val SearchField: Shape = RoundedCornerShape(14.dp)
    val Pill: Shape = RoundedCornerShape(50)
}

object InkCurlTypography {
    val sectionTitle: TextStyle
        @Composable
        @ReadOnlyComposable
        get() = MaterialTheme.typography.titleMedium.copy(
            fontSize = 18.sp,
            lineHeight = 24.sp,
            fontWeight = FontWeight.SemiBold,
            letterSpacing = (-0.15).sp,
        )

    val spotlightTitle: TextStyle
        @Composable
        @ReadOnlyComposable
        get() = MaterialTheme.typography.titleLarge.copy(
            fontSize = 20.sp,
            lineHeight = 26.sp,
            fontWeight = FontWeight.SemiBold,
            letterSpacing = (-0.2).sp,
        )

    val cardTitle: TextStyle
        @Composable
        @ReadOnlyComposable
        get() = MaterialTheme.typography.titleSmall.copy(
            fontSize = 14.sp,
            lineHeight = 19.sp,
            fontWeight = FontWeight.Medium,
        )

    val cardMeta: TextStyle
        @Composable
        @ReadOnlyComposable
        get() = MaterialTheme.typography.labelMedium.copy(
            fontSize = 12.sp,
            lineHeight = 16.sp,
            fontWeight = FontWeight.Normal,
        )

    val eyebrow: TextStyle
        @Composable
        @ReadOnlyComposable
        get() = MaterialTheme.typography.labelMedium.copy(
            fontSize = 11.sp,
            lineHeight = 14.sp,
            fontWeight = FontWeight.SemiBold,
            letterSpacing = 0.6.sp,
        )
}

val MaterialTheme.inkCurl: InkCurlPalette
    @Composable
    @ReadOnlyComposable
    get() {
        val scheme = colorScheme
        val isLightPaper = scheme.background.luminance() > 0.6f
        val isAmoled = !isLightPaper && scheme.background == Color.Black
        return if (isLightPaper) {
            InkCurlPalette(
                isLightPaper = true,
                isAmoled = false,
                canvas = Color(0xFFFBF7F2),
                cardSurface = Color(0xFFF4EFE7),
                elevatedSurface = Color(0xFFFFFCF8),
                recessedSurface = Color(0xFFEDE6DC),
                hairline = scheme.onSurface.copy(alpha = 0.11f),
                coverBorder = scheme.onSurface.copy(alpha = 0.13f),
                inkPrimary = scheme.onSurface,
                inkSecondary = scheme.onSurfaceVariant,
                inkMuted = scheme.onSurfaceVariant.copy(alpha = 0.76f),
                progressTrack = scheme.onSurface.copy(alpha = 0.12f),
                progressFill = scheme.primary,
                skeletonFill = scheme.onSurface.copy(alpha = 0.08f),
                accentSoftContainer = scheme.primaryContainer.copy(alpha = 0.72f),
                accentSoftContent = scheme.onPrimaryContainer,
            )
        } else {
            InkCurlPalette(
                isLightPaper = false,
                isAmoled = isAmoled,
                canvas = scheme.background,
                cardSurface = if (isAmoled) Color(0xFF111214) else scheme.surfaceContainerLow,
                elevatedSurface = if (isAmoled) Color(0xFF17191C) else scheme.surfaceContainer,
                recessedSurface = if (isAmoled) Color(0xFF1C1E22) else scheme.surfaceContainerHigh,
                hairline = scheme.onSurface.copy(alpha = if (isAmoled) 0.16f else 0.13f),
                coverBorder = scheme.onSurface.copy(alpha = 0.16f),
                inkPrimary = scheme.onSurface,
                inkSecondary = scheme.onSurfaceVariant,
                inkMuted = scheme.onSurfaceVariant.copy(alpha = 0.78f),
                progressTrack = scheme.onSurface.copy(alpha = 0.16f),
                progressFill = scheme.primary,
                skeletonFill = scheme.onSurface.copy(alpha = 0.10f),
                accentSoftContainer = scheme.primaryContainer.copy(alpha = 0.55f),
                accentSoftContent = scheme.onPrimaryContainer,
            )
        }
    }

/**
 * InkCurl visual tokens shared by the five main screens (Library, Get New Stories,
 * History, Updates, More): a warm paper background on light themes. Dark themes keep
 * their own background — paper is a light-theme warmth, not a forced colour.
 */
val MaterialTheme.paperBackground: Color
    @Composable
    get() = inkCurl.canvas

/**
 * Legacy floating chrome modifier retained for untouched screens that import it.
 */
@Composable
fun Modifier.glassChrome(shape: Shape): Modifier {
    val surface = MaterialTheme.colorScheme.surface
    val edge = if (MaterialTheme.colorScheme.surface.luminance() > 0.6f) {
        Color.White.copy(alpha = 0.65f)
    } else {
        MaterialTheme.colorScheme.onSurface.copy(alpha = 0.18f)
    }
    return this
        .shadow(elevation = 8.dp, shape = shape)
        .clip(shape)
        .background(
            brush = Brush.verticalGradient(
                colors = listOf(
                    surface.copy(alpha = 0.86f),
                    surface.copy(alpha = 0.72f),
                ),
            ),
            shape = shape,
        )
        .border(width = 1.dp, color = edge, shape = shape)
}

/**
 * Matte paper-toned card surface with a calm 1dp hairline — readable under matte
 * NXTPAPER lighting and glare-free on OLED foldables.
 */
@Composable
fun Modifier.matteCard(
    shape: Shape = InkCurlRadius.Card,
    elevated: Boolean = false,
): Modifier {
    val palette = MaterialTheme.inkCurl
    val fill = if (elevated) palette.elevatedSurface else palette.cardSurface
    return this
        .clip(shape)
        .background(fill, shape)
        .border(width = 1.dp, color = palette.hairline, shape = shape)
}

/**
 * Subtle hairline frame around cover art so light-toned manga/comic covers retain crisp
 * edges on warm paper and dark covers don't dissolve into charcoal backgrounds.
 */
@Composable
fun Modifier.coverHairline(shape: Shape = InkCurlRadius.Cover): Modifier {
    return this.border(
        width = 0.75.dp,
        color = MaterialTheme.inkCurl.coverBorder,
        shape = shape,
    )
}

/** Chips with an ink-filled selected state (high-contrast ink fill, crisp inverted text). */
@Composable
fun inkSelectedChipColors() = FilterChipDefaults.filterChipColors(
    containerColor = MaterialTheme.inkCurl.cardSurface,
    labelColor = MaterialTheme.inkCurl.inkPrimary,
    iconColor = MaterialTheme.inkCurl.inkSecondary,
    selectedContainerColor = MaterialTheme.colorScheme.onSurface,
    selectedLabelColor = MaterialTheme.colorScheme.surface,
    selectedLeadingIconColor = MaterialTheme.colorScheme.surface,
    selectedTrailingIconColor = MaterialTheme.colorScheme.surface,
)

@Composable
fun inkChipBorder(selected: Boolean): BorderStroke {
    return FilterChipDefaults.filterChipBorder(
        enabled = true,
        selected = selected,
        borderColor = MaterialTheme.inkCurl.hairline,
        selectedBorderColor = Color.Transparent,
        borderWidth = 1.dp,
    )
}

@Composable
fun InkCurlFilterChip(
    selected: Boolean,
    onClick: () -> Unit,
    label: String,
    modifier: Modifier = Modifier,
    count: Int? = null,
    leadingIcon: (@Composable () -> Unit)? = null,
) {
    FilterChip(
        selected = selected,
        onClick = onClick,
        modifier = modifier,
        shape = InkCurlRadius.Chip,
        colors = inkSelectedChipColors(),
        border = inkChipBorder(selected),
        leadingIcon = leadingIcon,
        label = {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp),
            ) {
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelLarge.copy(
                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                    ),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (count != null && count > 0) {
                    Text(
                        text = count.toString(),
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontWeight = FontWeight.Medium,
                        ),
                        color = if (selected) {
                            MaterialTheme.colorScheme.surface.copy(alpha = 0.78f)
                        } else {
                            MaterialTheme.inkCurl.inkMuted
                        },
                        maxLines = 1,
                    )
                }
            }
        },
    )
}

@Composable
fun InkCurlSectionHeader(
    title: String,
    modifier: Modifier = Modifier,
    count: Int? = null,
    subtitle: String? = null,
    trailing: (@Composable () -> Unit)? = null,
) {
    Row(
        modifier = modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = title,
                    style = InkCurlTypography.sectionTitle,
                    color = MaterialTheme.inkCurl.inkPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (count != null) {
                    Surface(
                        shape = InkCurlRadius.Pill,
                        color = MaterialTheme.inkCurl.recessedSurface,
                    ) {
                        Text(
                            text = count.toString(),
                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                            color = MaterialTheme.inkCurl.inkSecondary,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                        )
                    }
                }
            }
            if (!subtitle.isNullOrBlank()) {
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.inkCurl.inkSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        if (trailing != null) {
            Spacer(modifier = Modifier.width(8.dp))
            trailing()
        }
    }
}

@Composable
fun InkCurlProgressBar(
    progress: Float,
    modifier: Modifier = Modifier,
    height: Dp = 3.dp,
) {
    val clamped = progress.coerceIn(0f, 1f)
    val palette = MaterialTheme.inkCurl
    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(height)
            .clip(CircleShape)
            .background(palette.progressTrack),
    ) {
        if (clamped > 0f) {
            Box(
                modifier = Modifier
                    .fillMaxWidth(clamped)
                    .height(height)
                    .clip(CircleShape)
                    .background(palette.progressFill),
            )
        }
    }
}

@Composable
fun InkCurlSkeletonBlock(
    modifier: Modifier = Modifier,
    shape: Shape = InkCurlRadius.Cover,
) {
    Box(
        modifier = modifier
            .clip(shape)
            .background(MaterialTheme.inkCurl.skeletonFill),
    )
}

@Composable
fun InkCurlEmptyPanel(
    title: String,
    detail: String? = null,
    modifier: Modifier = Modifier,
    icon: (@Composable () -> Unit)? = null,
    action: (@Composable () -> Unit)? = null,
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .matteCard(shape = InkCurlRadius.Card)
            .padding(horizontal = 20.dp, vertical = 24.dp),
        horizontalAlignment = Alignment.Start,
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        if (icon != null) {
            Box(modifier = Modifier.size(28.dp), contentAlignment = Alignment.Center) {
                icon()
            }
        }
        Text(
            text = title,
            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
            color = MaterialTheme.inkCurl.inkPrimary,
        )
        if (!detail.isNullOrBlank()) {
            Text(
                text = detail,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.inkCurl.inkSecondary,
            )
        }
        if (action != null) {
            Spacer(modifier = Modifier.height(4.dp))
            action()
        }
    }
}
