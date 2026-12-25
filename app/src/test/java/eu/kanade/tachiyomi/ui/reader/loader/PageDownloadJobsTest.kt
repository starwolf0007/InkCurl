package eu.kanade.tachiyomi.ui.reader.loader

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertSame
import org.junit.jupiter.api.Test

class PageDownloadJobsTest {
    @Test
    fun `concurrent page demand shares one download job`() = runTest {
        val jobs = PageDownloadJobs(this)
        val finish = CompletableDeferred<Unit>()
        var loads = 0
        val first = jobs.launchOnce(4, { true }) { loads++; finish.await() }
        val second = jobs.launchOnce(4, { true }) { loads++ }
        assertSame(first, second)
        runCurrent()
        assertEquals(1, loads)
        finish.complete(Unit)
        first!!.join()
    }

    @Test
    fun `retry waits for cancellation cleanup and coalesces repeated retry taps`() = runTest {
        val jobs = PageDownloadJobs(this)
        val finishCleanup = CompletableDeferred<Unit>()
        var active = 0
        var peak = 0
        var retryLoads = 0
        val first = jobs.launchOnce(4, { true }) {
            active++
            peak = maxOf(peak, active)
            try {
                awaitCancellation()
            } finally {
                withContext(NonCancellable) { finishCleanup.await() }
                active--
            }
        }
        runCurrent()
        val replacement = jobs.retry(4) {
            active++
            peak = maxOf(peak, active)
            retryLoads++
            active--
        }
        assertSame(replacement, jobs.retry(4) { retryLoads++ })
        assertSame(replacement, jobs.launchOnce(4, { true }) { retryLoads++ })
        runCurrent()
        assertEquals(0, retryLoads)
        finishCleanup.complete(Unit)
        replacement!!.join()
        first!!.join()
        assertEquals(1, retryLoads)
        assertEquals(1, peak)
    }

    @Test
    fun `page reentered during cancellation starts only after prior work closes`() = runTest {
        val jobs = PageDownloadJobs(this)
        val finishCleanup = CompletableDeferred<Unit>()
        var loads = 0
        jobs.launchOnce(4, { true }) {
            loads++
            try {
                awaitCancellation()
            } finally {
                withContext(NonCancellable) { finishCleanup.await() }
            }
        }
        runCurrent()
        jobs.cancelOutside(emptySet())
        val replacement = jobs.launchOnce(4, { true }) { loads++ }
        runCurrent()
        assertEquals(1, loads)
        finishCleanup.complete(Unit)
        replacement!!.join()
        assertEquals(2, loads)
    }
}
