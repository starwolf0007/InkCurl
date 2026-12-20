package eu.kanade.tachiyomi.data.download

import java.io.IOException
import java.io.InputStream

internal class PageSizeLimitException : IOException("Download page exceeds the 64 MiB size limit")

internal class DownloadStorageReserveException : IOException("Download would exceed the storage reserve")

internal inline fun copyPage(input: InputStream, byteBudget: Long, write: (ByteArray, Int) -> Unit) {
    val buffer = ByteArray(64 * 1024)
    var remaining = byteBudget
    while (true) {
        // Read one extra byte at the limit to distinguish EOF from an oversized page.
        val count = input.read(buffer, 0, minOf(buffer.size.toLong(), remaining + 1).toInt())
        if (count == -1) return
        if (count > remaining) throw PageSizeLimitException()
        write(buffer, count)
        remaining -= count
    }
}

internal fun checkPageStorageReserve(available: Long, reserve: Long, count: Int) {
    if (available != -1L && available - reserve < count) throw DownloadStorageReserveException()
}
