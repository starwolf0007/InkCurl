package eu.kanade.tachiyomi.data.download

import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.parallel.Execution
import org.junit.jupiter.api.parallel.ExecutionMode

@Execution(ExecutionMode.CONCURRENT)
class DownloadHealthTest {

    @Test
    fun `Page counting ignores ComicInfo, nomedia and partial files`() {
        countDownloadedPages(
            listOf("001.jpg", "002.jpg", "ComicInfo.xml", ".nomedia", "003.jpg.tmp"),
        ) shouldBe 2
    }

    @Test
    fun `Page counting counts only the first part of a split tall page`() {
        countDownloadedPages(
            listOf("001__001.jpg", "001__002.jpg", "001__003.jpg", "002.jpg"),
        ) shouldBe 2
        countDownloadedPages(listOf("001.jpg", "002__001.jpg", "002__002.jpg")) shouldBe 2
    }

    @Test
    fun `Healthy chapter has no problems`() {
        assessDownloadHealth(
            canOpen = true,
            pageSizes = listOf(100L, 200L, 150L),
            firstPageDecodable = true,
            lastPageDecodable = true,
            expectedPages = 3,
        ) shouldBe emptySet()
    }

    @Test
    fun `Unopenable chapter reports only that it cannot open`() {
        assessDownloadHealth(
            canOpen = false,
            pageSizes = emptyList(),
            firstPageDecodable = null,
            lastPageDecodable = null,
            expectedPages = 3,
        ) shouldBe setOf(DownloadHealthProblem.CANNOT_OPEN)
    }

    @Test
    fun `Chapter with no pages is broken`() {
        assessDownloadHealth(
            canOpen = true,
            pageSizes = emptyList(),
            firstPageDecodable = null,
            lastPageDecodable = null,
            expectedPages = null,
        ) shouldBe setOf(DownloadHealthProblem.NO_PAGES)
    }

    @Test
    fun `Page count mismatch is broken, unknown expectation cannot mismatch`() {
        assessDownloadHealth(
            canOpen = true,
            pageSizes = listOf(100L, 200L),
            firstPageDecodable = true,
            lastPageDecodable = true,
            expectedPages = 3,
        ) shouldBe setOf(DownloadHealthProblem.PAGE_COUNT_MISMATCH)

        assessDownloadHealth(
            canOpen = true,
            pageSizes = listOf(100L, 200L),
            firstPageDecodable = true,
            lastPageDecodable = true,
            expectedPages = null,
        ) shouldBe emptySet()
    }

    @Test
    fun `Zero byte page is broken`() {
        assessDownloadHealth(
            canOpen = true,
            pageSizes = listOf(100L, 0L, 150L),
            firstPageDecodable = true,
            lastPageDecodable = true,
            expectedPages = 3,
        ) shouldBe setOf(DownloadHealthProblem.ZERO_BYTE_PAGE)
    }

    @Test
    fun `Undecodable first or last page is broken, unchecked pages are not`() {
        assessDownloadHealth(
            canOpen = true,
            pageSizes = listOf(100L, 200L),
            firstPageDecodable = false,
            lastPageDecodable = true,
            expectedPages = 2,
        ) shouldBe setOf(DownloadHealthProblem.FIRST_PAGE_UNDECODABLE)

        assessDownloadHealth(
            canOpen = true,
            pageSizes = listOf(100L, 200L),
            firstPageDecodable = true,
            lastPageDecodable = false,
            expectedPages = 2,
        ) shouldBe setOf(DownloadHealthProblem.LAST_PAGE_UNDECODABLE)

        assessDownloadHealth(
            canOpen = true,
            pageSizes = listOf(100L, 200L),
            firstPageDecodable = null,
            lastPageDecodable = null,
            expectedPages = 2,
        ) shouldBe emptySet()
    }

    @Test
    fun `Problems accumulate`() {
        assessDownloadHealth(
            canOpen = true,
            pageSizes = listOf(0L, 200L),
            firstPageDecodable = false,
            lastPageDecodable = true,
            expectedPages = 5,
        ) shouldBe setOf(
            DownloadHealthProblem.PAGE_COUNT_MISMATCH,
            DownloadHealthProblem.ZERO_BYTE_PAGE,
            DownloadHealthProblem.FIRST_PAGE_UNDECODABLE,
        )
    }
}
