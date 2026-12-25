package mihon.core.archive

import me.zhanghai.android.libarchive.Archive
import me.zhanghai.android.libarchive.ArchiveEntry
import java.io.IOException
import java.io.InputStream
import java.nio.ByteBuffer
import mihon.core.archive.ArchiveEntry as MihonArchiveEntry

internal class ArchiveInputStream(
    buffer: Long,
    size: Long,
    private val onClose: () -> Unit = {},
) : InputStream() {
    private val lock = Any()
    private var isClosed = false

    private val oneByteBuffer = ByteBuffer.allocateDirect(1)
    private val archive = Archive.readNew()

    init {
        try {
            Archive.setCharset(archive, Charsets.UTF_8.name().toByteArray())
            Archive.readSupportFilterAll(archive)
            Archive.readSupportFormatAll(archive)
            Archive.readOpenMemoryUnsafe(archive, buffer, size)
        } catch (e: Throwable) {
            close()
            throw e
        }
    }

    override fun read(): Int = synchronized(lock) {
        ensureOpen()
        read(oneByteBuffer)
        if (oneByteBuffer.hasRemaining()) oneByteBuffer.get().toUByte().toInt() else -1
    }

    override fun read(b: ByteArray, off: Int, len: Int): Int = synchronized(lock) {
        ensureOpen()
        val buffer = ByteBuffer.wrap(b, off, len)
        read(buffer)
        if (buffer.hasRemaining()) buffer.remaining() else -1
    }

    private fun read(buffer: ByteBuffer) {
        buffer.clear()
        Archive.readData(archive, buffer)
        buffer.flip()
    }

    private fun ensureOpen() {
        if (isClosed) throw IOException("Archive stream is closed")
    }

    override fun close() {
        synchronized(lock) {
            if (isClosed) return
            isClosed = true
            // No archive native call may overlap readFree. Release the mapping
            // lease only after the native reader is no longer using it.
            try {
                Archive.readFree(archive)
            } finally {
                onClose()
            }
        }
    }

    fun getNextEntry(): MihonArchiveEntry? = synchronized(lock) {
        ensureOpen()
        Archive.readNextHeader(archive).takeUnless { it == 0L }?.let { entry ->
            val name = ArchiveEntry.pathnameUtf8(entry) ?: ArchiveEntry.pathname(entry)?.decodeToString() ?: return@synchronized null
            val isFile = ArchiveEntry.filetype(entry) == ArchiveEntry.AE_IFREG
            MihonArchiveEntry(name, isFile)
        }
    }
}
