package eu.kanade.tachiyomi.ui.reader.viewer.webgpu

import io.kotest.matchers.shouldBe
import kotlin.math.abs
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.parallel.Execution
import org.junit.jupiter.api.parallel.ExecutionMode

@Execution(ExecutionMode.CONCURRENT)
class TransitionDownloadButtonTest {

    private fun assertNear(actual: Float, expected: Float) {
        (abs(actual - expected) <= 0.01f) shouldBe true
    }


    // Text 32px with a 1.25 line height and a -0.25 descender: each extra line advances
    // 40px, and the last line's ink ends 8px below its baseline. The default button is
    // [300, 1128, 700, 1216] — 400x88px, cap radius 44, cap centres at x = 344 and 656,
    // centre y = 1172.
    private fun rect(
        lineCount: Int = 3,
        width: Float = 400f,
        height: Float = 88f,
        gap: Float = 40f,
    ) = transitionDownloadButtonRect(
        centerX = 500f,
        firstLineBaseline = 1000f,
        lineCount = lineCount,
        textSize = 32f,
        lineHeight = 1.25f,
        descender = -0.25f,
        gap = gap,
        width = width,
        height = height,
    )

    @Test
    fun `Button is centred on the page centre at the asked size`() {
        val rect = rect()
        assertNear((rect[0] + rect[2]) / 2f, 500f)
        assertNear(rect[2] - rect[0], 400f)
        assertNear(rect[3] - rect[1], 88f)
    }

    @Test
    fun `Button hangs below the last line, past its descender plus the gap`() {
        val rect = rect(lineCount = 3)
        // Last baseline: 1000 + 2 * 40 = 1080; ink ends at 1088; top = 1088 + 40 = 1128.
        assertNear(rect[1], 1128f)
    }

    @Test
    fun `A single line leaves the button under the first baseline`() {
        val rect = rect(lineCount = 1)
        // No line advance: top = 1000 + 8 + 40 = 1048.
        assertNear(rect[1], 1048f)
    }

    @Test
    fun `More lines push the button further down`() {
        (rect(lineCount = 4)[1] > rect(lineCount = 3)[1]) shouldBe true
        (rect(lineCount = 3)[1] > rect(lineCount = 2)[1]) shouldBe true
    }

    @Test
    fun `Contains hits the pill body and its round caps`() {
        val rect = rect()
        val radius = (rect[3] - rect[1]) / 2f
        transitionDownloadButtonContains(rect, radius, 500f, 1172f) shouldBe true
        transitionDownloadButtonContains(rect, radius, 344f, 1172f) shouldBe true
        transitionDownloadButtonContains(rect, radius, 300f, 1172f) shouldBe true
        transitionDownloadButtonContains(rect, radius, 700f, 1172f) shouldBe true
    }

    @Test
    fun `Contains misses outside the pill, corners included`() {
        val rect = rect()
        val radius = (rect[3] - rect[1]) / 2f
        // The bounding rect's corners are background, not button.
        transitionDownloadButtonContains(rect, radius, 300f, 1128f) shouldBe false
        transitionDownloadButtonContains(rect, radius, 700f, 1216f) shouldBe false
        transitionDownloadButtonContains(rect, radius, 299f, 1172f) shouldBe false
        transitionDownloadButtonContains(rect, radius, 500f, 1127f) shouldBe false
        transitionDownloadButtonContains(rect, radius, 500f, 1217f) shouldBe false
    }
}
