package tachiyomi.domain.ai.vision

import io.kotest.matchers.collections.shouldNotBeEmpty
import io.kotest.matchers.ints.shouldBeGreaterThanOrEqual
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test

class LocalPanelAndBubbleSegmenterTest {

    private fun rgb(r: Int, g: Int, b: Int): Int =
        (0xFF shl 24) or (r shl 16) or (g shl 8) or b

    private fun fillRect(pixels: IntArray, width: Int, x0: Int, y0: Int, x1: Int, y1: Int, color: Int) {
        for (y in y0 until y1) {
            val row = y * width
            for (x in x0 until x1) {
                pixels[row + x] = color
            }
        }
    }

    private fun syntheticFourPanelGrid(gutterColor: Int, artColor: Int): IntArray {
        val w = 120
        val h = 160
        val pixels = IntArray(w * h) { gutterColor }
        // 2x2 panels separated by uniform gutters
        fillRect(pixels, w, 8, 8, 54, 74, artColor)
        fillRect(pixels, w, 66, 8, 112, 74, artColor)
        fillRect(pixels, w, 8, 86, 54, 152, artColor)
        fillRect(pixels, w, 66, 86, 112, 152, artColor)
        return pixels
    }

    @Test
    fun `segmentPanels splits white and black gutters in RTL and LTR order`() {
        val whiteGutter = syntheticFourPanelGrid(rgb(255, 255, 255), rgb(90, 90, 90))
        val ltr = LocalPanelAndBubbleSegmenter.segmentPanels(whiteGutter, 120, 160, ReadingOrderDirection.LTR)
        val rtl = LocalPanelAndBubbleSegmenter.segmentPanels(whiteGutter, 120, 160, ReadingOrderDirection.RTL)

        ltr.size shouldBe 4
        rtl.size shouldBe 4
        // In LTR, first panel is top-left; in RTL, first panel is top-right.
        (ltr[0].bounds.centerX < ltr[1].bounds.centerX) shouldBe true
        (rtl[0].bounds.centerX > rtl[1].bounds.centerX) shouldBe true

        val blackGutter = syntheticFourPanelGrid(rgb(10, 10, 10), rgb(140, 140, 140))
        val darkPanels = LocalPanelAndBubbleSegmenter.segmentPanels(blackGutter, 120, 160, ReadingOrderDirection.LTR)
        darkPanels.size shouldBeGreaterThanOrEqual 4
    }

    @Test
    fun `detectSpeechBubbles finds enclosed bubble with dark lettering and ignores open margins`() {
        val w = 120
        val h = 120
        // Dark manga panel background
        val pixels = IntArray(w * h) { rgb(55, 55, 55) }
        // White speech bubble enclosed on all 4 sides
        fillRect(pixels, w, 24, 24, 72, 60, rgb(252, 252, 252))
        // Simulated dark lettering strokes inside bubble (~8% dark pixels)
        fillRect(pixels, w, 32, 34, 48, 37, rgb(20, 20, 20))
        fillRect(pixels, w, 32, 42, 58, 45, rgb(20, 20, 20))
        fillRect(pixels, w, 36, 49, 52, 52, rgb(20, 20, 20))

        val bubbles = LocalPanelAndBubbleSegmenter.detectSpeechBubbles(pixels, w, h, ReadingOrderDirection.LTR)
        bubbles.shouldNotBeEmpty()
        val first = bubbles.first()
        first.kind shouldBe RegionKind.SPEECH_BUBBLE
        (first.bounds.centerX in 0.25f..0.55f) shouldBe true
        (first.bounds.centerY in 0.22f..0.48f) shouldBe true

        val tapped = LocalPanelAndBubbleSegmenter.detectBubbleAtPoint(pixels, w, h, 0.40f, 0.35f)
        assertNotNull(tapped)
        assertNull(LocalPanelAndBubbleSegmenter.detectBubbleAtPoint(pixels, w, h, 0.90f, 0.90f))
        assertNull(LocalPanelAndBubbleSegmenter.detectBubbleAtPoint(pixels, w, h, Float.NaN, 0.5f))
    }

    @Test
    fun `computeCropBounds clamps inside image dimensions`() {
        val edge = NormalizedBox(left = -0.2f, top = 0.85f, right = 1.3f, bottom = 1.1f)
        val bounds = LocalPanelAndBubbleSegmenter.computeCropBounds(edge, 1000, 800, marginFraction = 0.14f)
        bounds.left shouldBe 0
        (bounds.top >= 0) shouldBe true
        (bounds.right <= 1000) shouldBe true
        (bounds.bottom <= 800) shouldBe true
        (bounds.width > 0 && bounds.height > 0) shouldBe true
    }

    @Test
    fun `SmartRegionNavigator navigates by swipe direction in RTL and LTR`() {
        val regions = listOf(
            SegmentedRegion("tl", NormalizedBox(0.05f, 0.05f, 0.40f, 0.35f), RegionKind.PANEL, 0),
            SegmentedRegion("tr", NormalizedBox(0.60f, 0.05f, 0.95f, 0.35f), RegionKind.PANEL, 1),
            SegmentedRegion("bl", NormalizedBox(0.05f, 0.55f, 0.40f, 0.90f), RegionKind.PANEL, 2),
        )
        SmartRegionNavigator.findNextBySwipe(regions, 0, SwipeDirection.RIGHT, ReadingOrderDirection.LTR) shouldBe 1
        SmartRegionNavigator.findNextBySwipe(regions, 1, SwipeDirection.LEFT, ReadingOrderDirection.RTL) shouldBe 0
        SmartRegionNavigator.findNextBySwipe(regions, 0, SwipeDirection.DOWN, ReadingOrderDirection.LTR) shouldBe 2
        // Edge fallback: swiping left with no region to the left moves forward in RTL and clamps at lastIndex.
        SmartRegionNavigator.findNextBySwipe(regions, 0, SwipeDirection.LEFT, ReadingOrderDirection.RTL) shouldBe 1
        SmartRegionNavigator.findNextBySwipe(regions, 2, SwipeDirection.LEFT, ReadingOrderDirection.RTL) shouldBe 2
    }
}
