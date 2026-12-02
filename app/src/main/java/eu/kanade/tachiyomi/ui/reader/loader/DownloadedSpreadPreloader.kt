package eu.kanade.tachiyomi.ui.reader.loader

import android.graphics.BitmapFactory
import eu.kanade.tachiyomi.ui.reader.model.ReaderPage
import eu.kanade.tachiyomi.ui.reader.viewer.webgpu.DevicePerformanceBudget
import eu.kanade.tachiyomi.ui.reader.viewer.webgpu.DevicePerformanceTier
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import logcat.LogPriority
import tachiyomi.core.common.util.system.logcat
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.util.Collections

/**
 * Smart Downloads (item 9): how many pages the opening spread has under this budget —
 * two in dual-page terms, and never more than the device's decoded-page cache could
 * hold at once.
 */
fun spreadPageCount(budget: DevicePerformanceBudget): Int =
    minOf(2, budget.decodedCacheCap).coerceAtLeast(1)

/** The indices of a chapter's opening spread, given its page count and the spread size. */
fun openingSpreadIndices(pageCount: Int, spreadSize: Int): List<Int> =
    (0 until minOf(pageCount, spreadSize).coerceAtLeast(0)).toList()

/**
 * Whether [pageIndex] is close enough to the end of its chapter to start warming the
 * next one. The window is the device budget's preload-ahead count, so constrained
 * devices start later and flagship devices earlier.
 */
fun isNearChapterEnd(pageIndex: Int, pageCount: Int, preloadAhead: Int): Boolean =
    pageCount > 1 && pageIndex >= pageCount - 1 - preloadAhead

/** Total bytes one spread warm may hold in memory, by device tier. */
fun spreadWarmByteCap(tier: DevicePerformanceTier): Long = when (tier) {
    DevicePerformanceTier.FLAGSHIP -> 48L * 1024 * 1024
    DevicePerformanceTier.BALANCED -> 32L * 1024 * 1024
    DevicePerformanceTier.CONSTRAINED -> 16L * 1024 * 1024
}

/**
 * Smart Downloads (item 9): pre-decodes the opening spread of the next downloaded
 * chapter, the downloaded-mode twin of the reader's online preload.
 *
 * For each spread page the bytes are read once and decoded at display size (the
 * decoded bitmap is discarded; the pass warms the codec and proves the page opens),
 * then the page's stream is replaced with one backed by the warmed bytes. When the
 * reader reaches the chapter transition, whoever displays the page — pager, webtoon
 * or WebGPU viewer — reads from memory instead of waiting on disk or archive
 * decompression. Nothing is written to disk and no viewer code changes.
 *
 * Memory is bounded by [spreadWarmByteCap] for the device tier: RAM is the scarce
 * resource on the tablets this is built for, storage is not. Each chapter is warmed
 * at most once per reader session, and a failed warm is silent — preloading must
 * never disturb reading.
 */
class DownloadedSpreadPreloader {

    private val warmedChapterIds = Collections.synchronizedSet(mutableSetOf<Long>())

    suspend fun warmFirstSpread(
        chapterId: Long,
        pages: List<ReaderPage>,
        budget: DevicePerformanceBudget,
        maxDimensionPx: Int,
    ) {
        if (!warmedChapterIds.add(chapterId)) return
        withContext(Dispatchers.IO) {
            try {
                val byteCap = spreadWarmByteCap(budget.tier)
                var heldBytes = 0L
                for (index in openingSpreadIndices(pages.size, spreadPageCount(budget))) {
                    val page = pages[index]
                    val streamFn = page.stream ?: continue
                    val remaining = byteCap - heldBytes
                    if (remaining <= 0) break
                    val bytes = try {
                        streamFn().use { readBounded(it, remaining) }
                    } catch (e: Exception) {
                        if (e is CancellationException) throw e
                        null
                    } ?: continue
                    if (bytes.isEmpty()) continue
                    heldBytes += bytes.size
                    warmDecode(bytes, maxDimensionPx)
                    page.stream = { ByteArrayInputStream(bytes) }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                logcat(LogPriority.WARN, e) { "Failed to pre-decode spread of chapter $chapterId" }
            }
        }
    }

    /** Decodes [bytes] once at display-capped size and discards the bitmap. */
    private fun warmDecode(bytes: ByteArray, maxDimensionPx: Int) {
        try {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
            val longEdge = maxOf(bounds.outWidth, bounds.outHeight)
            if (longEdge <= 0) return
            var sampleSize = 1
            while (longEdge / (sampleSize * 2) >= maxDimensionPx) {
                sampleSize *= 2
            }
            val options = BitmapFactory.Options().apply { inSampleSize = sampleSize }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)?.recycle()
        } catch (e: Exception) {
            logcat(LogPriority.WARN, e) { "Spread warm decode failed" }
        }
    }

    /** Reads at most [limit] bytes; returns null when the page is larger than that. */
    private fun readBounded(stream: InputStream, limit: Long): ByteArray? {
        val out = ByteArrayOutputStream()
        val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
        while (true) {
            val read = stream.read(buffer)
            if (read == -1) break
            out.write(buffer, 0, read)
            if (out.size() > limit) return null
        }
        return out.toByteArray()
    }
}
