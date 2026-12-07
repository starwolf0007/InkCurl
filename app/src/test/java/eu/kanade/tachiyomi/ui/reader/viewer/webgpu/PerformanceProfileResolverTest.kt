package eu.kanade.tachiyomi.ui.reader.viewer.webgpu

import eu.kanade.domain.base.BasePreferences.PerformanceProfile
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test

class PerformanceProfileResolverTest {

    private val flagshipBudget = DevicePerformanceBudget(
        tier = DevicePerformanceTier.FLAGSHIP,
        artCnnTileSize = 512,
        preloadAhead = 4,
        preloadBehind = 2,
        decodedCacheCap = 10,
        allowPageLevelNeuralBake = true,
    )

    private val constrainedBudget = DevicePerformanceBudget(
        tier = DevicePerformanceTier.CONSTRAINED,
        artCnnTileSize = 256,
        preloadAhead = 1,
        preloadBehind = 1,
        decodedCacheCap = 4,
        allowPageLevelNeuralBake = false,
    )

    @Test
    fun `STANDARD preserves hardware budget and keeps transitions enabled`() {
        val cfg = PerformanceProfileResolver.resolve(PerformanceProfile.STANDARD, flagshipBudget)

        cfg.effectiveBudget shouldBe flagshipBudget
        cfg.reduceMotion shouldBe false
        cfg.disablePageTurnAnimations shouldBe false
        cfg.highContrastPaper shouldBe false
        cfg.highQualityRenderer shouldBe true
    }

    @Test
    fun `LOW_RAM_POWER clamps flagship budget to constrained caps and disables neural bake`() {
        val cfg = PerformanceProfileResolver.resolve(PerformanceProfile.LOW_RAM_POWER, flagshipBudget)

        cfg.effectiveBudget.tier shouldBe DevicePerformanceTier.CONSTRAINED
        cfg.effectiveBudget.artCnnTileSize shouldBe 256
        cfg.effectiveBudget.preloadAhead shouldBe 1
        cfg.effectiveBudget.preloadBehind shouldBe 1
        cfg.effectiveBudget.decodedCacheCap shouldBe 3
        cfg.effectiveBudget.allowPageLevelNeuralBake shouldBe false
        cfg.highQualityRenderer shouldBe false
        cfg.reduceMotion shouldBe true
        cfg.disablePageTurnAnimations shouldBe true
    }

    @Test
    fun `EINK_NXTPAPER disables animations, enables high contrast paper, and respects constrained hardware`() {
        val onFlagship = PerformanceProfileResolver.resolve(PerformanceProfile.EINK_NXTPAPER, flagshipBudget)
        onFlagship.disablePageTurnAnimations shouldBe true
        onFlagship.reduceMotion shouldBe true
        onFlagship.highContrastPaper shouldBe true
        onFlagship.effectiveBudget.allowPageLevelNeuralBake shouldBe false
        onFlagship.effectiveBudget.decodedCacheCap shouldBe 4

        val onConstrained = PerformanceProfileResolver.resolve(PerformanceProfile.EINK_NXTPAPER, constrainedBudget)
        onConstrained.effectiveBudget.tier shouldBe DevicePerformanceTier.CONSTRAINED
        onConstrained.effectiveBudget.artCnnTileSize shouldBe 256
        onConstrained.effectiveBudget.preloadAhead shouldBe 1
    }
}
