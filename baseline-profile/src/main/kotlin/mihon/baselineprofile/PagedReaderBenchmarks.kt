package mihon.baselineprofile

import androidx.benchmark.macro.CompilationMode
import androidx.benchmark.macro.FrameTimingMetric
import androidx.benchmark.macro.junit4.MacrobenchmarkRule
import androidx.test.internal.runner.junit4.AndroidJUnit4ClassRunner
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Frame timing while turning pages in the synthetic paged chapter.
 *
 * Default installs use the high-quality (WebGPU) renderer. These numbers
 * therefore describe whatever renderer the device actually opens. Subjective
 * page-curl feel is a physical-device check and is not measured here.
 */
@RunWith(AndroidJUnit4ClassRunner::class)
class PagedReaderBenchmarks {

    @get:Rule
    val rule = MacrobenchmarkRule()

    @Test
    fun pagedPageTurnFrameTiming() {
        rule.measureRepeated(
            packageName = TARGET_PACKAGE_NAME,
            metrics = listOf(FrameTimingMetric()),
            compilationMode = CompilationMode.Partial(),
            iterations = 5,
            setupBlock = {
                pressHome()
                startActivityAndWait()
                assumeTrue("Onboarding not completed", device.completeOnboardingIfNeeded())
                assumeTrue(
                    "Could not open synthetic paged reader",
                    device.openSyntheticReader(
                        ReaderPerfFixtures.PAGED_TITLE,
                        "Left to right (Comics)",
                    ),
                )
            },
            measureBlock = {
                repeat(10) { device.pageForwardLtr() }
            },
        )
    }
}
