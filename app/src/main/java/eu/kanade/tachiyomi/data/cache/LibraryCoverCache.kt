package eu.kanade.tachiyomi.data.cache

import okio.Buffer
import okio.Source
import okio.buffer
import okio.sink
import java.io.File
import java.io.IOException

/** Storage for downloaded covers. User supplied custom covers are kept separately. */
internal class LibraryCoverCache(
    private val directory: File,
    private val maxCoverBytes: Long = 16L * 1024 * 1024,
    private val maxCacheBytes: Long = 256L * 1024 * 1024,
) {
    private val pending = File(directory, ".cover-download")

    init {
        // Clean up files written by earlier versions and an interrupted write.
        pending.delete()
        trim()
    }

    fun readFile(file: File): File? = file.takeIf { it.length() in 1L..maxCoverBytes }

    // A single staging file bounds temporary storage to one cover. Readers only see completed files.
    @Synchronized
    fun write(file: File, input: Source) {
        try {
            val buffer = Buffer()
            var size = 0L
            pending.sink().buffer().use { output ->
                while (true) {
                    val count = input.read(buffer, minOf(8192L, maxCoverBytes - size + 1))
                    if (count == -1L) break
                    size += count
                    if (size > maxCoverBytes) throw IOException("Library cover exceeds the download limit")
                    output.write(buffer, count)
                }
            }
            if (size == 0L) throw IOException("Empty library cover")
            if (!trim(file, storageCharge(size))) throw IOException("Library cover cache is full")
            if (!pending.renameTo(file)) throw IOException("Failed to install library cover")
        } finally {
            pending.delete()
        }
    }

    private fun trim(replacing: File? = null, incomingBytes: Long = 0L): Boolean {
        val covers = directory.listFiles { file ->
            file != replacing && MD5_NAME.matches(file.name) && file.isFile
        } ?: return false
        val entries = covers.map { it to it.length() }.filterNot { (file, size) ->
            (size == 0L || size > maxCoverBytes) && (file.delete() || !file.exists())
        }
        var totalBytes = incomingBytes + entries.sumOf { storageCharge(it.second) }
        if (totalBytes <= maxCacheBytes) return true

        // Evict the oldest downloads first. Don't put a disk write on the cache hit path.
        for ((file, size) in entries.sortedBy { it.first.lastModified() }) {
            if (file.delete() || !file.exists()) totalBytes -= storageCharge(size)
            if (totalBytes <= maxCacheBytes) return true
        }
        return false
    }

    // Tiny files also consume filesystem blocks and directory entries.
    private fun storageCharge(size: Long): Long = maxOf(size, 16L * 1024)

    private companion object {
        val MD5_NAME = Regex("[0-9a-f]{32}")
    }
}
