package eu.kanade.presentation.library.components

import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.parallel.Execution
import org.junit.jupiter.api.parallel.ExecutionMode

@Execution(ExecutionMode.CONCURRENT)
class SeriesDetailBannerTest {

    @Test
    fun `Unknown aspect falls back to the equal split`() {
        bannerCoverWidthDp(bannerWidthDp = 400f, bannerHeightDp = 196f, learnedAspect = null) shouldBe null
        bannerCoverWidthDp(bannerWidthDp = 400f, bannerHeightDp = 196f, learnedAspect = 0f) shouldBe null
        bannerCoverWidthDp(bannerWidthDp = 400f, bannerHeightDp = 196f, learnedAspect = -1f) shouldBe null
    }

    @Test
    fun `Typical portrait cover takes its true width at banner height`() {
        // 0.7 aspect (a standard manga cover) at 196dp tall -> 137.2dp wide.
        bannerCoverWidthDp(bannerWidthDp = 400f, bannerHeightDp = 196f, learnedAspect = 0.7f) shouldBe 137.2f
    }

    @Test
    fun `Very wide covers are capped at fifty five percent of the banner`() {
        // A 2.0 aspect banner/spread would want 392dp; the cap leaves room for text.
        bannerCoverWidthDp(bannerWidthDp = 400f, bannerHeightDp = 196f, learnedAspect = 2.0f) shouldBe 220f
    }
}
