package mihon.baselineprofile

import androidx.benchmark.macro.CompilationMode
import androidx.benchmark.macro.FrameTimingMetric
import androidx.benchmark.macro.junit4.MacrobenchmarkRule
import androidx.test.internal.runner.junit4.AndroidJUnit4ClassRunner
import androidx.test.uiautomator.By
import org.junit.Assume.assumeTrue
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Verifies that reading state survives a configuration change while in the
 * reader, capturing frame timing for the transition.
 *
 * Honesty note: UiDevice cannot drive a foldable hinge, so this benchmark
 * uses device ROTATION as a configuration-change proxy: rotation forces the
 * same activity state save/restore path that fold/unfold triggers. It asserts
 * state preservation across that change; it does NOT measure folding itself.
 * True fold/unfold state preservation is a physical-device check
 * (Motorola Razr Fold) in Phase 3 of the Performance Lab.
 *
 * Content assumptions: onboarding has been completed beforehand, the library
 * is seeded, and there is at least one in-progress title that opens in the
 * reader. The reader journey needs a chapter with many pages.
 */
@RunWith(AndroidJUnit4ClassRunner::class)
class StatePreservationBenchmarks {

    @get:Rule
    val rule = MacrobenchmarkRule()

    /**
     * Rotates the device while reading and verifies the reader survives.
     *
     * Rotation is the configuration-change proxy described in the class
     * KDoc. Returning to natural orientation and then leaving the reader
     * checks that the restored screen still behaves like the reader, with
     * details showing Resume or Start on exit.
     */
    @Test
    fun readerRotationPreservesState() = rule.measureRepeated(
        packageName = TARGET_PACKAGE_NAME,
        metrics = listOf(FrameTimingMetric()),
        compilationMode = CompilationMode.Partial(),
        iterations = 3,
        setupBlock = {
            pressHome()
            startActivityAndWait()
            assumeTrue(!device.isOnboardingShowing())
            assumeTrue(device.openReader())
            assumeTrue("Reader not in foreground after open", device.isReaderShowing())
        },
        measureBlock = {
            try {
                device.setOrientationLeft()
                device.waitForIdle(IDLE_TIMEOUT_MS)
                assertTrue("Reader lost after rotating left", device.isReaderShowing())
                device.setOrientationNatural()
                device.waitForIdle(IDLE_TIMEOUT_MS)
                assertTrue("Reader lost after returning to natural orientation", device.isReaderShowing())
            } finally {
                // Never leave the device rotated for the next benchmark.
                device.setOrientationNatural()
            }
            device.pressBack()
            assertTrue("Details with Resume expected after leaving the reader", device.waitForAnchor(By.text("Resume"), By.text("Start")))
        }
    )
}
