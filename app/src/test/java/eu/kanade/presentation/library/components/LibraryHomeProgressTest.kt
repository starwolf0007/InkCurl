package eu.kanade.presentation.library.components

import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.parallel.Execution
import org.junit.jupiter.api.parallel.ExecutionMode

@Execution(ExecutionMode.CONCURRENT)
class LibraryHomeProgressTest {

    @Test
    fun `The -1 sentinel has no recognised chapter number`() {
        hasRecognisedChapterNumber(-1.0) shouldBe false
        hasRecognisedChapterNumber(-2.5) shouldBe false
    }

    @Test
    fun `Real chapter numbers are recognised, including zero and fractions`() {
        hasRecognisedChapterNumber(0.0) shouldBe true
        hasRecognisedChapterNumber(0.5) shouldBe true
        hasRecognisedChapterNumber(2001.0) shouldBe true
    }

    @Test
    fun `Percent is chapters read over total chapters`() {
        seriesProgressPercent(readCount = 19, totalChapters = 24) shouldBe 79
        seriesProgressPercent(readCount = 1, totalChapters = 3) shouldBe 33
        seriesProgressPercent(readCount = 0, totalChapters = 10) shouldBe 0
        seriesProgressPercent(readCount = 10, totalChapters = 10) shouldBe 100
    }

    @Test
    fun `Percent clamps read past the total and is null without a total`() {
        seriesProgressPercent(readCount = 12, totalChapters = 10) shouldBe 100
        seriesProgressPercent(readCount = 3, totalChapters = 0) shouldBe null
        seriesProgressPercent(readCount = 3, totalChapters = -1) shouldBe null
    }

    @Test
    fun `Part-way means started and not finished`() {
        isPartWayThrough(readCount = 5, totalChapters = 10) shouldBe true
        isPartWayThrough(readCount = 0, totalChapters = 10) shouldBe false
        isPartWayThrough(readCount = 10, totalChapters = 10) shouldBe false
        isPartWayThrough(readCount = 5, totalChapters = 0) shouldBe false
    }
}
