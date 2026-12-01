package eu.kanade.tachiyomi.ui.reader.viewer.webgpu

import eu.kanade.tachiyomi.ui.reader.setting.ReaderPreferences
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class ReaderAdaptivePolicyTest {

    @Test
    fun `razr fold cover screen stays single page`() {
        assertFalse(
            ReaderAdaptivePolicy.shouldUseDualPage(
                mode = ReaderPreferences.DualPageView.UNFOLDED,
                isContinuous = false,
                surfaceWidthPx = 1080,
                surfaceHeightPx = 2520,
                density = 2.625f,
                fallbackScreenWidthDp = 411,
                foldState = ReaderFoldState.Flat,
            ),
        )
    }

    @Test
    fun `razr fold inner screen flat and book posture enable dual page`() {
        val hinge = ReaderFoldState(
            hasVerticalHinge = true,
            isHalfOpened = true,
            isSeparating = true,
            hingeLeftPx = 1106,
            hingeRightPx = 1126,
            hingeWidthPx = 20,
        )
        assertTrue(
            ReaderAdaptivePolicy.shouldUseDualPage(
                mode = ReaderPreferences.DualPageView.UNFOLDED,
                isContinuous = false,
                surfaceWidthPx = 2232,
                surfaceHeightPx = 2484,
                density = 2.625f,
                fallbackScreenWidthDp = 850,
                foldState = hinge,
            ),
        )
    }

    @Test
    fun `tabletop horizontal half-open posture disables dual page`() {
        val tabletop = ReaderFoldState(
            hasHorizontalHinge = true,
            isHalfOpened = true,
            isSeparating = true,
        )
        assertFalse(
            ReaderAdaptivePolicy.shouldUseDualPage(
                mode = ReaderPreferences.DualPageView.UNFOLDED,
                isContinuous = false,
                surfaceWidthPx = 2484,
                surfaceHeightPx = 2232,
                density = 2.625f,
                fallbackScreenWidthDp = 946,
                foldState = tabletop,
            ),
        )
        assertFalse(
            ReaderAdaptivePolicy.shouldUseDualPage(
                mode = ReaderPreferences.DualPageView.WIDE,
                isContinuous = false,
                surfaceWidthPx = 2484,
                surfaceHeightPx = 2232,
                density = 2.625f,
                fallbackScreenWidthDp = 946,
                foldState = tabletop,
            ),
        )
    }

    @Test
    fun `tcl nxtpaper tablets in landscape enable dual page`() {
        // TCL Tab A1 Plus: 2400x1600 (density ~2.0 -> 1200x800dp)
        assertTrue(
            ReaderAdaptivePolicy.shouldUseDualPage(
                mode = ReaderPreferences.DualPageView.UNFOLDED,
                isContinuous = false,
                surfaceWidthPx = 2400,
                surfaceHeightPx = 1600,
                density = 2.0f,
                fallbackScreenWidthDp = 1200,
                foldState = ReaderFoldState.Flat,
            ),
        )
    }

    @Test
    fun `tall narrow split-screen strip does not force cramped dual page`() {
        // 620dp wide x 1200dp tall (aspect 0.517 < 0.72)
        assertFalse(
            ReaderAdaptivePolicy.shouldUseDualPage(
                mode = ReaderPreferences.DualPageView.UNFOLDED,
                isContinuous = false,
                surfaceWidthPx = 1240,
                surfaceHeightPx = 2400,
                density = 2.0f,
                fallbackScreenWidthDp = 620,
                foldState = ReaderFoldState.Flat,
            ),
        )
    }

    @Test
    fun `explicit NEVER and ALWAYS overrides are always honored`() {
        assertFalse(
            ReaderAdaptivePolicy.shouldUseDualPage(
                mode = ReaderPreferences.DualPageView.NEVER,
                isContinuous = false,
                surfaceWidthPx = 2400,
                surfaceHeightPx = 1600,
                density = 2.0f,
                fallbackScreenWidthDp = 1200,
                foldState = ReaderFoldState.Flat,
            ),
        )
        assertTrue(
            ReaderAdaptivePolicy.shouldUseDualPage(
                mode = ReaderPreferences.DualPageView.ALWAYS,
                isContinuous = false,
                surfaceWidthPx = 1080,
                surfaceHeightPx = 2520,
                density = 2.625f,
                fallbackScreenWidthDp = 411,
                foldState = ReaderFoldState.Flat,
            ),
        )
    }

    @Test
    fun `continuous mode never uses dual page`() {
        assertFalse(
            ReaderAdaptivePolicy.shouldUseDualPage(
                mode = ReaderPreferences.DualPageView.ALWAYS,
                isContinuous = true,
                surfaceWidthPx = 2400,
                surfaceHeightPx = 1600,
                density = 2.0f,
                fallbackScreenWidthDp = 1200,
                foldState = ReaderFoldState.Flat,
            ),
        )
    }

    @Test
    fun `content-aware pairing pairs standard manga on razr fold but keeps square graphic novels single`() {
        assertTrue(
            ReaderAdaptivePolicy.shouldPairPageShapes(
                anchorAspect = 0.68f,
                partnerAspect = 0.68f,
                pairAspectTolerance = 0.15f,
                viewportWidthPx = 2232,
                viewportHeightPx = 2484,
            ),
        )
        assertFalse(
            ReaderAdaptivePolicy.shouldPairPageShapes(
                anchorAspect = 0.98f,
                partnerAspect = 0.98f,
                pairAspectTolerance = 0.15f,
                viewportWidthPx = 2232,
                viewportHeightPx = 2484,
            ),
        )
    }

    @Test
    fun `normalizedHingeX computes physical vertical hinge centerline and returns null when flat`() {
        val hinge = ReaderFoldState(
            hasVerticalHinge = true,
            hingeLeftPx = 1106,
            hingeRightPx = 1126,
            hingeWidthPx = 20,
        )
        val norm = ReaderAdaptivePolicy.normalizedHingeX(hinge, surfaceWidthPx = 2232)
        org.junit.jupiter.api.Assertions.assertEquals(0.5f, norm!!, 0.001f)
        org.junit.jupiter.api.Assertions.assertNull(
            ReaderAdaptivePolicy.normalizedHingeX(ReaderFoldState.Flat, surfaceWidthPx = 2232),
        )
    }
}
