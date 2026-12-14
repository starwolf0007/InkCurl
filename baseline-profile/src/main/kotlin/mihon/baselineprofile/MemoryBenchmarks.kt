package mihon.baselineprofile

import androidx.benchmark.macro.CompilationMode
import androidx.benchmark.macro.ExperimentalMetricApi
import androidx.benchmark.macro.MemoryUsageMetric
import androidx.benchmark.macro.StartupMode
import androidx.benchmark.macro.junit4.MacrobenchmarkRule
import androidx.test.internal.runner.junit4.AndroidJUnit4ClassRunner
import androidx.test.uiautomator.By
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Peak-memory macrobenchmarks for InkCurl.
 *
 * These tests measure peak process memory (MemoryUsageMetric Mode.Max)
 * for startup, library scrolling, and reader page turns. Mode.Max reports
 * the peak sampled value over the measured block, so a single allocation
 * spike during the block is reflected in the result.
 *
 * Memory numbers only make sense on a physical device with the seeded library,
 * so results from an unseeded install or an emulator should not be compared
 * against physical-device numbers.
 *
 * Content assumptions: onboarding has been completed beforehand, the library
 * is seeded, and there is at least one in-progress title for the reader
 * journey. The reader test needs a chapter with many pages so that page
 * turns stay in the reader across iterations.
 */
@RunWith(AndroidJUnit4ClassRunner::class)
@OptIn(ExperimentalMetricApi::class)
class MemoryBenchmarks {

    @get:Rule
    val rule = MacrobenchmarkRule()

    /**
     * Cold-start peak memory.
     *
     * The anchor wait inside the measured block keeps the peak window open
     * until the library (or first-run onboarding) is actually on screen,
     * rather than stopping at activity launch.
     */
    @Test
    fun startupMemory() = rule.measureRepeated(
        packageName = TARGET_PACKAGE_NAME,
        metrics = listOf(MemoryUsageMetric(MemoryUsageMetric.Mode.Max)),
        compilationMode = CompilationMode.Partial(),
        startupMode = StartupMode.COLD,
        iterations = 5,
        setupBlock = { pressHome() },
        measureBlock = {
            startActivityAndWait()
            device.waitForAnchor(By.desc("Library"), By.text("Welcome!"))
        }
    )

    /**
     * Peak memory while scrolling the seeded library grid.
     *
     * Heap and RSS sub-metrics show where the peak comes from instead of
     * reporting only a total. Assumes onboarding is complete and the
     * library tab and Grid view are reachable; otherwise the test skips.
     */
    @Test
    fun libraryScrollMemory() = rule.measureRepeated(
        packageName = TARGET_PACKAGE_NAME,
        metrics = listOf(
            MemoryUsageMetric(
                MemoryUsageMetric.Mode.Max,
                listOf(
                    MemoryUsageMetric.SubMetric.HeapSize,
                    MemoryUsageMetric.SubMetric.RssAnon,
                    MemoryUsageMetric.SubMetric.RssFile,
                    MemoryUsageMetric.SubMetric.RssShmem
                )
            )
        ),
        compilationMode = CompilationMode.Partial(),
        iterations = 3,
        setupBlock = {
            pressHome()
            startActivityAndWait()
            assumeTrue(!device.isOnboardingShowing())
            assumeTrue(device.goToTab("Library"))
            device.waitAndClick(By.text("Grid"))
        },
        measureBlock = {
            repeat(3) { device.scrollPage(up = true) }
            repeat(2) { device.scrollPage(up = false) }
        }
    )

    /**
     * Peak memory while turning reader pages.
     *
     * Assumes onboarding is complete and an in-progress title can be opened
     * in the reader from the seeded library; otherwise the test skips.
     */
    @Test
    fun readerPageTurnMemory() = rule.measureRepeated(
        packageName = TARGET_PACKAGE_NAME,
        metrics = listOf(MemoryUsageMetric(MemoryUsageMetric.Mode.Max)),
        compilationMode = CompilationMode.Partial(),
        iterations = 3,
        setupBlock = {
            pressHome()
            startActivityAndWait()
            assumeTrue(!device.isOnboardingShowing())
            assumeTrue(device.openReader())
        },
        measureBlock = {
            repeat(10) { device.pageForward() }
        }
    )
}
