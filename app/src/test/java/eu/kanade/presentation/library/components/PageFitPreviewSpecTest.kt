package eu.kanade.presentation.library.components

import androidx.compose.ui.layout.ContentScale
import eu.kanade.tachiyomi.ui.reader.setting.ReaderPreferences
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test

class PageFitPreviewSpecTest {

    @Test
    fun `fit screen maps to ContentScale Fit without smart fit slider`() {
        val spec = computePageFitPreviewSpec(
            scaleType = 1,
            smartFitFillPercent = 80,
            trimMode = ReaderPreferences.TrimMode.SAFE,
        )
        spec.scaleType shouldBe 1
        spec.contentScale shouldBe ContentScale.Fit
        spec.heightFraction shouldBe 1f
        spec.trimPaddingDp shouldBe 5
        spec.showsSmartFitSlider shouldBe false
    }

    @Test
    fun `stretch maps to FillBounds and aggressive trim uses zero padding`() {
        val spec = computePageFitPreviewSpec(
            scaleType = 2,
            smartFitFillPercent = 80,
            trimMode = ReaderPreferences.TrimMode.AGGRESSIVE,
        )
        spec.contentScale shouldBe ContentScale.FillBounds
        spec.trimPaddingDp shouldBe 0
        spec.showsSmartFitSlider shouldBe false
    }

    @Test
    fun `smart fit enables slider and clamps fill percentage between 60 and 100`() {
        val low = computePageFitPreviewSpec(
            scaleType = 6,
            smartFitFillPercent = 20,
            trimMode = ReaderPreferences.TrimMode.OFF,
        )
        low.showsSmartFitSlider shouldBe true
        low.heightFraction shouldBe 0.60f
        low.trimPaddingDp shouldBe 12

        val high = computePageFitPreviewSpec(
            scaleType = 6,
            smartFitFillPercent = 140,
            trimMode = ReaderPreferences.TrimMode.SAFE,
        )
        high.heightFraction shouldBe 1.0f
    }

    @Test
    fun `out of range scaleType clamps to valid ImageScaleType bounds`() {
        val under = computePageFitPreviewSpec(0, 80, ReaderPreferences.TrimMode.SAFE)
        val over = computePageFitPreviewSpec(99, 85, ReaderPreferences.TrimMode.SAFE)

        under.scaleType shouldBe 1
        over.scaleType shouldBe 6
        over.showsSmartFitSlider shouldBe true
    }
}
