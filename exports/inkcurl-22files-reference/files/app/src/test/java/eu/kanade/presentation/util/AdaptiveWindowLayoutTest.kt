package eu.kanade.presentation.util

import eu.kanade.domain.ui.model.TabletUiMode
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class AdaptiveWindowLayoutTest {

    @Test
    fun razrFoldOuterScreenUsesCompactSinglePaneWithTwoColumns() {
        val layout = AdaptiveWindowLayout.fromDimensions(
            widthDp = 360,
            heightDp = 780,
            foldPosture = FoldPosture.Flat,
            tabletUiMode = TabletUiMode.AUTOMATIC,
        )

        assertEquals(WindowWidthBand.Compact, layout.widthBand)
        assertTrue(layout.isNarrowOuter)
        assertFalse(layout.useNavigationRail)
        assertFalse(layout.supportsTwoPane)
        assertEquals(2, layout.libraryGridColumns(explicitUserColumns = null))
        assertEquals(12, layout.horizontalPaddingDp)
        assertEquals(112, layout.searchResultCardWidthDp)
    }

    @Test
    fun razrFoldUnfoldedInnerScreenUsesNavRailAndTwoPane() {
        val layout = AdaptiveWindowLayout.fromDimensions(
            widthDp = 780,
            heightDp = 820,
            foldPosture = FoldPosture.Flat,
            tabletUiMode = TabletUiMode.AUTOMATIC,
        )

        assertEquals(WindowWidthBand.Medium, layout.widthBand)
        assertFalse(layout.isNarrowOuter)
        assertTrue(layout.useNavigationRail)
        assertEquals(700, layout.contentWidthDp)
        assertTrue(layout.supportsTwoPane)
        assertEquals(4, layout.libraryGridColumns(explicitUserColumns = null))
        assertEquals(136, layout.searchResultCardWidthDp)
    }

    @Test
    fun razrFoldBookPostureWidensPaneGapForHinge() {
        val layout = AdaptiveWindowLayout.fromDimensions(
            widthDp = 740,
            heightDp = 800,
            foldPosture = FoldPosture.Book(hingeLeftDp = 362, hingeWidthDp = 16, isSeparating = true),
            tabletUiMode = TabletUiMode.AUTOMATIC,
        )

        assertTrue(layout.useNavigationRail)
        assertTrue(layout.supportsTwoPane)
        assertEquals(32, layout.paneGapDp)
    }

    @Test
    fun nxtpaperTabletLandscapeScalesColumnsWithoutStretching() {
        val layout = AdaptiveWindowLayout.fromDimensions(
            widthDp = 1200,
            heightDp = 800,
            foldPosture = FoldPosture.Flat,
            tabletUiMode = TabletUiMode.AUTOMATIC,
        )

        assertEquals(WindowWidthBand.Expanded, layout.widthBand)
        assertTrue(layout.useNavigationRail)
        assertTrue(layout.supportsTwoPane)
        assertEquals(5, layout.libraryGridColumns(explicitUserColumns = null))
        assertEquals(28, layout.horizontalPaddingDp)
        assertEquals(148, layout.searchResultCardWidthDp)
    }

    @Test
    fun splitScreenResizeDropsBackToCompactGracefully() {
        val layout = AdaptiveWindowLayout.fromDimensions(
            widthDp = 420,
            heightDp = 800,
            foldPosture = FoldPosture.Flat,
            tabletUiMode = TabletUiMode.AUTOMATIC,
        )

        assertEquals(WindowWidthBand.Compact, layout.widthBand)
        assertFalse(layout.useNavigationRail)
        assertFalse(layout.supportsTwoPane)
        assertEquals(2, layout.libraryGridColumns(explicitUserColumns = null))
    }

    @Test
    fun tabletUiModePreferencesAreRespectedLive() {
        val forcedNever = AdaptiveWindowLayout.fromDimensions(
            widthDp = 1100,
            heightDp = 800,
            tabletUiMode = TabletUiMode.NEVER,
        )
        assertFalse(forcedNever.useNavigationRail)

        val forcedAlways = AdaptiveWindowLayout.fromDimensions(
            widthDp = 360,
            heightDp = 780,
            tabletUiMode = TabletUiMode.ALWAYS,
        )
        assertTrue(forcedAlways.useNavigationRail)

        val landscapeOnlyPortrait = AdaptiveWindowLayout.fromDimensions(
            widthDp = 780,
            heightDp = 1020,
            tabletUiMode = TabletUiMode.LANDSCAPE,
        )
        assertFalse(landscapeOnlyPortrait.useNavigationRail)

        val landscapeOnlyLandscape = AdaptiveWindowLayout.fromDimensions(
            widthDp = 900,
            heightDp = 640,
            tabletUiMode = TabletUiMode.LANDSCAPE,
        )
        assertTrue(landscapeOnlyLandscape.useNavigationRail)
    }

    @Test
    fun explicitUserColumnsOverrideIsHonoredAndClamped() {
        val layout = AdaptiveWindowLayout.fromDimensions(widthDp = 1080, heightDp = 800)

        assertEquals(3, layout.libraryGridColumns(explicitUserColumns = 3))
        assertEquals(2, layout.libraryGridColumns(explicitUserColumns = 1))
        assertEquals(8, layout.libraryGridColumns(explicitUserColumns = 20))
    }
}
