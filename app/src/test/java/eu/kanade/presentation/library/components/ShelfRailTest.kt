package eu.kanade.presentation.library.components

import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test

class ShelfRailTest {

    @Test
    fun `rail needs a wide pane and at least three books`() {
        shelfUsesRail(paneWidthDp = 599f, itemCount = 10) shouldBe false
        shelfUsesRail(paneWidthDp = 600f, itemCount = 2) shouldBe false
        shelfUsesRail(paneWidthDp = 600f, itemCount = 3) shouldBe true
        shelfUsesRail(paneWidthDp = 1200f, itemCount = 7) shouldBe true
        // Folded cover screen width stays on the hero deck.
        shelfUsesRail(paneWidthDp = 412f, itemCount = 7) shouldBe false
    }

    @Test
    fun `visible target grows with pane width`() {
        shelfRailVisibleTarget(600f) shouldBe 3
        shelfRailVisibleTarget(699f) shouldBe 3
        shelfRailVisibleTarget(700f) shouldBe 4
        shelfRailVisibleTarget(949f) shouldBe 4
        shelfRailVisibleTarget(950f) shouldBe 5
        shelfRailVisibleTarget(1600f) shouldBe 5
    }

    @Test
    fun `centered index picks the cover nearest the viewport centre`() {
        shelfRailCenteredIndex(
            itemIndices = listOf(2, 3, 4),
            itemCentersPx = listOf(100, 300, 500),
            viewportCenterPx = 290,
        ) shouldBe 3

        shelfRailCenteredIndex(
            itemIndices = listOf(0),
            itemCentersPx = listOf(40),
            viewportCenterPx = 400,
        ) shouldBe 0
    }

    @Test
    fun `centered index is null without visible items`() {
        shelfRailCenteredIndex(
            itemIndices = emptyList(),
            itemCentersPx = emptyList(),
            viewportCenterPx = 400,
        ) shouldBe null
    }
}
