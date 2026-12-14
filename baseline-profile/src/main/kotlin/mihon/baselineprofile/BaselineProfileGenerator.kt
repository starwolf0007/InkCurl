package mihon.baselineprofile

import androidx.benchmark.macro.junit4.BaselineProfileRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.LargeTest
import androidx.test.uiautomator.By
import androidx.test.uiautomator.BySelector
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.UiObject2
import androidx.test.uiautomator.Until
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Baseline profile generation for InkCurl.
 *
 * Content assumptions (seeded before generation; the generator cannot seed
 * content itself):
 * - First-run onboarding has been completed beforehand. A fresh install shows
 *   an onboarding flow ("Welcome!") whose storage-folder step needs the system
 *   file picker, which this generator cannot drive — journeys that find it end
 *   quietly after startup.
 * - At least one library entry with at least two readable chapters for the
 *   reader journeys (launch, resume, chapter transitions, Bubble Zoom).
 * - At least one in-progress title, so the Library Shelf "Continue Reading"
 *   deck and the "Resume" paths exist.
 * - Bubble Zoom's overlay additionally needs a page containing a detectable
 *   speech bubble; the double-tap gesture is exercised either way.
 * - On an empty install the content journeys no-op by design: every
 *   content-dependent step is guarded and ends the journey quietly instead of
 *   failing generation.
 *
 * Selector notes: the app is Jetpack Compose and exposes no view resource IDs
 * and no test tags, so selectors are content descriptions and visible text
 * taken from the app's string resources. The fourth bottom-nav destination is
 * labelled "New Stories" (renamed from "Browse"; "Browse" now only exists as
 * a sub-tab inside that screen). The default navigation chrome is the Thumb
 * Deck, which only carries Library / Search / Resume plus a "Show full
 * navigation" expand button — [goToTab] handles revealing the full tab bar.
 *
 * The shipped profiles under app/src/main/baselineProfiles are generated
 * artifacts; regenerate them with :app:generateBaselineProfile instead of
 * editing them by hand.
 */
@RunWith(AndroidJUnit4::class)
@LargeTest
class BaselineProfileGenerator {

    @get:Rule
    val rule = BaselineProfileRule()

    @Test
    fun startupCold() {
        rule.collect(TARGET_PACKAGE_NAME) {
            pressHome()
            startActivityAndWait()
            // First start inside the collect block: this is the cold-start
            // capture. If onboarding is showing, startup paths are already
            // recorded and there is nothing further this journey can drive.
            device.waitForAnchor(By.desc("Library"), By.text("Welcome!"))
            device.waitForIdle(IDLE_TIMEOUT_MS)
        }
    }

    @Test
    fun startupWarm() {
        rule.collect(TARGET_PACKAGE_NAME) {
            pressHome()
            startActivityAndWait()
            device.waitForAnchor(By.desc("Library"), By.text("Welcome!"))
            pressHome()
            // Second start with the process already alive: the warm-start path.
            startActivityAndWait()
            device.waitForAnchor(By.desc("Library"))
            device.waitForIdle(IDLE_TIMEOUT_MS)
        }
    }

    @Test
    fun libraryOpenAndScroll() {
        rule.collect(TARGET_PACKAGE_NAME) {
            pressHome()
            startActivityAndWait()
            if (device.isOnboardingShowing()) return@collect
            device.goToTab("Library")
            device.waitForAnchor(By.text("Grid"), By.text("Shelf"))
            repeat(3) {
                device.scrollPage(up = true)
            }
            repeat(2) {
                device.scrollPage(up = false)
            }
        }
    }

    @Test
    fun shelfNavigation() {
        rule.collect(TARGET_PACKAGE_NAME) {
            pressHome()
            startActivityAndWait()
            if (device.isOnboardingShowing()) return@collect
            device.goToTab("Library")
            if (!device.waitAndClick(By.text("Shelf"))) return@collect
            device.waitForIdle(IDLE_TIMEOUT_MS)
            // Swipe across the Continue Reading deck if it is present.
            if (device.awaitObject(By.descContains("Open "), SHORT_TIMEOUT_MS) != null) {
                device.swipe(
                    (device.displayWidth * 0.7).toInt(),
                    device.displayHeight / 2,
                    (device.displayWidth * 0.3).toInt(),
                    device.displayHeight / 2,
                    SWIPE_STEPS,
                )
                device.waitForIdle(IDLE_TIMEOUT_MS)
            }
            device.waitAndClick(By.text("Grid"))
            device.waitForIdle(IDLE_TIMEOUT_MS)
        }
    }

    @Test
    fun mangaDetails() {
        rule.collect(TARGET_PACKAGE_NAME) {
            pressHome()
            startActivityAndWait()
            if (device.isOnboardingShowing()) return@collect
            if (!device.openMangaDetails()) return@collect
            device.pressBack()
            device.waitForIdle(IDLE_TIMEOUT_MS)
        }
    }

    @Test
    fun readerLaunchAndResume() {
        rule.collect(TARGET_PACKAGE_NAME) {
            pressHome()
            startActivityAndWait()
            if (device.isOnboardingShowing()) return@collect
            if (!device.openReader()) return@collect
            // Turn two pages forward (right-edge taps).
            device.click((device.displayWidth * 0.9).toInt(), device.displayHeight / 2)
            device.click((device.displayWidth * 0.9).toInt(), device.displayHeight / 2)
            device.waitForIdle(IDLE_TIMEOUT_MS)
            device.pressBack()
            device.waitForIdle(IDLE_TIMEOUT_MS)
            // Back on details, the read button now offers "Resume".
            if (!device.launchReaderFromDetails()) return@collect
            device.pressBack()
            device.waitForIdle(IDLE_TIMEOUT_MS)
            device.pressBack()
            device.waitForIdle(IDLE_TIMEOUT_MS)
        }
    }

    @Test
    fun chapterTransitions() {
        rule.collect(TARGET_PACKAGE_NAME) {
            pressHome()
            startActivityAndWait()
            if (device.isOnboardingShowing()) return@collect
            if (!device.openReader()) return@collect
            // Centre tap toggles the reader menu, which carries the chapter
            // navigator ("Next chapter" / "Previous chapter" descriptions).
            device.click(device.displayWidth / 2, device.displayHeight / 2)
            device.waitForIdle(IDLE_TIMEOUT_MS)
            if (device.waitAndClick(By.desc("Next chapter"))) {
                device.waitForIdle(IDLE_TIMEOUT_MS)
                // The menu may still be open on the new chapter; if so, move
                // once more. If it closed, this quietly does nothing.
                device.waitAndClick(By.desc("Next chapter"), SHORT_TIMEOUT_MS)
                device.waitForIdle(IDLE_TIMEOUT_MS)
            } else {
                // Fallback: page forward repeatedly; the viewer advances to
                // the next chapter at the end of the current one.
                repeat(3) {
                    device.click((device.displayWidth * 0.9).toInt(), device.displayHeight / 2)
                }
                device.waitForIdle(IDLE_TIMEOUT_MS)
            }
            device.pressBack()
            device.waitForIdle(IDLE_TIMEOUT_MS)
        }
    }

    @Test
    fun bubbleZoom() {
        rule.collect(TARGET_PACKAGE_NAME) {
            pressHome()
            startActivityAndWait()
            if (device.isOnboardingShowing()) return@collect
            if (!device.openReader()) return@collect
            // Bubble Zoom's gesture is a double tap on the page (enabled by
            // default). Aim at the upper-middle of the page, where speech
            // bubbles usually sit. The overlay only appears if a bubble is
            // detected in the page image; the gesture path runs either way.
            val x = device.displayWidth / 2
            val y = (device.displayHeight * 0.35).toInt()
            device.click(x, y)
            device.click(x, y)
            device.waitForIdle(IDLE_TIMEOUT_MS)
            // Back dismisses a possible Bubble Zoom overlay; if none opened
            // it leaves the reader instead. Either outcome is fine here.
            device.pressBack()
            device.waitForIdle(IDLE_TIMEOUT_MS)
        }
    }

    @Test
    fun history() {
        rule.collect(TARGET_PACKAGE_NAME) {
            pressHome()
            startActivityAndWait()
            if (device.isOnboardingShowing()) return@collect
            device.goToTab("History")
            device.waitForIdle(IDLE_TIMEOUT_MS)
            // Scroll once; on an empty history this swipe is a harmless no-op.
            device.scrollPage(up = true)
            device.goToTab("Library")
            device.waitForIdle(IDLE_TIMEOUT_MS)
        }
    }

    @Test
    fun newStories() {
        rule.collect(TARGET_PACKAGE_NAME) {
            pressHome()
            startActivityAndWait()
            if (device.isOnboardingShowing()) return@collect
            device.goToTab("New Stories")
            device.waitForIdle(IDLE_TIMEOUT_MS)
            // "Extensions" is a sub-tab inside this screen (the old generator
            // wrongly treated "Browse" as the top-level destination).
            device.waitAndClick(By.text("Extensions"))
            device.waitForIdle(IDLE_TIMEOUT_MS)
            device.goToTab("Library")
            device.waitForIdle(IDLE_TIMEOUT_MS)
        }
    }

    @Test
    fun updatesAndMore() {
        rule.collect(TARGET_PACKAGE_NAME) {
            pressHome()
            startActivityAndWait()
            if (device.isOnboardingShowing()) return@collect
            device.goToTab("Updates")
            device.waitForIdle(IDLE_TIMEOUT_MS)
            device.goToTab("More")
            device.waitForIdle(IDLE_TIMEOUT_MS)
            device.goToTab("Library")
            device.waitForIdle(IDLE_TIMEOUT_MS)
        }
    }
}
