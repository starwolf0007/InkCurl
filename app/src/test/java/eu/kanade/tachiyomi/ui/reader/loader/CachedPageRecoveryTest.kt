package eu.kanade.tachiyomi.ui.reader.loader

import io.kotest.matchers.shouldBe
import java.io.ByteArrayInputStream
import java.io.FileNotFoundException
import java.io.IOException
import java.io.InputStream
import org.junit.jupiter.api.Test

/**
 * Sync-hardening queue item 3 (Claude): a chapter-cache file that vanishes
 * after its page was marked Ready (Dec 3: the reader drew a raw
 * "chapter_disk_cache/<md5>.0: open failed: ENOENT" over the page).
 *
 * These pin the recovery in [CachedImageOpener] and the text rule in
 * [userFacingPageError], both pure Kotlin. The wiring in HttpPageLoader and
 * WebGpuViewer, and ChapterCache.invalidateImage (a Context and a real
 * DiskLruCache directory), have no test here: there is no seam in either
 * and adding one was out of scope.
 *
 * Verified in a standalone Kotlin harness (stubbed kotest and JUnit); NOT
 * yet run under Gradle.
 */
class CachedPageRecoveryTest {

    private val rawMessage =
        "/data/user/0/app.foldchiyomi/cache/chapter_disk_cache/9a3f7c.0: open failed: ENOENT (No such file or directory)"

    @Test
    fun `a present file opens normally and nothing is invalidated or requeued`() {
        val harness = Harness()

        val stream = harness.opener().open(0, "u", harness::requeue)

        stream.readBytes().decodeToString() shouldBe "page"
        harness.invalidated shouldBe emptyList()
        harness.requeued shouldBe 0
    }

    @Test
    fun `a missing file drops the stale entry, requeues the page and signals the viewer to wait`() {
        val harness = Harness(missing = true)

        val thrown = runCatching { harness.opener().open(3, "u", harness::requeue) }.exceptionOrNull()

        (thrown is CachedPageMissingException) shouldBe true
        harness.invalidated shouldBe listOf("u")
        harness.requeued shouldBe 1
    }

    @Test
    fun `the signal carries fixed text with no path and no errno`() {
        val harness = Harness(missing = true)

        val thrown = runCatching { harness.opener().open(0, "u", harness::requeue) }.exceptionOrNull()!!

        thrown.message shouldBe "This page is being downloaded again."
        listOf("/", "ENOENT", "open failed", "chapter_disk_cache").none {
            thrown.message!!.contains(it)
        } shouldBe true
    }

    @Test
    fun `a file that vanishes again and again gives up after the allowance with text meant for the reader`() {
        val harness = Harness(missing = true)
        val opener = harness.opener(maxRecoveries = 2)

        val first = runCatching { opener.open(0, "u", harness::requeue) }.exceptionOrNull()
        val second = runCatching { opener.open(0, "u", harness::requeue) }.exceptionOrNull()
        val third = runCatching { opener.open(0, "u", harness::requeue) }.exceptionOrNull()

        (first is CachedPageMissingException) shouldBe true
        (second is CachedPageMissingException) shouldBe true
        (third is CachedPageUnavailableException) shouldBe true
        third!!.message shouldBe "Couldn't load this page. Try again."
        // Two recoveries requeued; the giving-up attempt does not, but still drops the stale entry.
        harness.requeued shouldBe 2
        harness.invalidated shouldBe listOf("u", "u", "u")
    }

    @Test
    fun `a file that opens fine clears the page's count`() {
        val harness = Harness(missing = true)
        val opener = harness.opener(maxRecoveries = 1)

        runCatching { opener.open(0, "u", harness::requeue) }
        harness.missing = false
        opener.open(0, "u", harness::requeue).close()
        harness.missing = true
        val again = runCatching { opener.open(0, "u", harness::requeue) }.exceptionOrNull()

        (again is CachedPageMissingException) shouldBe true
    }

    @Test
    fun `a user retry starts the allowance over`() {
        val harness = Harness(missing = true)
        val opener = harness.opener(maxRecoveries = 1)

        runCatching { opener.open(0, "u", harness::requeue) }
        val exhausted = runCatching { opener.open(0, "u", harness::requeue) }.exceptionOrNull()
        (exhausted is CachedPageUnavailableException) shouldBe true

        opener.reset(0)
        val afterRetry = runCatching { opener.open(0, "u", harness::requeue) }.exceptionOrNull()

        (afterRetry is CachedPageMissingException) shouldBe true
    }

    @Test
    fun `pages do not share an allowance`() {
        val harness = Harness(missing = true)
        val opener = harness.opener(maxRecoveries = 1)

        runCatching { opener.open(1, "a", harness::requeue) }
        val pageTwo = runCatching { opener.open(2, "b", harness::requeue) }.exceptionOrNull()

        (pageTwo is CachedPageMissingException) shouldBe true
    }

    @Test
    fun `other I-O errors are not recovered and propagate unchanged`() {
        val harness = Harness(failure = IOException("disk error"))

        val thrown = runCatching { harness.opener().open(0, "u", harness::requeue) }.exceptionOrNull()

        thrown?.message shouldBe "disk error"
        harness.invalidated shouldBe emptyList()
        harness.requeued shouldBe 0
    }

    @Test
    fun `userFacingPageError never shows an I-O error's own text`() {
        userFacingPageError(FileNotFoundException(rawMessage)) shouldBe "Couldn't read this page. Try again."
        userFacingPageError(IOException(rawMessage)) shouldBe "Couldn't read this page. Try again."
    }

    @Test
    fun `userFacingPageError passes the recovery types' fixed text and leaves other errors alone`() {
        val cause = FileNotFoundException(rawMessage)

        userFacingPageError(CachedPageMissingException(cause)) shouldBe "This page is being downloaded again."
        userFacingPageError(CachedPageUnavailableException(cause)) shouldBe "Couldn't load this page. Try again."
        userFacingPageError(IllegalStateException("Unsupported image format")) shouldBe "Unsupported image format"
        userFacingPageError(IllegalStateException()) shouldBe "Failed to decode image"
    }

    private class Harness(
        var missing: Boolean = false,
        private val failure: IOException? = null,
    ) {
        val invalidated = mutableListOf<String>()
        var requeued = 0
            private set

        fun requeue() {
            requeued++
        }

        fun opener(maxRecoveries: Int = CachedImageOpener.MAX_RECOVERIES) = CachedImageOpener(
            invalidate = { invalidated += it },
            openFile = ::open,
            maxRecoveries = maxRecoveries,
        )

        private fun open(@Suppress("UNUSED_PARAMETER") imageUrl: String): InputStream {
            failure?.let { throw it }
            if (missing) {
                throw FileNotFoundException(
                    "/data/user/0/app.foldchiyomi/cache/chapter_disk_cache/9a3f7c.0: open failed: ENOENT",
                )
            }
            return ByteArrayInputStream("page".encodeToByteArray())
        }
    }
}
