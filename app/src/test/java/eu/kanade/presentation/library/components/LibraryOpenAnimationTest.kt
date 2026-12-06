package eu.kanade.presentation.library.components

import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.parallel.Execution
import org.junit.jupiter.api.parallel.ExecutionMode

@Execution(ExecutionMode.CONCURRENT)
class LibraryOpenAnimationTest {

    @Test
    fun `Intro columns are 1 on phone widths and 2 on wide widths`() {
        LibraryOpenAnimation.introColumns(360) shouldBe 1
        LibraryOpenAnimation.introColumns(599) shouldBe 1
        LibraryOpenAnimation.introColumns(600) shouldBe 2
        LibraryOpenAnimation.introColumns(1200) shouldBe 2
    }

    @Test
    fun `Stagger spreads evenly from zero to the max across items`() {
        LibraryOpenAnimation.staggerDelayMs(0, 5) shouldBe 0L
        LibraryOpenAnimation.staggerDelayMs(4, 5) shouldBe LibraryOpenAnimation.MAX_STAGGER_MS
        LibraryOpenAnimation.staggerDelayMs(2, 5) shouldBe LibraryOpenAnimation.MAX_STAGGER_MS / 2
    }

    @Test
    fun `A single item never waits for stagger`() {
        LibraryOpenAnimation.staggerDelayMs(0, 1) shouldBe 0L
        LibraryOpenAnimation.totalShrinkMs(1) shouldBe LibraryOpenAnimation.SHRINK_DURATION_MS
    }

    @Test
    fun `Total shrink is last stagger delay plus one item duration`() {
        LibraryOpenAnimation.totalShrinkMs(12) shouldBe
            LibraryOpenAnimation.MAX_STAGGER_MS + LibraryOpenAnimation.SHRINK_DURATION_MS
        LibraryOpenAnimation.totalShrinkMs(0) shouldBe 0L
    }

    @Test
    fun `Progress is zero before the item stagger delay and one after its duration`() {
        // Item 2 of 5 starts at 135ms and runs 720ms.
        LibraryOpenAnimation.itemProgress(0L, 2, 5) shouldBe 0f
        LibraryOpenAnimation.itemProgress(135L, 2, 5) shouldBe 0f
        LibraryOpenAnimation.itemProgress(135L + 720L, 2, 5) shouldBe 1f
        LibraryOpenAnimation.itemProgress(10_000L, 2, 5) shouldBe 1f
    }

    @Test
    fun `Progress eases out - ahead of linear mid-flight`() {
        val mid = LibraryOpenAnimation.itemProgress(360L, 0, 1)
        (mid > 0.5f) shouldBe true
        (mid < 1f) shouldBe true
    }

    @Test
    fun `Later items lag earlier items at the same instant`() {
        val first = LibraryOpenAnimation.itemProgress(400L, 0, 6)
        val last = LibraryOpenAnimation.itemProgress(400L, 5, 6)
        (first > last) shouldBe true
    }

    @Test
    fun `Shrink completes exactly at the total shrink time`() {
        LibraryOpenAnimation.isShrinkComplete(LibraryOpenAnimation.totalShrinkMs(6) - 1, 6) shouldBe false
        LibraryOpenAnimation.isShrinkComplete(LibraryOpenAnimation.totalShrinkMs(6), 6) shouldBe true
    }

    @Test
    fun `Gate claims exactly one play per process`() {
        LibraryOpenAnimationGate.resetForTesting()
        LibraryOpenAnimationGate.hasPlayed() shouldBe false
        LibraryOpenAnimationGate.tryClaim() shouldBe true
        LibraryOpenAnimationGate.hasPlayed() shouldBe true
        LibraryOpenAnimationGate.tryClaim() shouldBe false
        LibraryOpenAnimationGate.resetForTesting()
    }
}
