package app.inkcurl.designlab.theme

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

enum class LabThemeMode(val label: String, val subtitle: String) {
    ArchivalLight("Archival Paper", "Warm rag paper light theme"),
    MatteDark("Matte Obsidian", "Low-glare charcoal dark theme"),
    NxtpaperHighContrast("NXTPAPER Paper", "AAA high-contrast matte e-paper"),
}

@Immutable
data class InkCurlLabPalette(
    val mode: LabThemeMode,
    val canvas: Color,
    val recessedSurface: Color,
    val cardSurface: Color,
    val elevatedSurface: Color,
    val inkPrimary: Color,
    val inkSecondary: Color,
    val inkMuted: Color,
    val accent: Color,
    val onAccent: Color,
    val accentSoft: Color,
    val hairline: Color,
    val coverFrame: Color,
    val progressTrack: Color,
    val progressFill: Color,
    val positive: Color,
    val warning: Color,
    val isDark: Boolean,
)

val ArchivalLightPalette = InkCurlLabPalette(
    mode = LabThemeMode.ArchivalLight,
    canvas = Color(0xFFF7F4EE),
    recessedSurface = Color(0xFFEFEAE0),
    cardSurface = Color(0xFFFFFDFA),
    elevatedSurface = Color(0xFFF3EFE6),
    inkPrimary = Color(0xFF1C1A17),
    inkSecondary = Color(0xFF57524A),
    inkMuted = Color(0xFF7D776E),
    accent = Color(0xFF8C3B2B),
    onAccent = Color(0xFFFFFBF7),
    accentSoft = Color(0xFFF3E4DF),
    hairline = Color(0xFFDDD6C9),
    coverFrame = Color(0xFFD2C9B8),
    progressTrack = Color(0xFFE5DFD3),
    progressFill = Color(0xFF8C3B2B),
    positive = Color(0xFF2D6A4F),
    warning = Color(0xFFA65C1B),
    isDark = false,
)

val MatteDarkPalette = InkCurlLabPalette(
    mode = LabThemeMode.MatteDark,
    canvas = Color(0xFF111214),
    recessedSurface = Color(0xFF181A1E),
    cardSurface = Color(0xFF1E2025),
    elevatedSurface = Color(0xFF16181C),
    inkPrimary = Color(0xFFEDE9E1),
    inkSecondary = Color(0xFFA6A198),
    inkMuted = Color(0xFF7A766E),
    accent = Color(0xFFD97D67),
    onAccent = Color(0xFF18110F),
    accentSoft = Color(0xFF32231F),
    hairline = Color(0xFF2B2E35),
    coverFrame = Color(0xFF373B44),
    progressTrack = Color(0xFF2D3038),
    progressFill = Color(0xFFD97D67),
    positive = Color(0xFF6BBF96),
    warning = Color(0xFFE3A15D),
    isDark = true,
)

val NxtpaperPalette = InkCurlLabPalette(
    mode = LabThemeMode.NxtpaperHighContrast,
    canvas = Color(0xFFFBF9F4),
    recessedSurface = Color(0xFFF0ECE3),
    cardSurface = Color(0xFFFFFFFF),
    elevatedSurface = Color(0xFFF5F2EA),
    inkPrimary = Color(0xFF111110),
    inkSecondary = Color(0xFF3D3A35),
    inkMuted = Color(0xFF5D5952),
    accent = Color(0xFF1D4D5E),
    onAccent = Color(0xFFFFFFFF),
    accentSoft = Color(0xFFE2EDF1),
    hairline = Color(0xFFC8C1B4),
    coverFrame = Color(0xFFB7AFA0),
    progressTrack = Color(0xFFDCD6C9),
    progressFill = Color(0xFF1D4D5E),
    positive = Color(0xFF1C5E42),
    warning = Color(0xFF8C4A0E),
    isDark = false,
)

object InkCurlSpacing {
    val xs = 4.dp
    val sm = 8.dp
    val md = 12.dp
    val lg = 16.dp
    val xl = 24.dp
    val xxl = 32.dp
    val minTouchTarget = 48.dp
}

object InkCurlRadius {
    val cover = 8.dp
    val card = 14.dp
    val chip = 10.dp
    val field = 12.dp
    val pill = 999.dp
}

val LocalInkCurlPalette = staticCompositionLocalOf { ArchivalLightPalette }

val MaterialTheme.inkCurl: InkCurlLabPalette
    @Composable get() = LocalInkCurlPalette.current

private val EditorialTypography = Typography(
    headlineMedium = TextStyle(
        fontFamily = FontFamily.Serif,
        fontWeight = FontWeight.SemiBold,
        fontSize = 24.sp,
        lineHeight = 30.sp,
        letterSpacing = (-0.3).sp,
    ),
    titleLarge = TextStyle(
        fontFamily = FontFamily.Serif,
        fontWeight = FontWeight.SemiBold,
        fontSize = 20.sp,
        lineHeight = 26.sp,
        letterSpacing = (-0.2).sp,
    ),
    titleMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.SemiBold,
        fontSize = 15.sp,
        lineHeight = 20.sp,
    ),
    titleSmall = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Medium,
        fontSize = 13.sp,
        lineHeight = 18.sp,
    ),
    bodyMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Normal,
        fontSize = 14.sp,
        lineHeight = 20.sp,
    ),
    bodySmall = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Normal,
        fontSize = 12.sp,
        lineHeight = 17.sp,
    ),
    labelLarge = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Medium,
        fontSize = 13.sp,
        lineHeight = 18.sp,
    ),
    labelMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Medium,
        fontSize = 11.sp,
        lineHeight = 15.sp,
        letterSpacing = 0.3.sp,
    ),
)

@Composable
fun InkCurlDesignLabTheme(
    themeMode: LabThemeMode,
    content: @Composable () -> Unit,
) {
    val palette = when (themeMode) {
        LabThemeMode.ArchivalLight -> ArchivalLightPalette
        LabThemeMode.MatteDark -> MatteDarkPalette
        LabThemeMode.NxtpaperHighContrast -> NxtpaperPalette
    }
    val colorScheme = if (palette.isDark) {
        darkColorScheme(
            primary = palette.accent,
            onPrimary = palette.onAccent,
            primaryContainer = palette.accentSoft,
            onPrimaryContainer = palette.inkPrimary,
            background = palette.canvas,
            onBackground = palette.inkPrimary,
            surface = palette.cardSurface,
            onSurface = palette.inkPrimary,
            surfaceVariant = palette.recessedSurface,
            onSurfaceVariant = palette.inkSecondary,
            outline = palette.hairline,
        )
    } else {
        lightColorScheme(
            primary = palette.accent,
            onPrimary = palette.onAccent,
            primaryContainer = palette.accentSoft,
            onPrimaryContainer = palette.inkPrimary,
            background = palette.canvas,
            onBackground = palette.inkPrimary,
            surface = palette.cardSurface,
            onSurface = palette.inkPrimary,
            surfaceVariant = palette.recessedSurface,
            onSurfaceVariant = palette.inkSecondary,
            outline = palette.hairline,
        )
    }

    CompositionLocalProvider(LocalInkCurlPalette provides palette) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = EditorialTypography,
            content = content,
        )
    }
}

@Composable
fun Modifier.matteCard(
    radius: Dp = InkCurlRadius.card,
    emphasized: Boolean = false,
): Modifier {
    val palette = MaterialTheme.inkCurl
    val borderWidth = if (palette.mode == LabThemeMode.NxtpaperHighContrast) 1.dp else 0.75.dp
    val shape = RoundedCornerShape(radius)
    return this
        .clip(shape)
        .background(if (emphasized) palette.accentSoft else palette.cardSurface)
        .border(
            width = borderWidth,
            color = if (emphasized) palette.accent.copy(alpha = 0.5f) else palette.hairline,
            shape = shape,
        )
}

@Composable
fun InkCurlFilterChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    count: Int? = null,
) {
    val palette = MaterialTheme.inkCurl
    val shape = RoundedCornerShape(InkCurlRadius.chip)
    val bg = if (selected) palette.accent else palette.recessedSurface
    val fg = if (selected) palette.onAccent else palette.inkPrimary
    val border = if (selected) palette.accent else palette.hairline

    Surface(
        modifier = modifier
            .defaultMinSize(minHeight = 40.dp)
            .clip(shape)
            .clickable(role = Role.Tab, onClick = onClick),
        shape = shape,
        color = bg,
        border = BorderStroke(if (palette.mode == LabThemeMode.NxtpaperHighContrast) 1.dp else 0.75.dp, border),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelLarge,
                color = fg,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (count != null) {
                Text(
                    text = count.toString(),
                    style = MaterialTheme.typography.labelMedium,
                    color = fg.copy(alpha = if (selected) 0.88f else 0.65f),
                )
            }
        }
    }
}

@Composable
fun InkCurlSectionHeader(
    title: String,
    subtitle: String? = null,
    modifier: Modifier = Modifier,
    trailing: (@Composable () -> Unit)? = null,
) {
    val palette = MaterialTheme.inkCurl
    Row(
        modifier = modifier.fillMaxWidth(),
        verticalAlignment = Alignment.Bottom,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleLarge,
                color = palette.inkPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (subtitle != null) {
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = palette.inkSecondary,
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
    val palette = MaterialTheme.inkCurl
    val clamped = progress.coerceIn(0f, 1f)
    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(height)
            .clip(RoundedCornerShape(InkCurlRadius.pill))
            .background(palette.progressTrack),
    ) {
        if (clamped > 0f) {
            Box(
                modifier = Modifier
                    .fillMaxWidth(clamped)
                    .height(height)
                    .clip(RoundedCornerShape(InkCurlRadius.pill))
                    .background(palette.progressFill),
            )
        }
    }
}

@Composable
fun InkCurlSkeletonBlock(
    modifier: Modifier = Modifier,
    radius: Dp = InkCurlRadius.cover,
) {
    val palette = MaterialTheme.inkCurl
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(radius))
            .background(palette.recessedSurface)
            .border(0.5.dp, palette.hairline, RoundedCornerShape(radius)),
    )
}
