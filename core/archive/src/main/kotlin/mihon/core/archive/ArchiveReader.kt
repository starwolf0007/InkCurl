package mihon.core.archive

import android.os.ParcelFileDescriptor
import android.system.Os
import android.system.OsConstants
import me.zhanghai.android.libarchive.ArchiveException
import java.io.Closeable
import java.io.InputStream

class ArchiveReader(pfd: ParcelFileDescriptor) : Closeable {
    private val size = pfd.statSize
    private val address = Os.mmap(0, size, OsConstants.PROT_READ, OsConstants.MAP_PRIVATE, pfd.fileDescriptor, 0)

    fun <T> useEntries(block: (Sequence<ArchiveEntry>) -> T): T = ArchiveInputStream(address, size).use {
        block(generateSequence { it.getNextEntry() })
    }

    /**
     * Filters file entries in one traversal. [matches] can read the current member only during
     * the callback. Closing its stream does not close the archive.
     */
    fun filterFileEntries(
        checkCancelled: () -> Unit,
        matches: (ArchiveEntry, InputStream) -> Boolean,
    ): List<ArchiveEntry> = ArchiveInputStream(address, size).use { archive ->
        // Name-based page streams open the first occurrence. Classify those same bytes.
        val matchesByName = mutableMapOf<String, Boolean>()
        buildList {
            while (true) {
                checkCancelled()
                val entry = archive.getNextEntry() ?: break
                val matchesFirst = matchesByName.getOrPut(entry.name) {
                    entry.isFile && EntryStream(archive, checkCancelled).use { matches(entry, it) }
                }
                if (entry.isFile && matchesFirst) add(entry)
            }
        }
    }

    private class EntryStream(
        private val archive: ArchiveInputStream,
        private val checkCancelled: () -> Unit,
    ) : InputStream() {
        private var closed = false

        override fun read(): Int {
            check(!closed)
            checkCancelled()
            return archive.read()
        }

        override fun read(b: ByteArray, off: Int, len: Int): Int {
            check(!closed)
            checkCancelled()
            return archive.read(b, off, len)
        }

        override fun close() {
            closed = true
        }
    }

    fun getInputStream(entryName: String): InputStream? {
        val archive = ArchiveInputStream(address, size)
        try {
            while (true) {
                val entry = archive.getNextEntry() ?: break
                if (entry.name == entryName) {
                    return archive
                }
            }
        } catch (e: ArchiveException) {
            archive.close()
            throw e
        }
        archive.close()
        return null
    }

    override fun close() {
        Os.munmap(address, size)
    }
}
