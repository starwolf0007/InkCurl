package eu.kanade.tachiyomi.ui.reader.ai

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.Base64
import eu.kanade.tachiyomi.source.model.Page
import eu.kanade.tachiyomi.ui.reader.model.ReaderPage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import tachiyomi.domain.ai.vision.LocalPanelAndBubbleSegmenter
import tachiyomi.domain.ai.vision.NormalizedBox
import java.io.ByteArrayOutputStream
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Safe bounded page decoding for reader AI features (Smart Panel/Bubble Zoom
 * and On-Demand Translation), designed for 6 GB RAM TCL tablets:
 *
 * - Waits for [Page.State.Ready] or [Page.State.Error] with a 15s ceiling so
 *   stalled network pages never hang indefinitely.
 * - Reads bounds first (`inJustDecodeBounds`) and applies power-of-two
 *   `inSampleSize` downsampling capped at [DEFAULT_MAX_DECODE_PIXELS].
 * - Unconditionally recycles decoded and intermediate bitmaps in `finally`.
 */
object SafeReaderPageDecoder {

    const val DEFAULT_MAX_DECODE_PIXELS = 2_000_000
    const val DEFAULT_TERMINAL_WAIT_MS = 15_000L
    const val DEFAULT_MAX_UPLOAD_SIDE_PX = 1280
    const val DEFAULT_JPEG_QUALITY = 82

    fun computeInSampleSize(
        srcWidth: Int,
        srcHeight: Int,
        maxPixels: Int = DEFAULT_MAX_DECODE_PIXELS,
    ): Int {
        if (srcWidth <= 0 || srcHeight <= 0 || maxPixels <= 0) return 1
        var sample = 1
        while ((srcWidth.toLong() / sample) * (srcHeight.toLong() / sample) > maxPixels.toLong()) {
            sample *= 2
            if (sample >= 64) break
        }
        return sample
    }

    fun computeScaledDimensions(
        srcWidth: Int,
        srcHeight: Int,
        maxSidePx: Int = DEFAULT_MAX_UPLOAD_SIDE_PX,
    ): Pair<Int, Int> {
        if (srcWidth <= 0 || srcHeight <= 0 || maxSidePx <= 0) return 1 to 1
        val longest = max(srcWidth, srcHeight)
        if (longest <= maxSidePx) return srcWidth to srcHeight
        val scale = maxSidePx.toFloat() / longest.toFloat()
        val w = (srcWidth * scale).roundToInt().coerceIn(1, maxSidePx)
        val h = (srcHeight * scale).roundToInt().coerceIn(1, maxSidePx)
        return w to h
    }

    suspend fun awaitPageTerminalState(
        statusFlow: StateFlow<Page.State>,
        timeoutMs: Long = DEFAULT_TERMINAL_WAIT_MS,
    ): Page.State = withTimeout(timeoutMs) {
        statusFlow.first { it == Page.State.Ready || it is Page.State.Error }
    }

    suspend fun <T> decodeBitmapUse(
        page: ReaderPage,
        maxPixels: Int = DEFAULT_MAX_DECODE_PIXELS,
        timeoutMs: Long = DEFAULT_TERMINAL_WAIT_MS,
        block: suspend (Bitmap) -> T,
    ): T {
        val terminal = awaitPageTerminalState(page.statusFlow, timeoutMs)
        if (terminal is Page.State.Error) {
            throw IllegalStateException("Page failed to load: ${terminal.error.message}", terminal.error)
        }
        val streamProvider = page.stream
            ?: throw IllegalStateException("Page stream is unavailable")

        val bitmap = withContext(Dispatchers.IO) {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            streamProvider().use { input ->
                BitmapFactory.decodeStream(input, null, bounds)
            }
            val sampleSize = computeInSampleSize(bounds.outWidth, bounds.outHeight, maxPixels)
            val decodeOptions = BitmapFactory.Options().apply {
                inSampleSize = sampleSize
                inPreferredConfig = Bitmap.Config.ARGB_8888
                inMutable = false
            }
            streamProvider().use { input ->
                BitmapFactory.decodeStream(input, null, decodeOptions)
            } ?: throw IllegalStateException("Failed to decode page image")
        }

        return try {
            block(bitmap)
        } catch (ce: CancellationException) {
            throw ce
        } finally {
            if (!bitmap.isRecycled) {
                bitmap.recycle()
            }
        }
    }

    /**
     * Produces an independent cropped bitmap copy for modal preview. Never
     * returns [source] itself so recycling the preview cannot affect [source].
     */
    fun cropRegionBitmap(
        source: Bitmap,
        box: NormalizedBox,
        marginFraction: Float = 0.14f,
    ): Bitmap? {
        if (source.isRecycled || source.width <= 0 || source.height <= 0) return null
        val bounds = LocalPanelAndBubbleSegmenter.computeCropBounds(
            box = box,
            imageWidth = source.width,
            imageHeight = source.height,
            marginFraction = marginFraction,
        )
        if (bounds.width <= 0 || bounds.height <= 0) return null
        return try {
            val cropped = Bitmap.createBitmap(source, bounds.left, bounds.top, bounds.width, bounds.height)
            if (cropped === source) {
                cropped.copy(Bitmap.Config.ARGB_8888, false)
            } else {
                cropped
            }
        } catch (_: Throwable) {
            null
        }
    }

    /**
     * Downscales [bitmap] to fit within [maxSidePx] and encodes a bounded JPEG
     * Base64 string, checking `compress()` success and non-empty output and
     * recycling any temporary scaled bitmap in `finally`.
     */
    fun encodeBoundedJpegBase64(
        bitmap: Bitmap,
        maxSidePx: Int = DEFAULT_MAX_UPLOAD_SIDE_PX,
        quality: Int = DEFAULT_JPEG_QUALITY,
    ): String? {
        if (bitmap.isRecycled || bitmap.width <= 0 || bitmap.height <= 0) return null
        val (targetW, targetH) = computeScaledDimensions(bitmap.width, bitmap.height, maxSidePx)
        val working = if (targetW != bitmap.width || targetH != bitmap.height) {
            Bitmap.createScaledBitmap(bitmap, targetW, targetH, true)
        } else {
            bitmap
        }
        return try {
            val out = ByteArrayOutputStream()
            val ok = working.compress(Bitmap.CompressFormat.JPEG, quality.coerceIn(50, 95), out)
            if (!ok || out.size() <= 0) return null
            Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP)
        } catch (_: Throwable) {
            null
        } finally {
            if (working !== bitmap && !working.isRecycled) {
                working.recycle()
            }
        }
    }
}
