package eu.kanade.tachiyomi.data.coil

import android.graphics.Bitmap
import androidx.core.graphics.createBitmap
import androidx.core.graphics.scale
import ca.mpreg.imagedecoder.ImageDecoder
import coil3.Canvas
import coil3.Image
import coil3.ImageLoader
import coil3.asImage
import coil3.decode.DecodeResult
import coil3.decode.DecodeUtils
import coil3.decode.Decoder
import coil3.decode.ImageSource
import coil3.fetch.SourceFetchResult
import coil3.request.Options
import okio.BufferedSource
import tachiyomi.core.common.util.system.ImageUtil
import java.nio.ByteBuffer

/**
 * A [Decoder] that uses [ImageDecoder] to decode image formats not supported
 * by the Android system decoder (AVIF, JXL, HEIF, etc.).
 */
class ImageDecoder(private val resources: ImageSource, private val options: Options) : Decoder {

    /**
     * Wraps a raw [ImageDecoder.Frame] as a Coil [Image] for callers that want
     * direct access to the RGBA [java.nio.ByteBuffer] (e.g. the new-decoder path).
     */
    class DecodeResultImage(
        val frame: ImageDecoder.Frame,
        val isHdr: Boolean,
        val hdrHeadroom: Float,
        val gainmap: ImageDecoder.Gainmap?,
    ) : Image {
        val image: java.nio.ByteBuffer get() = frame.image

        // Taken now: a caller may close the frame once it has the pixels.
        override val size: Long = frame.image.capacity().toLong()
        override val width: Int get() = frame.width
        override val height: Int get() = frame.height
        override val shareable: Boolean get() = true
        override fun draw(canvas: Canvas) {}
    }

    override suspend fun decode(): DecodeResult {
        val res = resources.source().use {
            ImageDecoder.open(it.inputStream()).use { dec ->
                DecodeResultImage(
                    dec.decodeNext(),
                    dec.isHdr,
                    dec.hdrHeadroom,
                    if (dec.hdrKind == ImageDecoder.HdrKind.GAINMAP) dec.getGainmap() else null,
                )
            }
        }

        val srcWidth = res.width
        val srcHeight = res.height

        // newDecoder path: caller wants the raw DecodeResult (e.g. for custom rendering).
        // Hand it back as-is; sampling is the caller's responsibility.
        if (options.newDecoder) {
            return DecodeResult(
                image = res,
                isSampled = false,
            )
        }

        // Normal path: produce a Bitmap scaled to the requested output size.
        val dstWidth = options.size.widthPx(options.scale) { srcWidth }
        val dstHeight = options.size.heightPx(options.scale) { srcHeight }
        val sampleSize = DecodeUtils.calculateInSampleSize(
            srcWidth = srcWidth,
            srcHeight = srcHeight,
            dstWidth = dstWidth,
            dstHeight = dstHeight,
            scale = options.scale,
        )

        // HDR frames are half-float RGBA.
        val config = if (res.isHdr) Bitmap.Config.RGBA_F16 else Bitmap.Config.ARGB_8888
        // The sampled copy's destination, or null when there is none: sampleSize 1,
        // or a sampleSize that exceeds a source dimension (see sampledDestination).
        val sampledSize = if (sampleSize > 1) sampledDestination(srcWidth, srcHeight, sampleSize) else null
        val bitmap = try {
            if (sampledSize != null) {
                // Downsampled: copy the native buffer straight into a destination-size
                // bitmap, box-averaging each sampleSize x sampleSize block (see the
                // sampleCopy helpers). The old path first copied the frame into a
                // full-resolution bitmap and scaled that one, so a large AVIF/JXL cover
                // held the native frame, a full-res bitmap and the scaled bitmap alive
                // at once - the spike this avoids. sampleSize is a power-of-two factor;
                // the target dimensions are src / sampleSize, matching BitmapFactory
                // inSampleSize behaviour.
                val (scaledWidth, scaledHeight) = sampledSize
                val sampled = createBitmap(scaledWidth, scaledHeight, config)
                try {
                    res.image.rewind()
                    sampled.copyPixelsFromBuffer(
                        if (res.isHdr) {
                            sampleCopyF16(res.image, srcWidth, srcHeight, sampleSize, scaledWidth, scaledHeight)
                        } else {
                            sampleCopyArgb(res.image, srcWidth, srcHeight, sampleSize, scaledWidth, scaledHeight)
                        },
                    )
                } catch (e: Throwable) {
                    sampled.recycle()
                    throw e
                }
                sampled
            } else {
                // Copy RGBA pixels from the native buffer into the bitmap. We must do
                // this while `res` (and its native memory) is still alive. At a sample
                // size of 1 the bitmap is the output, so there is no intermediate. A
                // sampleSize that exceeds a source dimension - an extreme-aspect
                // source into a mismatched target, where Coil's FIT rate comes from
                // the long axis - keeps the original behaviour instead: copy full,
                // then scale to the coerced size, which handles the 1px dimension
                // the block copy cannot.
                val fullBitmap = createBitmap(srcWidth, srcHeight, config)
                try {
                    res.image.rewind()
                    fullBitmap.copyPixelsFromBuffer(res.image)
                    if (sampleSize > 1) {
                        val scaled = fullBitmap.scale(
                            (srcWidth / sampleSize).coerceAtLeast(1),
                            (srcHeight / sampleSize).coerceAtLeast(1),
                        )
                        fullBitmap.recycle()
                        scaled
                    } else {
                        fullBitmap
                    }
                } catch (e: Throwable) {
                    fullBitmap.recycle()
                    throw e
                }
            }
        } finally {
            // Exactly once on every way out: the frame owns native memory, and a
            // throw between createBitmap and here - OOM under memory pressure, a
            // short buffer - must not leak it.
            res.frame.close()
        }

        return DecodeResult(
            image = bitmap.asImage(),
            isSampled = sampleSize > 1,
        )
    }

    class Factory : Decoder.Factory {
        override fun create(result: SourceFetchResult, options: Options, imageLoader: ImageLoader): Decoder? {
            return if (options.newDecoder || options.customDecoder || isApplicable(result.source.source())) {
                ImageDecoder(result.source, options)
            } else {
                null
            }
        }

        private fun isApplicable(source: BufferedSource): Boolean {
            val type = source.peek().inputStream().use {
                ImageUtil.findImageType(it)
            }
            return when (type) {
                ImageUtil.ImageType.AVIF,
                ImageUtil.ImageType.JXL,
                ImageUtil.ImageType.HEIF,
                ImageUtil.ImageType.JP2,
                -> true

                else -> false
            }
        }

        override fun equals(other: Any?) = other is Factory

        override fun hashCode() = javaClass.hashCode()
    }
}

/**
 * The destination size of a sampled decode of [srcWidth] x [srcHeight] at
 * [sampleSize]: src / sampleSize per axis, floored. Null when sampleSize exceeds a
 * source dimension and a quotient floors to 0 - Coil's FIT rate takes the larger
 * axis rate, so an extreme-aspect source can demand exactly that - because the
 * block copy's precondition (whole sampleSize blocks inside the source) cannot
 * hold there. The caller falls back to a full copy + scale for that case.
 */
internal fun sampledDestination(srcWidth: Int, srcHeight: Int, sampleSize: Int): Pair<Int, Int>? {
    val dstWidth = srcWidth / sampleSize
    val dstHeight = srcHeight / sampleSize
    return if (dstWidth >= 1 && dstHeight >= 1) dstWidth to dstHeight else null
}

/**
 * Box-averaging sampled copy of an 8-bit RGBA frame: output pixel (x, y) is the mean
 * of the [sampleSize] x [sampleSize] source block whose corner is (x * sampleSize,
 * y * sampleSize). Only the covered source region is read - the floor-division
 * remainder columns and rows a full-bitmap scale would fold in are dropped, an
 * invisible difference at cover sizes. The result is a fresh buffer holding the
 * averaged bytes in the same per-pixel sequence as the source (the helpers never
 * reorder bytes within a pixel), rewound and ready for [Bitmap.copyPixelsFromBuffer].
 */
internal fun sampleCopyArgb(
    src: ByteBuffer,
    srcWidth: Int,
    srcHeight: Int,
    sampleSize: Int,
    dstWidth: Int,
    dstHeight: Int,
): ByteBuffer {
    val out = ByteBuffer.allocate(dstWidth * dstHeight * 4)
    val row = ByteArray(srcWidth * 4)
    val sums = IntArray(dstWidth * 4)
    val count = sampleSize * sampleSize
    val rounding = count / 2
    val view = src.duplicate()
    for (dstY in 0 until dstHeight) {
        sums.fill(0)
        for (sy in 0 until sampleSize) {
            view.position((dstY * sampleSize + sy) * srcWidth * 4)
            view.get(row)
            for (dstX in 0 until dstWidth) {
                val base = dstX * 4
                for (bx in 0 until sampleSize) {
                    val i = (dstX * sampleSize + bx) * 4
                    sums[base] += row[i].toInt() and 0xFF
                    sums[base + 1] += row[i + 1].toInt() and 0xFF
                    sums[base + 2] += row[i + 2].toInt() and 0xFF
                    sums[base + 3] += row[i + 3].toInt() and 0xFF
                }
            }
        }
        for (s in sums.indices) out.put(((sums[s] + rounding) / count).toByte())
    }
    out.rewind()
    return out
}

/** [sampleCopyArgb] for half-float RGBA frames (8 bytes per pixel, little-endian). */
internal fun sampleCopyF16(
    src: ByteBuffer,
    srcWidth: Int,
    srcHeight: Int,
    sampleSize: Int,
    dstWidth: Int,
    dstHeight: Int,
): ByteBuffer {
    val out = ByteBuffer.allocate(dstWidth * dstHeight * 8)
    val row = ByteArray(srcWidth * 8)
    val sums = FloatArray(dstWidth * 4)
    val count = (sampleSize * sampleSize).toFloat()
    val view = src.duplicate()
    for (dstY in 0 until dstHeight) {
        sums.fill(0f)
        for (sy in 0 until sampleSize) {
            view.position((dstY * sampleSize + sy) * srcWidth * 8)
            view.get(row)
            for (dstX in 0 until dstWidth) {
                val base = dstX * 4
                for (bx in 0 until sampleSize) {
                    val i = (dstX * sampleSize + bx) * 8
                    sums[base] += halfToFloat(row.halfAt(i))
                    sums[base + 1] += halfToFloat(row.halfAt(i + 2))
                    sums[base + 2] += halfToFloat(row.halfAt(i + 4))
                    sums[base + 3] += halfToFloat(row.halfAt(i + 6))
                }
            }
        }
        for (dstX in 0 until dstWidth) {
            val base = dstX * 4
            for (c in 0 until 4) {
                val half = floatToHalf(sums[base + c] / count)
                out.put(half.toByte())
                out.put((half shr 8).toByte())
            }
        }
    }
    out.rewind()
    return out
}

/** The little-endian half-precision value at byte offset [i] in this row buffer. */
private fun ByteArray.halfAt(i: Int): Int =
    (this[i].toInt() and 0xFF) or ((this[i + 1].toInt() and 0xFF) shl 8)

/** IEEE 754 half-precision bits to a [Float]. */
internal fun halfToFloat(half: Int): Float {
    val sign = (half and 0x8000) shl 16
    val exponent = (half shr 10) and 0x1F
    val mantissa = half and 0x3FF
    return when {
        exponent == 0x1F -> Float.fromBits(sign or 0x7F800000 or (mantissa shl 13))
        exponent == 0 -> {
            if (mantissa == 0) {
                Float.fromBits(sign)
            } else {
                // Subnormal: shift the mantissa up until it carries an implicit bit.
                var e = -14
                var m = mantissa
                while (m and 0x400 == 0) {
                    m = m shl 1
                    e--
                }
                Float.fromBits(sign or ((e + 127) shl 23) or ((m and 0x3FF) shl 13))
            }
        }
        else -> Float.fromBits(sign or ((exponent - 15 + 127) shl 23) or (mantissa shl 13))
    }
}

/** A [Float] to IEEE 754 half-precision bits, rounding to nearest, ties to even. */
internal fun floatToHalf(value: Float): Int {
    val bits = value.toBits()
    val sign = (bits shr 16) and 0x8000
    val exponent = ((bits shr 23) and 0xFF) - 127 + 15
    val mantissa = bits and 0x7FFFFF
    return when {
        // Overflow, Inf and NaN: finite values saturate to Inf, a NaN stays a NaN.
        exponent >= 0x1F -> sign or 0x7C00 or
            (if (mantissa != 0 && ((bits shr 23) and 0xFF) == 0xFF) (mantissa shr 13) or 0x200 else 0)
        exponent <= 0 -> {
            if (exponent < -10) {
                sign // Too small for even a subnormal: flushes to signed zero.
            } else {
                // Subnormal: restore the implicit bit and shift down into place.
                val m = mantissa or 0x800000
                val shift = 14 - exponent
                val kept = m shr shift
                val roundBit = (m shr (shift - 1)) and 1
                val sticky = m and ((1 shl (shift - 1)) - 1) != 0
                sign or (kept + if (roundBit == 1 && (sticky || kept and 1 == 1)) 1 else 0)
            }
        }
        else -> {
            // The packed layout lets a mantissa rounding carry land in the exponent.
            var result = sign or (exponent shl 10) or (mantissa shr 13)
            val roundBit = (mantissa shr 12) and 1
            val sticky = mantissa and 0xFFF != 0
            if (roundBit == 1 && (sticky || result and 1 == 1)) result++
            result
        }
    }
}
