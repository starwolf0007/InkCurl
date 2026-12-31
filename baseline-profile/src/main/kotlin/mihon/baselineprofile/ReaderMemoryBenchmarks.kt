package mihon.baselineprofile

import androidx.benchmark.macro.CompilationMode
import androidx.benchmark.macro.ExperimentalMetricApi
import androidx.benchmark.macro.MemoryUsageMetric
import androidx.benchmark.macro.junit4.MacrobenchmarkRule
import androidx.test.internal.runner.junit4.AndroidJUnit4ClassRunner
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Peak process memory while reading the synthetic paged and webtoon chapters.
 *
 * [MemoryUsageMetric.Mode.Max] reports the peak sampled value over the
 * measured block. Compare like with like on the same physical device.
 */
@RunWith(AndroidJUnit4ClassRunner::class)
@OptIn(ExperimentalMetricApi::class)
class ReaderMemoryBenchmarks {

    @get:Rule
    val rule = MacrobenchmarkRule()

    @Test
    fun pagedReadingMemory() {
        rule.measureRepeated(
            packageName = TARGET_PACKAGE_NAME,
            metrics = listOf(
                MemoryUsageMetric(
                    MemoryUsageMetric.Mode.Max,
                    listOf(
                        MemoryUsageMetric.SubMetric.HeapSize,
                        MemoryUsageMetric.SubMetric.RssAnon,
                        MemoryUsageMetric.SubMetric.RssFile,
                        MemoryUsageMetric.SubMetric.RssShmem,
                    ),
                ),
            ),
            compilationMode = CompilationMode.Partial(),
            iterations = 3,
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

    @Test
    fun webtoonReadingMemory() {
        rule.measureRepeated(
            packageName = TARGET_PACKAGE_NAME,
            metrics = listOf(
                MemoryUsageMetric(
                    MemoryUsageMetric.Mode.Max,
                    listOf(
                        MemoryUsageMetric.SubMetric.HeapSize,
                        MemoryUsageMetric.SubMetric.RssAnon,
                    ),
                ),
            ),
            compilationMode = CompilationMode.Partial(),
            iterations = 3,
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
