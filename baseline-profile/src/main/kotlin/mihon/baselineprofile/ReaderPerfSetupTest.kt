package mihon.baselineprofile

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.UiDevice
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * One-shot device setup: finish onboarding if the stock folder picker can be
 * driven, then confirm the synthetic titles are visible in Local source.
 *
 * Push fixtures first with `tools/reader-perf/seed_device.sh`. If the folder
 * picker cannot be automated, complete onboarding by hand and re-run.
 */
@RunWith(AndroidJUnit4::class)
class ReaderPerfSetupTest {

    @Test
    fun prepareSyntheticLibrary() {
        val device = UiDevice.getInstance(InstrumentationRegistry.getInstrumentation())
        device.pressHome()
        device.executeShellCommand("monkey -p $TARGET_PACKAGE_NAME -c android.intent.category.LAUNCHER 1")
        device.waitForIdle(IDLE_TIMEOUT_MS)

        assumeTrue(
            "Complete onboarding by hand, choosing a folder that contains local/<synthetic titles>",
            device.completeOnboardingIfNeeded(),
        )
        assumeTrue(
            "Paged synthetic title not found. Seed with tools/reader-perf/seed_device.sh",
            device.openSyntheticTitle(ReaderPerfFixtures.PAGED_TITLE),
        )
        device.addToLibraryIfNeeded()
        device.pressBack()
        assumeTrue(
            "Webtoon synthetic title not found. Seed with tools/reader-perf/seed_device.sh",
            device.openSyntheticTitle(ReaderPerfFixtures.WEBTOON_TITLE),
        )
        device.addToLibraryIfNeeded()
    }
}
