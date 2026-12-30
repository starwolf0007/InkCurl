package mihon.core.archive

import android.os.ParcelFileDescriptor
import android.system.Os
import android.system.OsConstants
import java.io.Closeable
import java.io.InputStream

class ArchiveReader(pfd: ParcelFileDescriptor) : Closeable {
    private val size = pfd.statSize
    private val address = Os.mmap(0, size, OsConstants.PROT_READ, OsConstants.MAP_PRIVATE, pfd.fileDescriptor, 0)
    private val lifetime = ArchiveMappingLifetime { Os.munmap(address, size) }

    /**
     * Each native archive stream borrows the mapping for its entire lifetime,
     * not just while the stream is being opened. Closing this reader prevents
     * new streams and defers unmapping until its existing streams close.
     */
    private fun openStream(): ArchiveInputStream {
        val lease = lifetime.acquire()
        return try {
            ArchiveInputStream(address, size, onClose = lease::close)
        } catch (error: Throwable) {
            lease.close()
            throw error
        }
    }

    fun <T> useEntries(block: (Sequence<ArchiveEntry>) -> T): T = openStream().use {
        block(generateSequence { it.getNextEntry() })
    }

    fun getInputStream(entryName: String): InputStream? {
        val archive = openStream()
        var retained = false
        try {
            while (true) {
                val entry = archive.getNextEntry() ?: break
                if (entry.name == entryName) {
                    retained = true
                    return archive
                }
            }
            return null
        } finally {
            if (!retained) archive.close()
        }
    }

    override fun close() = lifetime.close()
}
