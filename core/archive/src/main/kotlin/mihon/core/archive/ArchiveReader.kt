package mihon.core.archive

import android.os.ParcelFileDescriptor
import android.system.Os
import android.system.OsConstants
import java.io.Closeable
import java.io.InputStream

class ArchiveReader(pfd: ParcelFileDescriptor) : Closeable {
    private val size = pfd.statSize
    private val address = Os.mmap(0, size, OsConstants.PROT_READ, OsConstants.MAP_PRIVATE, pfd.fileDescriptor, 0)

    fun <T> useEntries(block: (Sequence<ArchiveEntry>) -> T): T = ArchiveInputStream(address, size).use {
        block(generateSequence { it.getNextEntry() })
    }

    /** The current entry stream is borrowed: read it inside [action] without closing it. */
    fun forEachEntry(onCheckCancelled: () -> Unit, action: (ArchiveEntry, InputStream) -> Unit) {
        ArchiveInputStream(address, size).use { archive ->
            while (true) {
                onCheckCancelled()
                val entry = archive.getNextEntry() ?: break
                action(entry, archive)
            }
        }
    }

    fun getInputStream(entryName: String): InputStream? = getInputStream(entryName) {}

    fun getInputStream(entryName: String, onCheckCancelled: () -> Unit): InputStream? {
        val archive = ArchiveInputStream(address, size)
        var found = false
        try {
            while (true) {
                onCheckCancelled()
                val entry = archive.getNextEntry() ?: break
                if (entry.name == entryName) {
                    found = true
                    return archive
                }
            }
            return null
        } finally {
            if (!found) archive.close()
        }
    }

    override fun close() {
        Os.munmap(address, size)
    }
}
