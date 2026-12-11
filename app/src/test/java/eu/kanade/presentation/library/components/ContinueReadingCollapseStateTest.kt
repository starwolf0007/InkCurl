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
