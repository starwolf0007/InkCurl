package mihon.core.archive

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger

class ArchiveMappingLifetimeTest {
    @Test
    fun `close waits for all borrowed streams and rejects new ones`() {
        var releases = 0
        val lifetime = ArchiveMappingLifetime { releases++ }
        val first = lifetime.acquire()
        val second = lifetime.acquire()
        lifetime.close()
        assertEquals(0, releases)
        assertThrows(IllegalStateException::class.java) { lifetime.acquire() }
        first.close()
        first.close()
        assertEquals(0, releases)
        second.close()
        assertEquals(1, releases)
        lifetime.close()
        assertEquals(1, releases)
    }

    @Test
    fun `a reader with no borrowed streams releases immediately and only once`() {
        var releases = 0
        val lifetime = ArchiveMappingLifetime { releases++ }
        lifetime.close()
        lifetime.close()
        assertEquals(1, releases)
    }

    @Test
    fun `reader close racing final stream release unmaps exactly once`() {
        val executor = Executors.newFixedThreadPool(2)
        try {
            repeat(50) {
                val releases = AtomicInteger()
                val lifetime = ArchiveMappingLifetime { releases.incrementAndGet() }
                val lease = lifetime.acquire()
                val start = CountDownLatch(1)
                val closeReader = executor.submit { start.await(); lifetime.close() }
                val closeStream = executor.submit { start.await(); lease.close() }
                start.countDown()
                closeReader.get()
                closeStream.get()
                assertEquals(1, releases.get())
            }
        } finally {
            executor.shutdownNow()
        }
    }
}
