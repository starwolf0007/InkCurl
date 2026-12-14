/**
 * Shared UiDevice navigation helpers for this module's benchmark and
 * profile-generator classes, including BaselineProfileGenerator and the
 * macrobenchmark classes.
 *
 * The app is Jetpack Compose and exposes no view resource IDs and no test
 * tags, so the stable selectors used here are content descriptions
 * (By.desc / By.descContains) and visible text (By.text) from string
 * resources.
 *
 * Content assumptions: onboarding has been completed beforehand and the
 * library is seeded with at least one in-progress title for the Shelf
 * Continue Reading deck. Benchmarks guard with Assume when content is
 * missing, and journeys bail out quietly when first-run onboarding shows.
 */
package mihon.baselineprofile

import androidx.test.uiautomator.By
import androidx.test.uiautomator.BySelector
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.UiObject2
import androidx.test.uiautomator.Until

internal const val IDLE_TIMEOUT_MS = 10_000L
internal const val SHORT_TIMEOUT_MS = 5_000L
internal const val DEFAULT_TIMEOUT_MS = 15_000L
internal const val SWIPE_STEPS = 20

internal fun UiDevice.awaitObject(selector: BySelector, timeoutMs: Long = DEFAULT_TIMEOUT_MS): UiObject2? {
    return wait(Until.findObject(selector), timeoutMs)
}

internal fun UiDevice.waitAndClick(selector: BySelector, timeoutMs: Long = DEFAULT_TIMEOUT_MS): Boolean {
    val target = awaitObject(selector, timeoutMs) ?: return false
    target.click()
    waitForIdle(IDLE_TIMEOUT_MS)
    return true
}

internal fun UiDevice.waitForAnchor(vararg selectors: BySelector, timeoutMs: Long = DEFAULT_TIMEOUT_MS): Boolean {
    val deadline = System.currentTimeMillis() + timeoutMs
    while (System.currentTimeMillis() < deadline) {
        for (selector in selectors) {
            if (awaitObject(selector, 500) != null) {
                return true
            }
        }
    }
    return selectors.any { selector -> findObject(selector) != null }
}

internal fun UiDevice.isOnboardingShowing(): Boolean {
    return findObject(By.text("Welcome!")) != null
}

/**
 * Navigates to the bottom-navigation tab with the given [label].
 *
 * Tries the tab by content description, then by visible text, expanding
 * the Thumb Deck chrome if needed before retrying.
 *
 * @return true if the tab was clicked, false otherwise.
 */
internal fun UiDevice.goToTab(label: String): Boolean {
    if (waitAndClick(By.desc(label), SHORT_TIMEOUT_MS)) return true
    if (waitAndClick(By.text(label), SHORT_TIMEOUT_MS)) return true
    waitAndClick(By.desc("Show Thumb Deck"), SHORT_TIMEOUT_MS)
    if (!waitAndClick(By.desc("Show full navigation"), SHORT_TIMEOUT_MS)) {
        waitAndClick(By.desc("Expand navigation bar"), SHORT_TIMEOUT_MS)
    }
    if (waitAndClick(By.desc(label), SHORT_TIMEOUT_MS)) return true
    return waitAndClick(By.text(label))
}

/**
 * Scrolls the page vertically with a single swipe.
 *
 * @param up true to scroll up, false to scroll down.
 */
internal fun UiDevice.scrollPage(up: Boolean) {
    val x = displayWidth / 2
    val fromY = (displayHeight * if (up) 0.8 else 0.3).toInt()
    val toY = (displayHeight * if (up) 0.3 else 0.8).toInt()
    swipe(x, fromY, x, toY, SWIPE_STEPS)
    waitForIdle(IDLE_TIMEOUT_MS)
}

/**
 * Opens manga details for an in-progress title from the Library Shelf
 * Continue Reading deck.
 *
 * @return true if the details screen anchor (Start or Resume) appears,
 * false if the Shelf toggle, a deck entry, or the anchor is missing.
 */
internal fun UiDevice.openMangaDetails(): Boolean {
    goToTab("Library")
    if (!waitAndClick(By.text("Shelf"))) return false
    waitForIdle(IDLE_TIMEOUT_MS)
    val deckCover = awaitObject(By.descContains("Open ")) ?: return false
    deckCover.click()
    waitForIdle(IDLE_TIMEOUT_MS)
    return waitForAnchor(By.text("Start"), By.text("Resume"))
}

/**
 * Launches the reader from the manga details screen by tapping Resume
 * or Start.
 *
 * @return true if the details read buttons are no longer visible after
 * the tap, false otherwise.
 */
internal fun UiDevice.launchReaderFromDetails(): Boolean {
    if (!waitAndClick(By.text("Resume"), SHORT_TIMEOUT_MS) &&
        !waitAndClick(By.text("Start"), SHORT_TIMEOUT_MS)
    ) {
        return false
    }
    waitForIdle(IDLE_TIMEOUT_MS)
    val detailsStillVisible = awaitObject(By.text("Start"), 3_000) != null ||
        awaitObject(By.text("Resume"), 3_000) != null
    return !detailsStillVisible
}

/**
 * Opens the reader for the seeded in-progress title via Library, the
 * Shelf Continue Reading deck, and the manga details screen.
 *
 * @return true if the reader was launched, false otherwise.
 */
internal fun UiDevice.openReader(): Boolean {
    if (!openMangaDetails()) return false
    return launchReaderFromDetails()
}

/**
 * Turns one reader page forward with a tap near the right edge of the
 * screen, at the middle height.
 */
internal fun UiDevice.pageForward() {
    click((displayWidth * 0.9).toInt(), displayHeight / 2)
    waitForIdle(IDLE_TIMEOUT_MS)
}

/**
 * Pages the Shelf Continue Reading deck with one horizontal swipe across
 * the middle of the screen, loading further covers.
 */
internal fun UiDevice.swipeDeck() {
    val y = displayHeight / 2
    swipe((displayWidth * 0.7).toInt(), y, (displayWidth * 0.3).toInt(), y, SWIPE_STEPS)
    waitForIdle(IDLE_TIMEOUT_MS)
}

/**
 * Heuristic reader-state check used only for benchmark state assertions:
 * the reader is considered showing when the foreground package is the
 * target app, the manga details read buttons are absent, and the Library
 * tab anchor is absent.
 */
internal fun UiDevice.isReaderShowing(): Boolean {
    return currentPackageName == TARGET_PACKAGE_NAME &&
        findObject(By.text("Start")) == null &&
        findObject(By.text("Resume")) == null &&
        findObject(By.desc("Library")) == null
}

/**
 * Advances to the next chapter from the reader.
 *
 * Taps the centre of the screen to open the reader menu and clicks the
 * Next chapter action. If that click fails, falls back to three page
 * turns, since the viewer advances chapters at the end of a chapter.
 *
 * @return true after a successful menu click or after the page-turn
 * fallback.
 */
internal fun UiDevice.nextChapter(): Boolean {
    click(displayWidth / 2, displayHeight / 2)
    waitForIdle(IDLE_TIMEOUT_MS)
    if (waitAndClick(By.desc("Next chapter"), SHORT_TIMEOUT_MS)) {
        return true
    }
    repeat(3) { pageForward() }
    return true
}