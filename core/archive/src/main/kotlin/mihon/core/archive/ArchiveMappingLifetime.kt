package mihon.core.archive

import java.io.Closeable
import java.util.concurrent.atomic.AtomicBoolean

/**
 * A reader closes its ownership immediately, but native streams hold leases
 * on the mapping until they have finished. Release happens exactly once,
 * after close is requested and the last lease has gone.
 */
internal class ArchiveMappingLifetime(private val releaseMapping: () -> Unit) : Closeable {
    private val lock = Any()
    private var closing = false
    private var leases = 0

    fun acquire(): Closeable = synchronized(lock) {
        check(!closing) { "Archive reader is closed" }
        leases++
        val released = AtomicBoolean(false)
        Closeable {
            if (released.compareAndSet(false, true)) releaseLease()
        }
    }

    private fun releaseLease() {
        val release = synchronized(lock) {
            check(leases > 0)
            leases--
            closing && leases == 0
        }
        if (release) releaseMapping()
    }

    override fun close() {
        val release = synchronized(lock) {
            if (closing) return
            closing = true
            leases == 0
        }
        if (release) releaseMapping()
    }
}
