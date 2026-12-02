package eu.kanade.presentation.theme.colorscheme

import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.ui.graphics.Color

/**
 * InkCurl Original ("Warm Paper") color scheme from the owner-approved Library Home prototype:
 * - Light: warm paper #FBF7F2, warm tans #F1E5D2 / #EADBC0 / #E6D6BC, warm browns #4A3E30 / #5A4630,
 *   accent red #D93A1E.
 * - Dark: warm near-black #100F12, warm browns #4A3E30 / #5A4630, accent #FF5A36 / #D93A1E.
 */
internal object InkCurlColorScheme : BaseColorScheme() {

    override val darkScheme = darkColorScheme(
        primary = Color(0xFFFF5A36),
        onPrimary = Color(0xFF3B0900),
        primaryContainer = Color(0xFFD93A1E),
        onPrimaryContainer = Color(0xFFFFFFFF),
        inversePrimary = Color(0xFFD93A1E),
        secondary = Color(0xFFEADBC0),
        onSecondary = Color(0xFF342718),
        secondaryContainer = Color(0xFF5A4630),
        onSecondaryContainer = Color(0xFFF1E5D2),
        tertiary = Color(0xFFE6D6BC),
        onTertiary = Color(0xFF2C2318),
        tertiaryContainer = Color(0xFF4A3E30),
        onTertiaryContainer = Color(0xFFF1E5D2),
        background = Color(0xFF100F12),
        onBackground = Color(0xFFEFECE6),
        surface = Color(0xFF100F12),
        onSurface = Color(0xFFEFECE6),
        surfaceVariant = Color(0xFF2A2420),
        onSurfaceVariant = Color(0xFFD2C5B4),
        surfaceTint = Color(0xFFD93A1E),
        inverseSurface = Color(0xFFF1E5D2),
        inverseOnSurface = Color(0xFF1C1917),
        error = Color(0xFFFFB4AB),
        onError = Color(0xFF690005),
        errorContainer = Color(0xFF93000A),
        onErrorContainer = Color(0xFFFFDAD6),
        outline = Color(0xFF9A8E7F),
        outlineVariant = Color(0xFF4A3E30),
        surfaceContainerLowest = Color(0xFF0B0A0D),
        surfaceContainerLow = Color(0xFF171519),
        surfaceContainer = Color(0xFF1D1A1F),
        surfaceContainerHigh = Color(0xFF262228),
        surfaceContainerHighest = Color(0xFF312C33),
    )

    override val lightScheme = lightColorScheme(
        primary = Color(0xFFD93A1E),
        onPrimary = Color(0xFFFFFFFF),
        primaryContainer = Color(0xFFFADAD2),
        onPrimaryContainer = Color(0xFF410800),
        inversePrimary = Color(0xFFFF5A36),
        secondary = Color(0xFF5A4630),
        onSecondary = Color(0xFFFFFFFF),
        secondaryContainer = Color(0xFFEADBC0),
        onSecondaryContainer = Color(0xFF2B1F12),
        tertiary = Color(0xFF4A3E30),
        onTertiary = Color(0xFFFFFFFF),
        tertiaryContainer = Color(0xFFE6D6BC),
        onTertiaryContainer = Color(0xFF241C13),
        background = Color(0xFFFBF7F2),
        onBackground = Color(0xFF1C1917),
        surface = Color(0xFFFBF7F2),
        onSurface = Color(0xFF1C1917),
        surfaceVariant = Color(0xFFE6D6BC),
        onSurfaceVariant = Color(0xFF5A4630),
        surfaceTint = Color(0xFFD93A1E),
        inverseSurface = Color(0xFF2E2924),
        inverseOnSurface = Color(0xFFFBF7F2),
        error = Color(0xFFBA1A1A),
        onError = Color(0xFFFFFFFF),
        errorContainer = Color(0xFFFFDAD6),
        onErrorContainer = Color(0xFF410002),
        outline = Color(0xFF8A7964),
        outlineVariant = Color(0xFFD8C9B2),
        surfaceContainerLowest = Color(0xFFFFFDF9),
        surfaceContainerLow = Color(0xFFF6EFE4),
        surfaceContainer = Color(0xFFF1E5D2),
        surfaceContainerHigh = Color(0xFFEADBC0),
        surfaceContainerHighest = Color(0xFFE6D6BC),
    )
}
