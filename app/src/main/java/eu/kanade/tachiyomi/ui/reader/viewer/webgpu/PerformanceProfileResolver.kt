package eu.kanade.tachiyomi.ui.reader.viewer.webgpu

import eu.kanade.domain.base.BasePreferences.PerformanceProfile

/**
 * Effective runtime configuration produced by combining the user's selected [PerformanceProfile]
 * with the device's detected [DevicePerformanceBudget].
 */
data class PerformanceProfileConfig(
    val profile: PerformanceProfile,
    val effectiveBudget: DevicePerformanceBudget,
    val reduceMotion: Boolean,
    val disablePageTurnAnimations: Boolean,
    val highContrastPaper: Boolean,
    val highQualityRenderer: Boolean,
)

object PerformanceProfileResolver {

    private const val LOW_RAM_MAX_TILE = 256
    private const val LOW_RAM_MAX_PRELOAD_AHEAD = 1
    private const val LOW_RAM_MAX_PRELOAD_BEHIND = 1
    private const val LOW_RAM_MAX_DECODED_CACHE = 3

    private const val EINK_MAX_TILE = 384
    private const val EINK_MAX_PRELOAD_AHEAD = 2
    private const val EINK_MAX_PRELOAD_BEHIND = 1
    private const val EINK_MAX_DECODED_CACHE = 4

    fun resolve(
        profile: PerformanceProfile,
        hardwareBudget: DevicePerformanceBudget,
    ): PerformanceProfileConfig = when (profile) {
        PerformanceProfile.STANDARD -> PerformanceProfileConfig(
            profile = profile,
            effectiveBudget = hardwareBudget,
            reduceMotion = false,
            disablePageTurnAnimations = false,
            highContrastPaper = false,
            highQualityRenderer = true,
        )

        PerformanceProfile.LOW_RAM_POWER -> PerformanceProfileConfig(
            profile = profile,
            effectiveBudget = DevicePerformanceBudget(
                tier = DevicePerformanceTier.CONSTRAINED,
                artCnnTileSize = minOf(hardwareBudget.artCnnTileSize, LOW_RAM_MAX_TILE),
                preloadAhead = minOf(hardwareBudget.preloadAhead, LOW_RAM_MAX_PRELOAD_AHEAD),
                preloadBehind = minOf(hardwareBudget.preloadBehind, LOW_RAM_MAX_PRELOAD_BEHIND),
                decodedCacheCap = minOf(hardwareBudget.decodedCacheCap, LOW_RAM_MAX_DECODED_CACHE),
                allowPageLevelNeuralBake = false,
            ),
            reduceMotion = true,
            disablePageTurnAnimations = true,
            highContrastPaper = false,
            highQualityRenderer = false,
        )

        PerformanceProfile.EINK_NXTPAPER -> PerformanceProfileConfig(
            profile = profile,
            effectiveBudget = DevicePerformanceBudget(
                tier = minOfTier(hardwareBudget.tier, DevicePerformanceTier.BALANCED),
                artCnnTileSize = minOf(hardwareBudget.artCnnTileSize, EINK_MAX_TILE),
                preloadAhead = minOf(hardwareBudget.preloadAhead, EINK_MAX_PRELOAD_AHEAD),
                preloadBehind = minOf(hardwareBudget.preloadBehind, EINK_MAX_PRELOAD_BEHIND),
                decodedCacheCap = minOf(hardwareBudget.decodedCacheCap, EINK_MAX_DECODED_CACHE),
                allowPageLevelNeuralBake = false,
            ),
            reduceMotion = true,
            disablePageTurnAnimations = true,
            highContrastPaper = true,
            highQualityRenderer = true,
        )
    }

    private fun minOfTier(a: DevicePerformanceTier, b: DevicePerformanceTier): DevicePerformanceTier {
        return if (a.ordinal >= b.ordinal) a else b
    }
}
