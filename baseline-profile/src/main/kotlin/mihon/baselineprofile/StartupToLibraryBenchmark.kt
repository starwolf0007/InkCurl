package mihon.baselineprofile

import androidx.benchmark.macro.CompilationMode
import androidx.benchmark.macro.StartupMode
import androidx.benchmark.macro.StartupTimingMetric
import androidx.benchmark.macro.junit4.MacrobenchmarkRule
import androidx.test.internal.runner.junit4.AndroidJUnit4ClassRunner
import androidx.test.uiautomator.By
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Cold/warm/hot startup until the Library tab (or first-run Welcome) is on
 * screen. InkCurl does not call Activity.reportFullyDrawn(), so the measured
 * window waits for that first meaningful content instead of stopping at the
 * splash.
 *
 * The existing [AbstractStartupBenchmark] compilation-mode matrix is left
 * unchanged; this class is the reader-parity "startup to library" baseline.
 */
@RunWith(AndroidJUnit4ClassRunner::class)
class ColdStartupToLibraryBenchmark : AbstractStartupToLibraryBenchmark(StartupMode.COLD)

@RunWith(AndroidJUnit4ClassRunner::class)
class WarmStartupToLibraryBenchmark : AbstractStartupToLibraryBenchmark(StartupMode.WARM)

@RunWith(AndroidJUnit4ClassRunner::class)
class HotStartupToLibraryBenchmark : AbstractStartupToLibraryBenchmark(StartupMode.HOT)

abstract class AbstractStartupToLibraryBenchmark(private val startupMode: StartupMode) {
    @get:Rule
    val rule = MacrobenchmarkRule()

    @Test
    fun startupToLibrary() {
        rule.measureRepeated(
            packageName = TARGET_PACKAGE_NAME,
            metrics = listOf(StartupTimingMetric()),
            compilationMode = CompilationMode.Partial(),
            startupMode = startupMode,
            iterations = 8,
            setupBlock = {
                pressHome()
            },
            measureBlock = {
                startActivityAndWait()
                device.waitForAnchor(
                    By.desc("Library"),
                    By.text("Library"),
                    By.text("Welcome!"),
                    timeoutMs = 20_000,
                )
            },
        )
    }
}
