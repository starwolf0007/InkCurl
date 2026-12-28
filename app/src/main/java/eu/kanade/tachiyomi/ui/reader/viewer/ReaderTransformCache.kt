package eu.kanade.tachiyomi.ui.reader.viewer

import okio.Buffer
import okio.BufferedSource

/**
 * Memory-bounded, thread-safe LRU cache for reader page image transforms
 * (split-in-half, rotate-to-fit, split-and-merge) so scrolling or flipping back
 * avoids re-decoding full bitmaps and re-encoding JPEG output on every bind.
 *
 * Defaults are sized conservatively (16 MiB total, 6 MiB per entry) for 6 GB RAM tablets.
 */
internal class ReaderTransformCache(
    private val maxBytes: Int = DEFAULT_MAX_BYTES,
    private val maxEntryBytes: Int = DEFAULT_MAX_ENTRY_BYTES,
) {
    private val lock = Any()
    private val entries = LinkedHashMap<String, ByteArray>(16, 0.75f, true)
    private var currentBytes: Int = 0

    // A retry also cancels publication of unrelated in-flight misses, but keeps their
    // existing entries. One counter avoids retaining a generation map for old chapters.
    private var epoch = 0L

    val generation: Long
        get() = synchronized(lock) { epoch }

    val sizeBytes: Int
        get() = synchronized(lock) { currentBytes }

    val entryCount: Int
        get() = synchronized(lock) { entries.size }

    fun get(key: String): BufferedSource? {
        val bytes = synchronized(lock) { entries[key] } ?: return null
        return Buffer().write(bytes)
    }

    fun put(key: String, source: BufferedSource, startedAt: Long): BufferedSource {
        // Only the in-memory JPEG outputs are cacheable. Never drain an oversized stream.
        if (source !is Buffer || source.size == 0L || source.size > maxEntryBytes || source.size > maxBytes) {
            return source
        }
        val bytes = source.readByteArray()
        synchronized(lock) {
            if (startedAt == epoch) {
                entries.remove(key)?.let { previous ->
                    currentBytes -= previous.size
                }
                val iterator = entries.entries.iterator()
                while (iterator.hasNext() && currentBytes > maxBytes - bytes.size) {
                    val eldest = iterator.next()
                    currentBytes -= eldest.value.size
                    iterator.remove()
                }
                entries[key] = bytes
                currentBytes += bytes.size
            }
        }
        return Buffer().write(bytes)
    }

    fun invalidatePage(chapterId: Long?, pageIndex: Int) {
        val prefix = "${chapterId ?: -1L}:$pageIndex:"
        synchronized(lock) {
            epoch++
            val iterator = entries.entries.iterator()
            while (iterator.hasNext()) {
                val entry = iterator.next()
                if (entry.key.startsWith(prefix)) {
                    currentBytes -= entry.value.size
                    iterator.remove()
                }
            }
        }
    }

    fun clear() {
        synchronized(lock) {
            epoch++
            entries.clear()
            currentBytes = 0
        }
    }

    companion object {
        const val DEFAULT_MAX_BYTES = 16 * 1024 * 1024
        const val DEFAULT_MAX_ENTRY_BYTES = 6 * 1024 * 1024

        fun buildKey(
            chapterId: Long?,
            pageIndex: Int,
            isInsertPage: Boolean,
            transformTag: String,
        ): String {
            return "${chapterId ?: -1L}:$pageIndex:${if (isInsertPage) 1 else 0}:$transformTag"
        }
    }
}
