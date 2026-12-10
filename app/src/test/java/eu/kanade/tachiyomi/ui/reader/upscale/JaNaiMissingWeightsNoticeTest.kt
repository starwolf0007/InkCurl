package eu.kanade.tachiyomi.ui.reader.upscale

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger

class JaNaiMissingWeightsNoticeTest {

    @Test
    fun `first missing-weights check claims the notice`() {
        val notice = JaNaiMissingWeightsNotice()
        assertTrue(notice.claim(missingWeights = true))
    }

    @Test
    fun `pages with installed weights or skipped pages never claim the notice`() {
        val notice = JaNaiMissingWeightsNotice()
        assertFalse(notice.claim(missingWeights = false))
        assertFalse(notice.claim(missingWeights = false))
    }

    @Test
    fun `non-missing pages do not spend the one-time notice`() {
        val notice = JaNaiMissingWeightsNotice()
        assertFalse(notice.claim(missingWeights = false))
        assertFalse(notice.claim(missingWeights = false))
        assertTrue(notice.claim(missingWeights = true))
    }

    @Test
    fun `notice is claimed at most once per session across repeated missing-weights pages`() {
        val notice = JaNaiMissingWeightsNotice()
        assertTrue(notice.claim(missingWeights = true))
        assertFalse(notice.claim(missingWeights = true))
        assertFalse(notice.claim(missingWeights = true))
    }

    @Test
    fun `reset allows claiming the notice once again`() {
        val notice = JaNaiMissingWeightsNotice()
        assertTrue(notice.claim(missingWeights = true))
        assertFalse(notice.claim(missingWeights = true))

        notice.reset()

        assertTrue(notice.claim(missingWeights = true))
        assertFalse(notice.claim(missingWeights = true))
    }

    @Test
    fun `distinct viewer notice instances are isolated from each other`() {
        val viewerOneNotice = JaNaiMissingWeightsNotice()
        val viewerTwoNotice = JaNaiMissingWeightsNotice()

        assertTrue(viewerOneNotice.claim(missingWeights = true))
        assertFalse(viewerOneNotice.claim(missingWeights = true))
        assertTrue(viewerTwoNotice.claim(missingWeights = true))
    }

    @Test
    fun `concurrent callers claim the notice at most once`() {
        val notice = JaNaiMissingWeightsNotice()
        val threads = 16
        val pool = Executors.newFixedThreadPool(threads)
        val ready = CountDownLatch(threads)
        val go = CountDownLatch(1)
        val done = CountDownLatch(threads)
        val claimedCount = AtomicInteger(0)

        try {
            repeat(threads) {
                pool.submit {
                    ready.countDown()
                    go.await()
                    if (notice.claim(missingWeights = true)) {
                        claimedCount.incrementAndGet()
                    }
                    done.countDown()
                }
            }
            ready.await()
            go.countDown()
            done.await()
        } finally {
            pool.shutdownNow()
        }

        assertEquals(1, claimedCount.get())
    }
}
