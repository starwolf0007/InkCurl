package eu.kanade.tachiyomi.ui.reader.upscale

import eu.kanade.tachiyomi.ui.reader.viewer.webgpu.DevicePerformanceBudget
import eu.kanade.tachiyomi.ui.reader.viewer.webgpu.DevicePerformanceTier
import io.kotest.matchers.shouldBe
import io.kotest.matchers.types.shouldBeInstanceOf
import org.junit.jupiter.api.Test

class JaNaiUpscalePolicyTest {

    private val flagship = DevicePerformanceBudget(
        tier = DevicePerformanceTier.FLAGSHIP,
        artCnnTileSize = 512,
        preloadAhead = 4,
        preloadBehind = 2,
        decodedCacheCap = 10,
        allowPageLevelNeuralBake = true,
    )

    private val constrainedTcl = DevicePerformanceBudget(
        tier = DevicePerformanceTier.CONSTRAINED,
        artCnnTileSize = 256,
        preloadAhead = 1,
        preloadBehind = 1,
        decodedCacheCap = 4,
        allowPageLevelNeuralBake = false,
    )

    @Test
    fun `detects grayscale vs color pages accurately`() {
        val grayPixels = IntArray(64 * 64) { (0xFF shl 24) or (180 shl 16) or (178 shl 8) or 175 }
        JaNaiUpscalePolicy.isGrayscaleArgb(grayPixels, 64, 64) shouldBe true

        val colorPixels = IntArray(64 * 64) { (0xFF shl 24) or (217 shl 16) or (58 shl 8) or 30 }
        JaNaiUpscalePolicy.isGrayscaleArgb(colorPixels, 64, 64) shouldBe false
    }

    @Test
    fun `selects MangaJaNai height variant for B&W and IllustrationJaNai FDAT M for color`() {
        JaNaiUpscalePolicy.selectModelVariant(1145, isGrayscale = true) shouldBe JaNaiModelVariant.MANGA_1200P
        JaNaiUpscalePolicy.selectModelVariant(1600, isGrayscale = true) shouldBe JaNaiModelVariant.MANGA_1600P
        JaNaiUpscalePolicy.selectModelVariant(1920, isGrayscale = true) shouldBe JaNaiModelVariant.MANGA_1920P
        JaNaiUpscalePolicy.selectModelVariant(1145, isGrayscale = false) shouldBe JaNaiModelVariant.ILLUSTRATION_DEJPEG_FDAT_M
    }

    @Test
    fun `784x1145 B&W manga page upscales on both flagship and 6 GB constrained tablet`() {
        val tclDecision = JaNaiUpscalePolicy.evaluatePage(784, 1145, isGrayscale = true, budget = constrainedTcl)
            .shouldBeInstanceOf<JaNaiUpscaleDecision.Upscale>()
        tclDecision.variant shouldBe JaNaiModelVariant.MANGA_1200P
        tclDecision.tileSize shouldBe 256

        val flagshipDecision = JaNaiUpscalePolicy.evaluatePage(784, 1145, isGrayscale = true, budget = flagship)
            .shouldBeInstanceOf<JaNaiUpscaleDecision.Upscale>()
        flagshipDecision.tileSize shouldBe 512
    }

    @Test
    fun `conditional cutoff skips near-print 1988x3057 color comic and 1200px wide pages`() {
        val comic = JaNaiUpscalePolicy.evaluatePage(1988, 3057, isGrayscale = false, budget = flagship)
            .shouldBeInstanceOf<JaNaiUpscaleDecision.Skip>()
        comic.reason shouldBe JaNaiSkipReason.ALREADY_HIGH_RES

        val borderWidth = JaNaiUpscalePolicy.evaluatePage(1200, 1800, isGrayscale = true, budget = flagship)
            .shouldBeInstanceOf<JaNaiUpscaleDecision.Skip>()
        borderWidth.reason shouldBe JaNaiSkipReason.ALREADY_HIGH_RES
    }

    @Test
    fun `tile count grows quadratically with resolution`() {
        val smallTiles = JaNaiUpscalePolicy.estimateTileCount(784, 1145, tileSize = 256)
        val hugeTiles = JaNaiUpscalePolicy.estimateTileCount(1988, 3057, tileSize = 256)
        (hugeTiles > smallTiles * 5) shouldBe true
    }
}
