package eu.kanade.presentation.library.components

import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test

class ContinueReadingCollapseStateTest {

    private val collapsePx = 144 // ~48dp at xxhdpi
    private val expandPx = 48 // ~16dp at xxhdpi

    @Test
    fun `stays expanded at top and below collapse threshold`() {
        computeContinueReadingCollapsed(
            firstVisibleItemIndex = 0,
            firstVisibleItemScrollOffsetPx = 0,
            collapseThresholdPx = collapsePx,
            expandThresholdPx = expandPx,
            previouslyCollapsed = false,
            manualOverride = null,
            itemCount = 4,
            selectionMode = false,
        ) shouldBe false

        computeContinueReadingCollapsed(
            firstVisibleItemIndex = 0,
            firstVisibleItemScrollOffsetPx = collapsePx - 1,
            collapseThresholdPx = collapsePx,
            expandThresholdPx = expandPx,
            previouslyCollapsed = false,
            manualOverride = null,
            itemCount = 4,
            selectionMode = false,
        ) shouldBe false
    }

    @Test
    fun `collapses at threshold or past first item`() {
        computeContinueReadingCollapsed(
            firstVisibleItemIndex = 0,
            firstVisibleItemScrollOffsetPx = collapsePx,
            collapseThresholdPx = collapsePx,
            expandThresholdPx = expandPx,
            previouslyCollapsed = false,
            manualOverride = null,
            itemCount = 4,
            selectionMode = false,
        ) shouldBe true

        computeContinueReadingCollapsed(
            firstVisibleItemIndex = 1,
            firstVisibleItemScrollOffsetPx = 0,
            collapseThresholdPx = collapsePx,
            expandThresholdPx = expandPx,
            previouslyCollapsed = false,
            manualOverride = null,
            itemCount = 4,
            selectionMode = false,
        ) shouldBe true
    }

    @Test
    fun `hysteresis prevents flicker near top and re-expands cleanly below expand threshold`() {
        computeContinueReadingCollapsed(
            firstVisibleItemIndex = 0,
            firstVisibleItemScrollOffsetPx = expandPx,
            collapseThresholdPx = collapsePx,
            expandThresholdPx = expandPx,
            previouslyCollapsed = true,
            manualOverride = null,
            itemCount = 4,
            selectionMode = false,
        ) shouldBe true

        computeContinueReadingCollapsed(
            firstVisibleItemIndex = 0,
            firstVisibleItemScrollOffsetPx = expandPx - 1,
            collapseThresholdPx = collapsePx,
            expandThresholdPx = expandPx,
            previouslyCollapsed = true,
            manualOverride = null,
            itemCount = 4,
            selectionMode = false,
        ) shouldBe false
    }

    @Test
    fun `hides when empty or selection mode active`() {
        computeContinueReadingCollapsed(
            firstVisibleItemIndex = 2,
            firstVisibleItemScrollOffsetPx = 200,
            collapseThresholdPx = collapsePx,
            expandThresholdPx = expandPx,
            previouslyCollapsed = true,
            manualOverride = true,
            itemCount = 0,
            selectionMode = false,
        ) shouldBe false

        computeContinueReadingCollapsed(
            firstVisibleItemIndex = 2,
            firstVisibleItemScrollOffsetPx = 200,
            collapseThresholdPx = collapsePx,
            expandThresholdPx = expandPx,
            previouslyCollapsed = true,
            manualOverride = true,
            itemCount = 3,
            selectionMode = true,
        ) shouldBe false
    }

    @Test
    fun `manual override forces mini boxes or expand until cleared`() {
        computeContinueReadingCollapsed(
            firstVisibleItemIndex = 0,
            firstVisibleItemScrollOffsetPx = 0,
            collapseThresholdPx = collapsePx,
            expandThresholdPx = expandPx,
            previouslyCollapsed = false,
            manualOverride = true,
            itemCount = 2,
            selectionMode = false,
        ) shouldBe true

        computeContinueReadingCollapsed(
            firstVisibleItemIndex = 3,
            firstVisibleItemScrollOffsetPx = 300,
            collapseThresholdPx = collapsePx,
            expandThresholdPx = expandPx,
            previouslyCollapsed = true,
            manualOverride = false,
            itemCount = 2,
            selectionMode = false,
        ) shouldBe false
    }

    @Test
    fun `deck alpha fades across the fade range as the deck scrolls away`() {
        val fadeRangePx = 660 // ~220dp at xxhdpi

        continueReadingDeckAlpha(
            firstVisibleItemIndex = 0,
            firstVisibleItemScrollOffsetPx = 0,
            fadeRangePx = fadeRangePx,
        ) shouldBe 1f

        continueReadingDeckAlpha(
            firstVisibleItemIndex = 0,
            firstVisibleItemScrollOffsetPx = fadeRangePx / 2,
            fadeRangePx = fadeRangePx,
        ) shouldBe 0.5f

        continueReadingDeckAlpha(
            firstVisibleItemIndex = 0,
            firstVisibleItemScrollOffsetPx = fadeRangePx,
            fadeRangePx = fadeRangePx,
        ) shouldBe 0f

        // Past the range the alpha clamps instead of going negative.
        continueReadingDeckAlpha(
            firstVisibleItemIndex = 0,
            firstVisibleItemScrollOffsetPx = fadeRangePx * 2,
            fadeRangePx = fadeRangePx,
        ) shouldBe 0f

        // Once the deck is no longer the first visible item it is off screen.
        continueReadingDeckAlpha(
            firstVisibleItemIndex = 1,
            firstVisibleItemScrollOffsetPx = 0,
            fadeRangePx = fadeRangePx,
        ) shouldBe 0f
    }

    @Test
    fun `mini strip card width keeps a constant peek on phone widths`() {
        // ~301dp row (cover-screen strip after the Expand pill's slot):
        // the card shrinks below its preferred width so the peek is exact.
        val phoneRow = 301f
        val phoneCard = miniStripCardWidthDp(phoneRow)
        phoneCard shouldBe 211f
        miniStripPeekDp(phoneRow, phoneCard) shouldBe MINI_STRIP_PEEK_DP

        // Wide rows keep the preferred card width and simply show more.
        val wideRow = 600f
        val wideCard = miniStripCardWidthDp(wideRow)
        wideCard shouldBe MINI_STRIP_CARD_PREFERRED_WIDTH_DP
        miniStripPeekDp(wideRow, wideCard) shouldBe
            wideRow - MINI_STRIP_START_PADDING_DP - MINI_STRIP_SPACING_DP -
            MINI_STRIP_CARD_PREFERRED_WIDTH_DP

        // Very narrow rows floor the card width instead of crushing it.
        miniStripCardWidthDp(200f) shouldBe MINI_STRIP_CARD_MIN_WIDTH_DP
    }

    @Test
    fun `manual collapse override clears only after scrolling away and back to top`() {
        shouldClearManualCollapseOnReturnToTop(
            firstVisibleItemIndex = 0,
            firstVisibleItemScrollOffsetPx = 0,
            expandThresholdPx = expandPx,
            wasScrolledAway = false,
        ) shouldBe false

        shouldClearManualCollapseOnReturnToTop(
            firstVisibleItemIndex = 0,
            firstVisibleItemScrollOffsetPx = 0,
            expandThresholdPx = expandPx,
            wasScrolledAway = true,
        ) shouldBe true
    }
}
