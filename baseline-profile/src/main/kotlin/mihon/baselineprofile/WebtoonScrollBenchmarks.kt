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
 * Frame timing / jank while scrolling the synthetic long-strip chapter.
 */
@RunWith(AndroidJUnit4ClassRunner::class)
class WebtoonScrollBenchmarks {

    @get:Rule
    val rule = MacrobenchmarkRule()

    @Test
    fun webtoonScrollFrameTiming() {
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
                    "Could not open synthetic webtoon reader",
                    device.openSyntheticReader(
                        ReaderPerfFixtures.WEBTOON_TITLE,
                        "Long strip (Webtoon)",
                    ),
                )
            },
            measureBlock = {
                repeat(8) { device.scrollWebtoonForward() }
            },
        )
    }
}
