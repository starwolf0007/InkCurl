package mihon.baselineprofile

import androidx.benchmark.macro.CompilationMode
import androidx.benchmark.macro.FrameTimingMetric
import androidx.benchmark.macro.junit4.MacrobenchmarkRule
import androidx.test.internal.runner.junit4.AndroidJUnit4ClassRunner
import org.junit.Assume
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Reader responsiveness measured as frame timing during page turns and
 * chapter transitions.
 *
 * Frame duration / overrun during a turn is the responsiveness signal:
 * a turn that stays within the frame budget feels immediate, while
 * overrun shows up as visible jank. Bubble Zoom is a baseline-profile
 * journey, not benchmarked here.
 *
 * Content assumptions: onboarding has been completed beforehand; the
 * library is seeded with content and at least one in-progress title
 * exists so the reader can be reached. For reader tests, a seeded
 * chapter with at least ~60 pages is required so page turns stay
 * in-chapter. On an empty install every test skips via Assume rather
 * than producing garbage numbers.
 */
@RunWith(AndroidJUnit4ClassRunner::class)
class ReaderBenchmarks {

    @get:Rule
    val rule = MacrobenchmarkRule()

    /**
     * Measures frame timing over repeated in-chapter page turns.
     */
    @Test
    fun pageTurnFrameTiming() {
        rule.measureRepeated(
            packageName = TARGET_PACKAGE_NAME,
            metrics = listOf(FrameTimingMetric()),
            compilationMode = CompilationMode.Partial(),
            iterations = 5,
            setupBlock = {
                pressHome()
                startActivityAndWait()
                Assume.assumeTrue("Onboarding not completed", !device.isOnboardingShowing())
                Assume.assumeTrue("Seeded in-progress title required", device.openReader())
            },
            measureBlock = {
                repeat(10) { device.pageForward() }
            },
        )
    }

    /**
     * Measures frame timing during a chapter transition to the next chapter.
     */
    @Test
    fun chapterTransitionFrameTiming() {
        rule.measureRepeated(
            packageName = TARGET_PACKAGE_NAME,
            metrics = listOf(FrameTimingMetric()),
            compilationMode = CompilationMode.Partial(),
            iterations = 5,
            setupBlock = {
                pressHome()
                startActivityAndWait()
                Assume.assumeTrue("Onboarding not completed", !device.isOnboardingShowing())
                Assume.assumeTrue("Seeded in-progress title required", device.openReader())
            },
            measureBlock = {
                device.nextChapter()
            },
        )
    }
}
