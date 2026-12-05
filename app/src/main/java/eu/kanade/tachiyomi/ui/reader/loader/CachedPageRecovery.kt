package eu.kanade.tachiyomi.ui.reader.loader

import java.io.FileNotFoundException
import java.io.IOException
import java.io.InputStream
import java.util.concurrent.ConcurrentHashMap

/**
 * The cached image file was gone when the page was opened. The stale cache
 * entry has been dropped and the page put back in the queue to download
 * again, so this is control flow for the viewer, not something to show: its
 * message is fixed text, never a path.
 */
internal class CachedPageMissingException(cause: Throwable) :
    IOException("This page is being downloaded again.", cause)

/**
 * The cached file went missing again right after being downloaded, more
 * often than a page may be recovered. The message is for the reader.
 */
internal class CachedPageUnavailableException(cause: Throwable) :
    IOException("Couldn't load this page. Try again.", cause)

/**
 * Opens a page's cached file at read time and recovers when it has vanished
 * since the page was marked Ready: the stale entry is invalidated, the page
 * is handed back to be downloaded again ([requeue]), and a
 * [CachedPageMissingException] tells the viewer to wait for that. Each page
 * gets [maxRecoveries] such recoveries before it gives up with
 * [CachedPageUnavailableException], so a cache directory that cannot keep a
 * file (disk full, unwritable) cannot loop the download forever. A file that
 * opens fine clears the page's count, and so does [reset] (a user retry).
 * Other I/O errors are not this class's business and propagate unchanged.
 */
internal class CachedImageOpener(
    private val invalidate: (imageUrl: String) -> Unit,
    private val openFile: (imageUrl: String) -> InputStream,
    private val maxRecoveries: Int = MAX_RECOVERIES,
) {

    private val recoveries = ConcurrentHashMap<Int, Int>()

    fun open(pageIndex: Int, imageUrl: String, requeue: () -> Unit): InputStream {
        val stream = try {
            openFile(imageUrl)
        } catch (e: FileNotFoundException) {
            // Whatever the outcome below, the journal entry is stale.
            invalidate(imageUrl)
            val used = recoveries.merge(pageIndex, 1) { a, b -> a + b }!!
            if (used > maxRecoveries) throw CachedPageUnavailableException(e)
            requeue()
            throw CachedPageMissingException(e)
        }
        recoveries.remove(pageIndex)
        return stream
    }

    fun reset(pageIndex: Int) {
        recoveries.remove(pageIndex)
    }

    companion object {
        const val MAX_RECOVERIES = 2
    }
}

/**
 * The text a reader may see for a page that failed to load. An I/O error's
 * own message names the cache file and the errno, so only fixed text is
 * shown for those; the full error stays in the log.
 */
internal fun userFacingPageError(e: Throwable): String = when (e) {
    is CachedPageMissingException, is CachedPageUnavailableException -> e.message.orEmpty()
    is IOException -> "Couldn't read this page. Try again."
    else -> e.message ?: "Failed to decode image"
}
