package mihon.baselineprofile

import androidx.benchmark.macro.CompilationMode
import androidx.benchmark.macro.ExperimentalMetricApi
import androidx.benchmark.macro.FrameTimingMetric
import androidx.benchmark.macro.MemoryUsageMetric
import androidx.benchmark.macro.junit4.MacrobenchmarkRule
import androidx.test.internal.runner.junit4.AndroidJUnit4ClassRunner
import org.junit.Assume.assumeTrue
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Long reading-session stability benchmark.
 *
 * One measured iteration is 50 consecutive page turns. The test passing
 * means the session completed every turn with the reader still in the
 * foreground (no crash, no ejection to details/library); frame timing
 * shows whether turns stay smooth deep into a session and
 * MemoryUsageMetric Mode.Max shows peak memory over the session.
 *
 * Reading position persists between iterations, so seeded content needs
 * enough pages. Content assumptions: onboarding has been completed
 * beforehand, the library is seeded with at least one in-progress title, and
 * the seeded title needs at least ~150 pages across its chapters.
 */
@RunWith(AndroidJUnit4ClassRunner::class)
@OptIn(ExperimentalMetricApi::class)
class LongSessionBenchmarks {

    @get:Rule
    val rule = MacrobenchmarkRule()

    /**
     * Fifty consecutive page turns in one measured iteration.
     *
     * Reading position persists between iterations, so the seeded title
     * needs enough pages for three iterations; see the class KDoc.
     */
    @Test
    fun longReadingSessionStability() = rule.measureRepeated(
        packageName = TARGET_PACKAGE_NAME,
        metrics = listOf(FrameTimingMetric(), MemoryUsageMetric(MemoryUsageMetric.Mode.Max)),
        compilationMode = CompilationMode.Partial(),
        iterations = 3,
        setupBlock = {
            pressHome()
            startActivityAndWait()
            assumeTrue(!device.isOnboardingShowing())
            assumeTrue(device.openReader())
        },
        measureBlock = {
            repeat(50) { device.pageForward() }
            assertTrue("Reader lost during long session", device.isReaderShowing())
        }
    )
}
