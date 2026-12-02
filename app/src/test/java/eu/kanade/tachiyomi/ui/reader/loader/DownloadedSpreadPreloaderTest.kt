package eu.kanade.tachiyomi.ui.reader.loader

import eu.kanade.tachiyomi.ui.reader.viewer.webgpu.DevicePerformanceBudget
import eu.kanade.tachiyomi.ui.reader.viewer.webgpu.DevicePerformanceTier
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.parallel.Execution
import org.junit.jupiter.api.parallel.ExecutionMode

@Execution(ExecutionMode.CONCURRENT)
class DownloadedSpreadPreloaderTest {

    private fun budget(decodedCacheCap: Int) = DevicePerformanceBudget(
        tier = DevicePerformanceTier.BALANCED,
        artCnnTileSize = 384,
        preloadAhead = 2,
        preloadBehind = 1,
        decodedCacheCap = decodedCacheCap,
        allowPageLevelNeuralBake = false,
    )

    @Test
    fun `Opening spread is the first two pages`() {
        openingSpreadIndices(pageCount = 20, spreadSize = 2) shouldBe listOf(0, 1)
        openingSpreadIndices(pageCount = 2, spreadSize = 2) shouldBe listOf(0, 1)
    }

    @Test
    fun `Opening spread shrinks for short chapters`() {
        openingSpreadIndices(pageCount = 1, spreadSize = 2) shouldBe listOf(0)
        openingSpreadIndices(pageCount = 0, spreadSize = 2) shouldBe emptyList()
        openingSpreadIndices(pageCount = 20, spreadSize = 1) shouldBe listOf(0)
    }

    @Test
    fun `Spread size follows the decoded cache budget`() {
        spreadPageCount(budget(decodedCacheCap = 9)) shouldBe 2
        spreadPageCount(budget(decodedCacheCap = 6)) shouldBe 2
        spreadPageCount(budget(decodedCacheCap = 1)) shouldBe 1
    }

    @Test
    fun `Near the end follows the preload ahead window`() {
        // 20 pages, preload ahead 3: warming starts at page index 16 (the 17th page)
        isNearChapterEnd(pageIndex = 15, pageCount = 20, preloadAhead = 3) shouldBe false
        isNearChapterEnd(pageIndex = 16, pageCount = 20, preloadAhead = 3) shouldBe true
        isNearChapterEnd(pageIndex = 19, pageCount = 20, preloadAhead = 3) shouldBe true
        // Constrained devices preload 1 ahead: only the last two pages count
        isNearChapterEnd(pageIndex = 17, pageCount = 20, preloadAhead = 1) shouldBe false
        isNearChapterEnd(pageIndex = 18, pageCount = 20, preloadAhead = 1) shouldBe true
    }

    @Test
    fun `Single page chapters never warm the next chapter`() {
        isNearChapterEnd(pageIndex = 0, pageCount = 1, preloadAhead = 3) shouldBe false
        isNearChapterEnd(pageIndex = 0, pageCount = 0, preloadAhead = 3) shouldBe false
    }

    @Test
    fun `Warm byte cap grows with the device tier`() {
        spreadWarmByteCap(DevicePerformanceTier.CONSTRAINED) shouldBe 16L * 1024 * 1024
        spreadWarmByteCap(DevicePerformanceTier.BALANCED) shouldBe 32L * 1024 * 1024
        spreadWarmByteCap(DevicePerformanceTier.FLAGSHIP) shouldBe 48L * 1024 * 1024
    }
}
