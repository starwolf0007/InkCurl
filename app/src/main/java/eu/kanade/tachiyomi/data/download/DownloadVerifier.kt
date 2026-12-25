package eu.kanade.tachiyomi.data.download

import android.content.Context
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import com.hippo.unifile.UniFile
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.Inject
import dev.zacsweers.metro.SingleIn
import eu.kanade.tachiyomi.util.lang.compareToCaseInsensitiveNaturalOrder
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import logcat.LogPriority
import mihon.core.archive.ArchiveReader
import mihon.core.archive.archiveReader
import tachiyomi.core.common.util.system.ImageUtil
import tachiyomi.core.common.util.system.logcat
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.nio.ByteBuffer

/**
 * Smart Downloads (item 6): checks one downloaded chapter where it sits on disk.
 *
 * The same check runs when a download finishes (cheap: page count plus first/last
 * page decodes) and from the idle/charging sweep. It never modifies the chapter.
 * Facts are judged by [assessDownloadHealth]; this class only collects them.
 */
@Inject
@SingleIn(AppScope::class)
class DownloadVerifier(
    private val context: Context,
) {

    /** One counted page of a downloaded chapter. Only the first and last pages are reopened for decoding. */
    private class PageFacts(
        val sizeBytes: Long,
        val openStream: () -> InputStream,
    )

    suspend fun verify(
        chapterFile: UniFile,
        expectedPages: Int?,
    ): DownloadVerificationResult = withContext(Dispatchers.IO) {
        try {
            if (chapterFile.isFile) {
                chapterFile.archiveReader(context).use { reader ->
                    assess(collectArchivePages(reader) { ensureActive() }, expectedPages)
                }
            } else {
                assess(collectDirectoryPages(chapterFile), expectedPages)
            }
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            logcat(LogPriority.ERROR, e) { "Failed to verify downloaded chapter: ${chapterFile.name}" }
            DownloadVerificationResult(setOf(DownloadHealthProblem.CANNOT_OPEN), pageCount = null)
        }
    }

    /** [pages] is null when the chapter could not be opened or listed at all. */
    private fun assess(pages: List<PageFacts>?, expectedPages: Int?): DownloadVerificationResult {
        if (pages == null) {
            return DownloadVerificationResult(setOf(DownloadHealthProblem.CANNOT_OPEN), pageCount = null)
        }
        val problems = assessDownloadHealth(
            canOpen = true,
            pageSizes = pages.map { it.sizeBytes },
            firstPageDecodable = pages.firstOrNull()?.let { isDecodable(it.openStream) },
            lastPageDecodable = pages.lastOrNull()?.let { isDecodable(it.openStream) },
            expectedPages = expectedPages,
        )
        return DownloadVerificationResult(problems, pageCount = pages.size)
    }

    /** Null when the directory cannot be listed at all. */
    private fun collectDirectoryPages(dir: UniFile): List<PageFacts>? {
        val files = dir.listFiles() ?: return null
        return files
            .filter { it.isFile && countsAsDownloadedPage(it.name.orEmpty()) }
            .sortedWith { a, b -> a.name.orEmpty().compareToCaseInsensitiveNaturalOrder(b.name.orEmpty()) }
            .map { file ->
                PageFacts(
                    sizeBytes = file.length(),
                    openStream = { file.openInputStream() },
                )
            }
    }

    private fun collectArchivePages(reader: ArchiveReader, onCheckCancelled: () -> Unit): List<PageFacts> {
        val names = mutableListOf<String>()
        val sizes = mutableMapOf<String, Long>()
        reader.forEachEntry(onCheckCancelled) { entry, stream ->
            if (countsAsDownloadedPage(entry.name)) {
                // Match the first occurrence used by getInputStream when a name repeats.
                sizes.getOrPut(entry.name) { archivePageSize(stream) }
                if (entry.isFile) names += entry.name
            }
        }
        return names
            .sortedWith { a, b -> a.compareToCaseInsensitiveNaturalOrder(b) }
            .map { name ->
                PageFacts(
                    sizeBytes = sizes.getValue(name),
                    openStream = { reader.getInputStream(name, onCheckCancelled)!! },
                )
            }
    }

    private fun archivePageSize(stream: InputStream): Long {
        return try {
            // Only emptiness is assessed; read from the current entry without restarting the scan.
            if (stream.read() == -1) 0L else 1L
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            0L
        }
    }

    /**
     * Whether a page really decodes. BitmapFactory does the common formats; formats it
     * cannot handle (AVIF, HEIF, JXL) fall back to [ImageDecoder], and a page only
     * counts as broken when neither path can make sense of it.
     */
    private fun isDecodable(openStream: () -> InputStream): Boolean {
        val bytes = try {
            openStream().use { readBounded(it) }
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            return false
        } ?: return ImageUtil.findImageType(openStream) != null
        if (bytes.isEmpty()) return false

        val options = BitmapFactory.Options().apply { inSampleSize = DECODE_SAMPLE_SIZE }
        if (BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options) != null) {
            return true
        }
        return try {
            val source = ImageDecoder.createSource(ByteBuffer.wrap(bytes))
            val bitmap = ImageDecoder.decodeBitmap(source) { decoder, _, _ ->
                decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            }
            bitmap.recycle()
            true
        } catch (e: Exception) {
            false
        }
    }

    /** Reads at most [MAX_DECODE_BYTES]; returns null when the page is larger than that. */
    private fun readBounded(stream: InputStream): ByteArray? {
        val out = ByteArrayOutputStream()
        val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
        while (true) {
            val read = stream.read(buffer)
            if (read == -1) break
            out.write(buffer, 0, read)
            if (out.size() > MAX_DECODE_BYTES) return null
        }
        return out.toByteArray()
    }

    private companion object {
        const val DECODE_SAMPLE_SIZE = 16
        const val MAX_DECODE_BYTES = 64 * 1024 * 1024
    }
}

/** The outcome of verifying one downloaded chapter. [pageCount] is null when it could not be opened. */
data class DownloadVerificationResult(
    val problems: Set<DownloadHealthProblem>,
    val pageCount: Int?,
) {
    val broken: Boolean
        get() = problems.isNotEmpty()
}
