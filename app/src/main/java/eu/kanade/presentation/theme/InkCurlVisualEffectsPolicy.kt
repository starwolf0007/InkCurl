package eu.kanade.presentation.theme

/** User preference and effective rendering are separate from the active color theme. */
internal enum class InkCurlEffectsProfile { Automatic, Enhanced, Matte }

internal enum class InkCurlUiBudget { Constrained, Balanced, Flagship }

internal data class InkCurlEffectsCapabilities(
    val budget: InkCurlUiBudget,
    val powerSaver: Boolean,
    val thermalLimited: Boolean,
    val reducedMotion: Boolean,
    val efficientBackdropAvailable: Boolean,
)

internal data class InkCurlVisualEffects(
    val tonalGlass: Boolean,
    val backdropBlur: Boolean,
    val ambientArtwork: Boolean,
    val decorativeMotion: Boolean,
)

internal fun resolveInkCurlEffects(
    profile: InkCurlEffectsProfile,
    capabilities: InkCurlEffectsCapabilities,
): InkCurlVisualEffects {
    val resourceLimited = capabilities.powerSaver || capabilities.thermalLimited ||
        capabilities.budget == InkCurlUiBudget.Constrained
    if (profile == InkCurlEffectsProfile.Matte || resourceLimited) {
        return InkCurlVisualEffects(false, false, false, false)
    }

    val premium = profile == InkCurlEffectsProfile.Enhanced ||
        capabilities.budget == InkCurlUiBudget.Flagship
    return InkCurlVisualEffects(
        tonalGlass = true,
        backdropBlur = premium && capabilities.efficientBackdropAvailable,
        ambientArtwork = premium,
        decorativeMotion = !capabilities.reducedMotion,
    )
}

// Primary OLED canvas is not interchangeable with a dark tonal surface.
internal fun isInkCurlAmoledCanvas(backgroundIsBlack: Boolean, surfaceIsBlack: Boolean): Boolean =
    backgroundIsBlack && surfaceIsBlack

internal enum class InkCurlChromeMaterial { Matte, Tonal, EnhancedTonal }

internal fun resolveInkCurlChromeMaterial(
    profile: InkCurlEffectsProfile,
    capabilities: InkCurlEffectsCapabilities,
): InkCurlChromeMaterial = when {
    !resolveInkCurlEffects(profile, capabilities).tonalGlass -> InkCurlChromeMaterial.Matte
    profile == InkCurlEffectsProfile.Enhanced || capabilities.budget == InkCurlUiBudget.Flagship ->
        InkCurlChromeMaterial.EnhancedTonal
    else -> InkCurlChromeMaterial.Tonal
}
