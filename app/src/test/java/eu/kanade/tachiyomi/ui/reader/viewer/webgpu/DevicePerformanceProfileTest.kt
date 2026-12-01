package eu.kanade.tachiyomi.ui.reader.viewer.webgpu

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class DevicePerformanceProfileTest {

    @Test
    fun `razr fold 16gb adreno 829 resolves to flagship budget`() {
        val budget = DevicePerformanceProfile.resolve(
            totalRamMiB = 15_360L,
            gpuRenderer = "Adreno (TM) 829",
        )
        assertEquals(DevicePerformanceTier.FLAGSHIP, budget.tier)
        assertEquals(512, budget.artCnnTileSize)
        assertEquals(3, budget.preloadAhead)
        assertEquals(9, budget.decodedCacheCap)
        assertTrue(budget.allowPageLevelNeuralBake)
    }

    @Test
    fun `tcl tab a1 plus 6gb adreno 613 resolves to constrained 384 tile budget`() {
        val budget = DevicePerformanceProfile.resolve(
            totalRamMiB = 5_800L,
            gpuRenderer = "Adreno (TM) 613",
        )
        assertEquals(DevicePerformanceTier.CONSTRAINED, budget.tier)
        assertEquals(384, budget.artCnnTileSize)
        assertEquals(1, budget.preloadAhead)
        assertEquals(6, budget.decodedCacheCap)
        assertFalse(budget.allowPageLevelNeuralBake)
    }

    @Test
    fun `tcl note a1 8gb mali-g57 resolves to constrained 256 tile budget`() {
        val budget = DevicePerformanceProfile.resolve(
            totalRamMiB = 7_800L,
            gpuRenderer = "Mali-G57 MC2",
        )
        assertEquals(DevicePerformanceTier.CONSTRAINED, budget.tier)
        assertEquals(256, budget.artCnnTileSize)
        assertEquals(1, budget.preloadAhead)
        assertEquals(6, budget.decodedCacheCap)
        assertFalse(budget.allowPageLevelNeuralBake)
    }
}
