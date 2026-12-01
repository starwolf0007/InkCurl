package app.inkcurl.designlab

import app.inkcurl.designlab.adaptive.AdaptiveLabLayout
import app.inkcurl.designlab.adaptive.FoldPosture
import app.inkcurl.designlab.adaptive.HardwarePreset
import app.inkcurl.designlab.adaptive.TabletUiMode
import app.inkcurl.designlab.adaptive.WindowWidthBand
import app.inkcurl.designlab.model.SampleLabCatalog
import app.inkcurl.designlab.model.StoryMedium
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AdaptiveLabLayoutTest {

    @Test
    fun razrFoldOuterUsesCompactSinglePaneWithTwoColumns() {
        val layout = AdaptiveLabLayout.calculate(
            widthDp = HardwarePreset.RazrFoldOuter.simulatedWidthDp!!,
            heightDp = HardwarePreset.RazrFoldOuter.simulatedHeightDp!!,
        )
        assertEquals(WindowWidthBand.Compact, layout.widthBand)
        assertFalse(layout.useNavRail)
        assertFalse(layout.useTwoPane)
        assertEquals(2, layout.libraryGridColumns())
    }

    @Test
    fun razrFoldInnerBookUsesNavRailTwoPaneAndHingeSafeGap() {
        val preset = HardwarePreset.RazrFoldInnerBook
        val layout = AdaptiveLabLayout.calculate(
            widthDp = preset.simulatedWidthDp!!,
            heightDp = preset.simulatedHeightDp!!,
            posture = preset.posture,
            hingeWidthDp = preset.hingeWidthDp,
        )
        assertEquals(WindowWidthBand.Medium, layout.widthBand)
        assertEquals(FoldPosture.Book, layout.posture)
        assertTrue(layout.useNavRail)
        assertTrue(layout.useTwoPane)
        assertTrue("Pane gap should exceed hinge width", layout.paneGapDp >= preset.hingeWidthDp + 12)
        assertEquals(4, layout.libraryGridColumns())
    }

    @Test
    fun nxtpaperTabletLandscapeScalesToFiveNaturalColumns() {
        val preset = HardwarePreset.NxtpaperTablet
        val layout = AdaptiveLabLayout.calculate(
            widthDp = preset.simulatedWidthDp!!,
            heightDp = preset.simulatedHeightDp!!,
        )
        assertEquals(WindowWidthBand.Expanded, layout.widthBand)
        assertTrue(layout.useNavRail)
        assertTrue(layout.useTwoPane)
        assertEquals(5, layout.libraryGridColumns())
    }

    @Test
    fun splitScreenDowngradesCleanlyToCompactSinglePane() {
        val preset = HardwarePreset.SplitScreen
        val layout = AdaptiveLabLayout.calculate(
            widthDp = preset.simulatedWidthDp!!,
            heightDp = preset.simulatedHeightDp!!,
        )
        assertEquals(WindowWidthBand.Compact, layout.widthBand)
        assertFalse(layout.useNavRail)
        assertFalse(layout.useTwoPane)
        assertEquals(2, layout.libraryGridColumns())
    }

    @Test
    fun tabletUiModePreferenceAndColumnOverridesAreRespected() {
        val forcedRailOnPhone = AdaptiveLabLayout.calculate(
            widthDp = 360,
            heightDp = 780,
            tabletUiMode = TabletUiMode.Always,
        )
        assertTrue(forcedRailOnPhone.useNavRail)

        val forcedBottomBarOnTablet = AdaptiveLabLayout.calculate(
            widthDp = 1140,
            heightDp = 760,
            tabletUiMode = TabletUiMode.Never,
        )
        assertFalse(forcedBottomBarOnTablet.useNavRail)
        assertEquals(3, forcedBottomBarOnTablet.libraryGridColumns(explicitOverride = 3))
        assertEquals(6, forcedBottomBarOnTablet.libraryGridColumns(explicitOverride = 12))
    }

    @Test
    fun sampleCatalogCoversVaryingAspectRatiosAndClearSampleLabeling() {
        val stories = SampleLabCatalog.initialStories
        assertTrue(stories.all { it.title.contains("(Sample)") })
        assertTrue(stories.any { it.aspectRatio < 0.62f }) // Tall strip
        assertTrue(stories.any { it.aspectRatio > 1.1f }) // Landscape monograph
        assertTrue(stories.any { it.medium == StoryMedium.Manga })
        assertTrue(stories.any { it.medium == StoryMedium.Comics })
        assertTrue(stories.any { !it.isKept }) // Discovery unkept titles available to Keep
    }
}
