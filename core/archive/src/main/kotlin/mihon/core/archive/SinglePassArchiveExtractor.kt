package mihon.core.archive

import android.os.ParcelFileDescriptor
import me.zhanghai.android.libarchive.Archive
import me.zhanghai.android.libarchive.ArchiveEntry
import me.zhanghai.android.libarchive.ArchiveException
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.nio.ByteBuffer
import kotlin.math.min

data class SinglePassArchiveEntry(
    val pathname: String,
    val isRegularFile: Boolean,
    val isHardlink: Boolean,
    val sizeBytes: Long?,
)

object SinglePassArchiveExtractor {
    private const val READ_BLOCK_SIZE = 65_536L
    private const val DIRECT_BUFFER_BYTES = 64 * 1024

    fun readEntries(
        archiveFile: File,
        onCheckCancelled: () -> Unit = {},
        onEntry: (entry: SinglePassArchiveEntry, openStream: () -> InputStream) -> Unit,
    ) {
        val pfd = ParcelFileDescriptor.open(archiveFile, ParcelFileDescriptor.MODE_READ_ONLY)
        pfd.use { descriptor ->
            val directBuffer = ByteBuffer.allocateDirect(DIRECT_BUFFER_BYTES)
            val archive = Archive.readNew()
            if (archive == 0L) {
                throw IOException("Failed to allocate libarchive reader")
            }
            var opened = false
            try {
                Archive.setCharset(archive, Charsets.UTF_8.name().toByteArray())
                Archive.readSupportFilterAll(archive)
                Archive.readSupportFormatAll(archive)
                Archive.readOpenFd(archive, descriptor.fd, READ_BLOCK_SIZE)
                opened = true

                while (true) {
                    onCheckCancelled()
                    val entryPtr = Archive.readNextHeader(archive)
                    if (entryPtr == 0L) break

                    val pathname = ArchiveEntry.pathnameUtf8(entryPtr)
                        ?: ArchiveEntry.pathname(entryPtr)?.decodeToString()
                        ?: ""
                    val filetype = ArchiveEntry.filetype(entryPtr)
                    val isRegularFile = filetype == ArchiveEntry.AE_IFREG
                    val isHardlink = ArchiveEntry.hardlinkIsSet(entryPtr)
                    val sizeBytes = if (ArchiveEntry.sizeIsSet(entryPtr)) {
                        ArchiveEntry.size(entryPtr).takeIf { size -> size >= 0L }
                    } else {
                        null
                    }

                    val meta = SinglePassArchiveEntry(
                        pathname = pathname,
                        isRegularFile = isRegularFile,
                        isHardlink = isHardlink,
                        sizeBytes = sizeBytes,
                    )

                    var activeStream: SingleEntryInputStream? = null
                    try {
                        onEntry(meta) {
                            check(activeStream == null) {
                                "Single-pass entry stream already opened for $pathname"
                            }
                            SingleEntryInputStream(
                                archive = archive,
                                directBuffer = directBuffer,
                                onCheckCancelled = onCheckCancelled,
                            ).also { created ->
                                activeStream = created
                            }
                        }
                    } finally {
                        activeStream?.invalidate()
                    }
                }
            } catch (e: ArchiveException) {
                throw IOException("Failed to read archive ${archiveFile.name}", e)
            } finally {
                if (opened) {
                    runCatching { Archive.readClose(archive) }
                }
                runCatching { Archive.readFree(archive) }
            }
        }
    }

    private class SingleEntryInputStream(
        private val archive: Long,
        private val directBuffer: ByteBuffer,
        private val onCheckCancelled: () -> Unit,
    ) : InputStream() {
        private var eof = false
        private var closed = false
        private val oneByte = ByteArray(1)

        fun invalidate() {
            closed = true
        }

        override fun read(): Int {
            val count = read(oneByte, 0, 1)
            return if (count == -1) -1 else oneByte[0].toInt() and 0xFF
        }

        override fun read(b: ByteArray, off: Int, len: Int): Int {
            if (off < 0 || len < 0 || len > b.size - off) {
                throw IndexOutOfBoundsException("off=$off len=$len size=${b.size}")
            }
            if (closed) throw IOException("Entry stream is closed")
            if (len == 0) return 0
            if (eof) return -1

            onCheckCancelled()
            directBuffer.clear()
            directBuffer.limit(min(len, directBuffer.capacity()))
            try {
                Archive.readData(archive, directBuffer)
            } catch (e: ArchiveException) {
                throw IOException("Failed reading archive entry data", e)
            }
            directBuffer.flip()
            val count = directBuffer.remaining()
            if (count == 0) {
                eof = true
                return -1
            }
            directBuffer.get(b, off, count)
            return count
        }

        override fun close() {
            closed = true
        }
    }
}
