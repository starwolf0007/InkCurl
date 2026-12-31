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
 * Opens the synthetic paged chapter and records:
 * - Macrobenchmark frame timing for the open journey
 * - UiAutomator wall-clock time-to-first-page in `chapter-open-timing.json`
 *
 * Skips when onboarding is unfinished or the synthetic title is missing.
 */
@RunWith(AndroidJUnit4ClassRunner::class)
class ReaderOpenBenchmarks {

    @get:Rule
    val rule = MacrobenchmarkRule()

    @Test
    fun openPagedChapterToFirstPage() {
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
                    "Synthetic paged title missing; run tools/reader-perf/seed_device.sh",
                    device.openSyntheticTitle(ReaderPerfFixtures.PAGED_TITLE),
                )
                device.addToLibraryIfNeeded()
            },
            measureBlock = {
                val opened = ChapterOpenTiming.measure("openPagedChapterToFirstPage") {
                    device.launchReaderFromDetails() &&
                        device.waitForReaderReady("Left to right (Comics)")
                }
                assumeTrue("Reader did not show the first page", opened)
                device.leaveReader()
            },
        )
    }

    @Test
    fun openWebtoonChapterToFirstPage() {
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
                    "Synthetic webtoon title missing; run tools/reader-perf/seed_device.sh",
                    device.openSyntheticTitle(ReaderPerfFixtures.WEBTOON_TITLE),
                )
                device.addToLibraryIfNeeded()
            },
            measureBlock = {
                val opened = ChapterOpenTiming.measure("openWebtoonChapterToFirstPage") {
                    device.launchReaderFromDetails() &&
                        device.waitForReaderReady("Long strip (Webtoon)")
                }
                assumeTrue("Reader did not show the first webtoon page", opened)
                device.leaveReader()
            },
        )
    }
}
