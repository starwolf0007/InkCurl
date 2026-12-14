package mihon.baselineprofile

import androidx.benchmark.macro.CompilationMode
import androidx.benchmark.macro.FrameTimingMetric
import androidx.benchmark.macro.junit4.MacrobenchmarkRule
import androidx.test.internal.runner.junit4.AndroidJUnit4ClassRunner
import androidx.test.uiautomator.By
import org.junit.Assume
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Frame timing for library interactions.
 *
 * Scrolling the grid is also the cover-loading measurement:
 * covers are decoded and bound as they scroll into view. Frame timing
 * during the scroll therefore captures cover decode/bind work along
 * with scroll smoothness, and paging the Shelf deck loads more covers.
 *
 * Content assumptions: onboarding has been completed beforehand; the
 * library is seeded with content; and at least one in-progress title
 * exists so the Shelf Continue Reading deck is present. On an empty
 * install every test skips via Assume rather than producing garbage
 * numbers.
 *
 * Run on a physical device; results are exported by the macrobenchmark harness as JSON.
 */
@RunWith(AndroidJUnit4ClassRunner::class)
class LibraryBenchmarks {

    @get:Rule
    val rule = MacrobenchmarkRule()

    /**
     * Measures frame timing while scrolling the library grid, which also
     * decodes and binds covers as they scroll into view.
     */
    @Test
    fun gridScrollCoverLoadingFrameTiming() {
        rule.measureRepeated(
            packageName = TARGET_PACKAGE_NAME,
            metrics = listOf(FrameTimingMetric()),
            compilationMode = CompilationMode.Partial(),
            iterations = 5,
            setupBlock = {
                pressHome()
                startActivityAndWait()
                Assume.assumeTrue("Onboarding not completed", !device.isOnboardingShowing())
                Assume.assumeTrue("Library tab not reachable", device.goToTab("Library"))
                // Ensure grid mode so the scroll measures cover loading; harmless if already active.
                device.waitAndClick(By.text("Grid"))
            },
            measureBlock = {
                repeat(3) { device.scrollPage(up = true) }
                repeat(2) { device.scrollPage(up = false) }
            },
        )
    }

    /**
     * Measures frame timing while paging the Shelf Continue Reading deck
     * and scrolling the library, as further deck covers load.
     */
    @Test
    fun shelfDeckCoverLoadingFrameTiming() {
        rule.measureRepeated(
            packageName = TARGET_PACKAGE_NAME,
            metrics = listOf(FrameTimingMetric()),
            compilationMode = CompilationMode.Partial(),
            iterations = 5,
            setupBlock = {
                pressHome()
                startActivityAndWait()
                Assume.assumeTrue("Onboarding not completed", !device.isOnboardingShowing())
                Assume.assumeTrue("Library tab not reachable", device.goToTab("Library"))
                Assume.assumeTrue("Shelf toggle missing", device.waitAndClick(By.text("Shelf")))
                Assume.assumeTrue(
                    "Continue Reading deck is empty",
                    device.awaitObject(By.descContains("Open "), SHORT_TIMEOUT_MS) != null,
                )
            },
            measureBlock = {
                repeat(4) { device.swipeDeck() }
                device.scrollPage(up = true)
                device.scrollPage(up = false)
            },
        )
    }
}
