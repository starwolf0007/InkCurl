package mihon.baselineprofile

import androidx.test.uiautomator.By
import androidx.test.uiautomator.BySelector
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.UiObject2
import androidx.test.uiautomator.Until

internal const val IDLE_TIMEOUT_MS = 10_000L
internal const val SHORT_TIMEOUT_MS = 5_000L
internal const val DEFAULT_TIMEOUT_MS = 15_000L
internal const val FIRST_PAGE_TIMEOUT_MS = 30_000L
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

internal fun UiDevice.isLibraryShowing(): Boolean {
    return findObject(By.desc("Library")) != null || findObject(By.text("Library")) != null
}

/**
 * Best-effort first-run completion. Storage uses the system folder picker,
 * which this helper drives only on a stock DocumentsUI. If any step fails,
 * callers should skip content benchmarks rather than invent numbers.
 */
internal fun UiDevice.completeOnboardingIfNeeded(storageFolderName: String = "InkCurlPerf"): Boolean {
    if (!isOnboardingShowing()) return true

    // Theme step is complete by default.
    waitAndClick(By.text("Next"), SHORT_TIMEOUT_MS)

    if (findObject(By.text("Select a folder")) != null) {
        if (!pickStorageFolder(storageFolderName)) {
            return false
        }
        waitAndClick(By.text("Next"), SHORT_TIMEOUT_MS)
    }

    // Permission and guides steps can proceed without granting anything.
    waitAndClick(By.text("Next"), SHORT_TIMEOUT_MS)
    waitAndClick(By.text("Get started"), SHORT_TIMEOUT_MS)
    waitForIdle(IDLE_TIMEOUT_MS)
    return !isOnboardingShowing() && waitForAnchor(By.desc("Library"), By.text("Library"), timeoutMs = 20_000)
}

internal fun UiDevice.pickStorageFolder(storageFolderName: String): Boolean {
    if (!waitAndClick(By.text("Select a folder"), SHORT_TIMEOUT_MS)) return false
    waitForIdle(IDLE_TIMEOUT_MS)

    // DocumentsUI: open the well-known folder if it is visible, otherwise stay
    // in the current directory. The seed script creates /sdcard/InkCurlPerf.
    waitAndClick(By.text(storageFolderName), SHORT_TIMEOUT_MS)
    val used = waitAndClick(By.text("USE THIS FOLDER"), SHORT_TIMEOUT_MS) ||
        waitAndClick(By.text("Use this folder"), SHORT_TIMEOUT_MS) ||
        waitAndClick(By.text("SELECT"), SHORT_TIMEOUT_MS)
    if (!used) return false
    if (!waitAndClick(By.text("ALLOW"), SHORT_TIMEOUT_MS)) {
        waitAndClick(By.text("Allow"), SHORT_TIMEOUT_MS)
    }
    waitForIdle(IDLE_TIMEOUT_MS)
    return findObject(By.text("Select a folder")) == null
}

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

internal fun UiDevice.openLocalSource(): Boolean {
    if (!goToTab("New Stories") && !goToTab("Browse")) return false
    waitAndClick(By.text("Sources"), SHORT_TIMEOUT_MS)
    if (waitAndClick(By.text("Local source"), DEFAULT_TIMEOUT_MS)) return true
    return waitAndClick(By.text("Local"), DEFAULT_TIMEOUT_MS)
}

internal fun UiDevice.openSyntheticTitle(title: String): Boolean {
    if (awaitObject(By.text(title), SHORT_TIMEOUT_MS) == null) {
        if (!openLocalSource()) return false
    }
    if (!waitAndClick(By.text(title), DEFAULT_TIMEOUT_MS)) return false
    return waitForAnchor(By.text("Start"), By.text("Resume"), By.text("Add to library"))
}

internal fun UiDevice.addToLibraryIfNeeded(): Boolean {
    if (findObject(By.text("Add to library")) != null) {
        waitAndClick(By.text("Add to library"), SHORT_TIMEOUT_MS)
    }
    return waitForAnchor(By.text("Start"), By.text("Resume"))
}

internal fun UiDevice.launchReaderFromDetails(): Boolean {
    if (!waitAndClick(By.text("Resume"), SHORT_TIMEOUT_MS) &&
        !waitAndClick(By.text("Start"), SHORT_TIMEOUT_MS)
    ) {
        return false
    }
    waitForIdle(IDLE_TIMEOUT_MS)
    return true
}

internal fun UiDevice.applyReadingModeIfAsked(modeLabel: String): Boolean {
    if (findObject(By.text("How does this series read?")) == null) return true
    waitAndClick(By.text(modeLabel), SHORT_TIMEOUT_MS)
    return waitAndClick(By.text("Apply"), SHORT_TIMEOUT_MS)
}

internal fun UiDevice.waitForReaderReady(modeLabel: String): Boolean {
    applyReadingModeIfAsked(modeLabel)
    val deadline = System.currentTimeMillis() + FIRST_PAGE_TIMEOUT_MS
    while (System.currentTimeMillis() < deadline) {
        applyReadingModeIfAsked(modeLabel)
        val detailsVisible = findObject(By.text("Start")) != null || findObject(By.text("Resume")) != null
        if (!detailsVisible && currentPackageName == TARGET_PACKAGE_NAME) {
            return true
        }
        waitForIdle(1_000)
    }
    return currentPackageName == TARGET_PACKAGE_NAME &&
        findObject(By.text("Start")) == null &&
        findObject(By.text("Resume")) == null
}

internal fun UiDevice.openSyntheticReader(title: String, modeLabel: String): Boolean {
    if (!openSyntheticTitle(title)) return false
    addToLibraryIfNeeded()
    if (!launchReaderFromDetails()) return false
    return waitForReaderReady(modeLabel)
}

internal fun UiDevice.pageForwardLtr() {
    click((displayWidth * 0.9).toInt(), displayHeight / 2)
    waitForIdle(IDLE_TIMEOUT_MS)
}

internal fun UiDevice.scrollWebtoonForward() {
    val x = displayWidth / 2
    val fromY = (displayHeight * 0.75).toInt()
    val toY = (displayHeight * 0.25).toInt()
    swipe(x, fromY, x, toY, SWIPE_STEPS)
    waitForIdle(IDLE_TIMEOUT_MS)
}

internal fun UiDevice.isReaderShowing(): Boolean {
    return currentPackageName == TARGET_PACKAGE_NAME &&
        findObject(By.text("Start")) == null &&
        findObject(By.text("Resume")) == null &&
        findObject(By.desc("Library")) == null
}

internal fun UiDevice.leaveReader() {
    pressBack()
    waitForIdle(IDLE_TIMEOUT_MS)
}
