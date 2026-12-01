package tachiyomi.presentation.core.components.adaptive

import androidx.compose.ui.unit.DpRect
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class InkCurlWindowStateTest {

    @Test
    fun `compact foldable cover screen resolves to compact single pane`() {
        val state = InkCurlWindowState.resolve(
            windowSize = DpSize(390.dp, 880.dp),
            tabletLayoutOverride = TabletLayoutOverride.AUTOMATIC,
        )

        assertEquals(WindowWidthClass.COMPACT, state.widthClass)
        assertFalse(state.useExpandedLayout)
        assertFalse(state.canShowTwoPane)
        assertFalse(state.hasVerticalHinge)
        assertEquals(148.dp, state.continueReadingCardWidth)
    }

    @Test
    fun `unfolded foldable with vertical hinge resolves to expanded hinge-aware two pane`() {
        val state = InkCurlWindowState.resolve(
            windowSize = DpSize(840.dp, 915.dp),
            posture = FoldPosture.BOOK,
            hingeBoundsInWindow = DpRect(
                left = 416.dp,
                top = 0.dp,
                right = 424.dp,
                bottom = 915.dp,
            ),
            isSeparatingHinge = true,
            tabletLayoutOverride = TabletLayoutOverride.AUTOMATIC,
        )

        assertEquals(WindowWidthClass.EXPANDED, state.widthClass)
        assertTrue(state.useExpandedLayout)
        assertTrue(state.canShowTwoPane)
        assertTrue(state.hasVerticalHinge)
        assertEquals(184.dp, state.continueReadingCardWidth)
    }

    @Test
    fun `split screen narrow pane collapses two pane even when tablet override is ALWAYS`() {
        val state = InkCurlWindowState.resolve(
            windowSize = DpSize(420.dp, 900.dp),
            tabletLayoutOverride = TabletLayoutOverride.ALWAYS,
        )

        assertEquals(WindowWidthClass.COMPACT, state.widthClass)
        assertTrue(state.useExpandedLayout)
        assertFalse(state.canShowTwoPane)
    }

    @Test
    fun `tablet override NEVER disables expanded and two pane layouts on wide tablet`() {
        val state = InkCurlWindowState.resolve(
            windowSize = DpSize(1100.dp, 800.dp),
            tabletLayoutOverride = TabletLayoutOverride.NEVER,
        )

        assertEquals(WindowWidthClass.EXPANDED, state.widthClass)
        assertFalse(state.useExpandedLayout)
        assertFalse(state.canShowTwoPane)
    }

    @Test
    fun `tablet override LANDSCAPE enables two pane only in landscape`() {
        val portrait = InkCurlWindowState.resolve(
            windowSize = DpSize(720.dp, 960.dp),
            tabletLayoutOverride = TabletLayoutOverride.LANDSCAPE,
        )
        val landscape = InkCurlWindowState.resolve(
            windowSize = DpSize(960.dp, 720.dp),
            tabletLayoutOverride = TabletLayoutOverride.LANDSCAPE,
        )

        assertFalse(portrait.canShowTwoPane)
        assertTrue(landscape.canShowTwoPane)
    }

    @Test
    fun `adaptive grid math computes columns from live width and honors user override`() {
        assertEquals(2, AdaptiveGridMath.computeColumns(availableWidthDp = 360f))
        assertEquals(4, AdaptiveGridMath.computeColumns(availableWidthDp = 640f))
        assertEquals(5, AdaptiveGridMath.computeColumns(availableWidthDp = 800f))
        assertEquals(6, AdaptiveGridMath.computeColumns(availableWidthDp = 1100f))
        assertEquals(3, AdaptiveGridMath.computeColumns(availableWidthDp = 1100f, preferredColumns = 3))
    }
}
