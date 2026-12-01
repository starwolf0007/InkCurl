package eu.kanade.tachiyomi.ui.reader.viewer.webgpu

/**
 * Hardware-aware performance budgets so InkCurl delivers full-power 120 Hz rendering on
 * flagship foldables (Motorola Razr Fold, Snapdragon 8 Gen 5, 16 GB RAM) while protecting
 * memory and frame pacing on 6 GB / lower-GPU TCL NXTPAPER tablets (Adreno 613, Mali-G57).
 */
enum class DevicePerformanceTier {
    FLAGSHIP,
    BALANCED,
    CONSTRAINED,
}

data class DevicePerformanceBudget(
    val tier: DevicePerformanceTier,
    val artCnnTileSize: Int,
    val preloadAhead: Int,
    val preloadBehind: Int,
    val decodedCacheCap: Int,
    val allowPageLevelNeuralBake: Boolean,
)

object DevicePerformanceProfile {
    private const val FLAGSHIP_RAM_MIB = 10_240L // >= 10 GB
    private const val CONSTRAINED_RAM_MIB = 6_656L // <= 6.5 GB (6 GB SKUs report ~5.5-6.0 GB)

    fun resolve(
        totalRamMiB: Long,
        gpuRenderer: String = "",
    ): DevicePerformanceBudget {
        val gpu = gpuRenderer.lowercase()
        val isMaliG57 = gpu.contains("mali-g57") || gpu.contains("mali g57")
        val isAdreno613 = gpu.contains("adreno") && gpu.contains("613")

        return when {
            isMaliG57 -> DevicePerformanceBudget(
                tier = DevicePerformanceTier.CONSTRAINED,
                artCnnTileSize = 256,
                preloadAhead = 1,
                preloadBehind = 1,
                decodedCacheCap = 6,
                allowPageLevelNeuralBake = false,
            )
            isAdreno613 || totalRamMiB <= CONSTRAINED_RAM_MIB -> DevicePerformanceBudget(
                tier = DevicePerformanceTier.CONSTRAINED,
                artCnnTileSize = 384,
                preloadAhead = 1,
                preloadBehind = 1,
                decodedCacheCap = 6,
                allowPageLevelNeuralBake = false,
            )
            totalRamMiB >= FLAGSHIP_RAM_MIB -> DevicePerformanceBudget(
                tier = DevicePerformanceTier.FLAGSHIP,
                artCnnTileSize = 512,
                preloadAhead = 3,
                preloadBehind = 2,
                decodedCacheCap = 9,
                allowPageLevelNeuralBake = true,
            )
            else -> DevicePerformanceBudget(
                tier = DevicePerformanceTier.BALANCED,
                artCnnTileSize = 384,
                preloadAhead = 2,
                preloadBehind = 1,
                decodedCacheCap = 7,
                allowPageLevelNeuralBake = false,
            )
        }
    }
}
