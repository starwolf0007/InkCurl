package eu.kanade.tachiyomi.ui.reader.viewer.webgpu

import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import tachiyomi.presentation.core.components.adaptive.InkCurlWindowState
import tachiyomi.presentation.core.components.adaptive.WindowHeightClass
import tachiyomi.presentation.core.components.adaptive.WindowWidthClass

class SmartFitTest {

    // region FoldedVerticalGate

    @Test
    fun `cover screen geometry is folded vertical`() {
        // Razr cover screen: ~412dp wide, portrait.
        val state = InkCurlWindowState.resolve(DpSize(412.dp, 915.dp))
        assertTrue(FoldedVerticalGate.isFoldedVertical(state))
    }

    @Test
    fun `unfolded inner display is not folded vertical`() {
        val state = InkCurlWindowState.resolve(DpSize(850.dp, 945.dp))
        assertFalse(FoldedVerticalGate.isFoldedVertical(state))
    }

    @Test
    fun `medium portrait window is not folded vertical`() {
        val state = InkCurlWindowState.resolve(DpSize(700.dp, 1000.dp))
        assertFalse(FoldedVerticalGate.isFoldedVertical(state))
    }

    @Test
    fun `landscape is never folded vertical, even at compact width`() {
        val state = InkCurlWindowState(
            windowSize = DpSize(700.dp, 400.dp),
            widthClass = WindowWidthClass.COMPACT,
            heightClass = WindowHeightClass.COMPACT,
        )
        assertTrue(state.isLandscape)
        assertFalse(FoldedVerticalGate.isFoldedVertical(state))
    }

    // endregion

    // region SmartFitMath.coverScale

    @Test
    fun `cover scale is the larger of fit width and fit height`() {
        // Tall page, taller screen: height is the binding axis.
        assertEquals(1.68f, SmartFitMath.coverScale(1000f, 1500f, 1080f, 2520f), 0.001f)
        // Wide page: width binds the other way.
        assertEquals(2.52f, SmartFitMath.coverScale(2000f, 1000f, 1080f, 2520f), 0.001f)
    }

    @Test
    fun `cover scale guards degenerate sizes`() {
        assertEquals(1f, SmartFitMath.coverScale(0f, 1500f, 1080f, 2520f))
        assertEquals(1f, SmartFitMath.coverScale(1000f, 1500f, 1080f, 0f))
    }

    // endregion

    // region SmartFitMath.smartStretchY
    // Canonical folded geometry: 1080x2520 cover screen, 1200x1700 trimmed page.
    // Fit-width scale 0.9 covers 1530/2520 = ~61% of the height - the prototype's number.

    @Test
    fun `smart 80 lands the page on 80 percent of the viewport height`() {
        val stretch = SmartFitMath.smartStretchY(1200f, 1700f, 1080f, 2520f, 80)
        assertEquals(1.318f, stretch, 0.001f)
        val covered = SmartFitMath.fitWidthScale(1200f, 1080f) * stretch * 1700f / 2520f
        assertEquals(0.80f, covered, 0.001f)
    }

    @Test
    fun `smart 100 is the full anisotropic fill`() {
        val stretch = SmartFitMath.smartStretchY(1200f, 1700f, 1080f, 2520f, 100)
        val fitW = SmartFitMath.fitWidthScale(1200f, 1080f)
        val fitH = 2520f / 1700f
        assertEquals(fitH / fitW, stretch, 0.001f)
    }

    @Test
    fun `smart fit never squashes a page already covering the target`() {
        // At fit-width this page already covers ~104% of the height.
        assertEquals(1f, SmartFitMath.smartStretchY(1200f, 2900f, 1080f, 2520f, 80))
    }

    @Test
    fun `smart fit caps distortion at 2x`() {
        // A wide page's full-fill ratio here is ~4.7x - far past the cap.
        assertEquals(2f, SmartFitMath.smartStretchY(2400f, 1200f, 1080f, 2520f, 100))
    }

    @Test
    fun `smart fit clamps the fill percent and guards degenerate sizes`() {
        assertEquals(
            SmartFitMath.smartStretchY(1200f, 1700f, 1080f, 2520f, 100),
            SmartFitMath.smartStretchY(1200f, 1700f, 1080f, 2520f, 150),
        )
        assertEquals(1f, SmartFitMath.smartStretchY(0f, 1700f, 1080f, 2520f, 80))
        assertEquals(1f, SmartFitMath.smartStretchY(1200f, 1700f, 0f, 2520f, 80))
    }

    // endregion
}
