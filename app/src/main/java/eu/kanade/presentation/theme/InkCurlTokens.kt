package eu.kanade.presentation.theme

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.surfaceColorAtElevation
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.unit.dp

/** Measured height (plus clearance) of the floating bottom navigation pill. */
val LocalFloatingNavHeight = compositionLocalOf { 0.dp }

/**
 * InkCurl visual tokens shared by the main screens (Library, Get New Stories,
 * History, Updates, More): a warm paper background on light themes, deep ink dark
 * surface tokens, physical book page-edge slabs, shelf ledges, and one fake-glass
 * treatment for floating chrome (zero stacked backdrop blur so lower-performance
 * tablets keep smooth frame pacing).
 */
val MaterialTheme.paperBackground: Color
    @Composable
    get() = when {
        colorScheme.hasInkCurlAmoledCanvas() -> colorScheme.background
        colorScheme.background.luminance() > 0.6f -> Color(0xFFFBF7F2)
        else -> Color(0xFF100F12)
    }

/** Signature InkCurl warm red-orange accent for active reading indicators and subtle highlights. */
val MaterialTheme.inkCurlAccent: Color
    @Composable
    get() = if (colorScheme.background.luminance() > 0.6f) {
        Color(0xFFD93A1E)
    } else {
        Color(0xFFFF5A36)
    }

/** Opaque paper-slab color for physical page-edge stacks behind manga and comic covers. */
val MaterialTheme.paperEdgeColor: Color
    @Composable
    get() = if (colorScheme.background.luminance() > 0.6f) {
        Color(0xFFEAE2D6)
    } else {
        Color(0xFF2B2831)
    }

/** Secondary deeper page-edge slab for multi-volume / stacked physical depth. */
val MaterialTheme.paperEdgeDeepColor: Color
    @Composable
    get() = if (colorScheme.background.luminance() > 0.6f) {
        Color(0xFFDDD3C4)
    } else {
        Color(0xFF211E26)
    }

/** Subtle shelf ledge tone for immersive Shelf mode. */
val MaterialTheme.shelfLedgeColor: Color
    @Composable
    get() = if (colorScheme.background.luminance() > 0.6f) {
        Color(0xFFE4DACB)
    } else {
        Color(0xFF26232C)
    }

/**
 * Fake glass for floating chrome: a translucent surface gradient (never below the ~74%
 * legibility floor at its weakest stop), a bright lifting edge, and a soft shadow, with
 * the content scrolling beneath. Deliberately avoids stacked backdrop-blur passes so
 * NXTPAPER / Adreno 613 / Mali-G57 tablets maintain smooth 60-120 Hz scrolling.
 */
@Composable
fun Modifier.glassChrome(shape: Shape): Modifier {
    val colors = MaterialTheme.colorScheme
    val material = LocalInkCurlChromeMaterial.current
    if (colors.hasInkCurlAmoledCanvas() || material == InkCurlChromeMaterial.Matte) {
        return this
            .clip(shape)
            .background(colors.surfaceContainerLow, shape)
            .border(InkCurlStrokes.Hairline, colors.outlineVariant, shape)
    }
    val enhanced = material == InkCurlChromeMaterial.EnhancedTonal
    val surface = colors.surface
    val isLight = surface.luminance() > 0.6f
    val edge = if (isLight) {
        Color.White.copy(alpha = 0.72f)
    } else {
        MaterialTheme.colorScheme.onSurface.copy(alpha = 0.16f)
    }
    return this
        .shadow(elevation = InkCurlElevation.FloatingChrome, shape = shape)
        .clip(shape)
        .background(
            brush = Brush.verticalGradient(
                colors = listOf(
                    surface.copy(alpha = if (enhanced) 0.90f else 0.97f),
                    surface.copy(alpha = if (enhanced) 0.78f else 0.94f),
                ),
            ),
            shape = shape,
        )
        .border(width = InkCurlStrokes.Hairline, color = edge, shape = shape)
}

/**
 * Container colour for the shared navigation chrome (side rail on unfolded/tablet,
 * bottom bar folded): the warm paper tone on light themes so the rail reads as part
 * of the paper surface instead of a stock blue-grey Material tint. Dark themes keep
 * their elevated surface — paper is a light-theme warmth, same rule as
 * [paperBackground].
 */
val MaterialTheme.paperChromeColor: Color
    @Composable
    get() = when {
        colorScheme.hasInkCurlAmoledCanvas() -> colorScheme.surfaceContainerLow
        colorScheme.background.luminance() > 0.6f -> Color(0xFFFBF7F2).copy(alpha = 0.94f)
        else -> colorScheme.surfaceColorAtElevation(3.dp).copy(alpha = 0.92f)
    }

private fun ColorScheme.hasInkCurlAmoledCanvas(): Boolean =
    isInkCurlAmoledCanvas(background == Color.Black, surface == Color.Black)

/** Chips with an ink-filled selected state (near-black fill, light text) that survives over any cover art. */
@Composable
fun inkSelectedChipColors() = FilterChipDefaults.filterChipColors(
    selectedContainerColor = MaterialTheme.colorScheme.onSurface,
    selectedLabelColor = MaterialTheme.colorScheme.surface,
    selectedLeadingIconColor = MaterialTheme.colorScheme.surface,
    selectedTrailingIconColor = MaterialTheme.colorScheme.surface,
)

/**
 * Warm selected-indicator for the shared navigation rail / bottom bar, replacing
 * the stock Material lavender (secondaryContainer). A pale tan on light themes,
 * a deep warm brown on dark ones — both read as paper/leather, never lavender.
 */
val MaterialTheme.warmNavIndicatorColor: Color
    @Composable
    get() = if (colorScheme.background.luminance() > 0.6f) {
        Color(0xFFEADBC0)
    } else {
        Color(0xFF5A4630)
    }

/**
 * A slightly deeper, elevated paper tone: warm enough to hold its place against
 * [paperBackground] without leaving the paper family. Used for meta pills, the
 * designed cover-fallback card, and the stacked-cover slabs behind a front cover.
 * Dark themes take an elevated surface instead.
 */
val MaterialTheme.paperElevatedColor: Color
    @Composable
    get() = if (colorScheme.background.luminance() > 0.6f) {
        Color(0xFFF1E5D2)
    } else {
        colorScheme.surfaceColorAtElevation(3.dp)
    }

/** Warm track colour for Library Home progress bars, replacing the blue-grey surfaceVariant. */
val MaterialTheme.warmProgressTrackColor: Color
    @Composable
    get() = if (colorScheme.background.luminance() > 0.6f) {
        Color(0xFFE6D6BC)
    } else {
        Color(0xFF4A3E30)
    }

/** Mid heat-step for the "Your reading, gently" genre heatmap (warm tan). */
val MaterialTheme.warmHeatMidColor: Color
    @Composable
    get() = if (colorScheme.background.luminance() > 0.6f) {
        Color(0xFFE0B184)
    } else {
        Color(0xFF7A5A38)
    }

/** High heat-step for the "Your reading, gently" genre heatmap (warm clay, below the vermilion max). */
val MaterialTheme.warmHeatHighColor: Color
    @Composable
    get() = if (colorScheme.background.luminance() > 0.6f) {
        Color(0xFFC96F4A)
    } else {
        Color(0xFFA85A38)
    }
