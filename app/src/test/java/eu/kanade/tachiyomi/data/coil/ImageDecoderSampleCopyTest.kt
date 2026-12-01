package eu.kanade.tachiyomi.data.coil

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.nio.ByteBuffer

/**
 * The sampled copies behind the Coil [ImageDecoder]'s downsample path: they replace a
 * full-resolution intermediate bitmap, so their output has to be the box average of
 * the source frame, byte for byte in the source's own layout.
 */
class ImageDecoderSampleCopyTest {

    @Test
    fun argbAveragesEachBlock() {
        // 4x4, pixel (x, y) = (40x, 40y, 100, 255) as R, G, B, A bytes.
        val src = ByteBuffer.allocate(4 * 4 * 4)
        for (y in 0 until 4) {
            for (x in 0 until 4) {
                src.put((x * 40).toByte())
                src.put((y * 40).toByte())
                src.put(100.toByte())
                src.put(255.toByte())
            }
        }
        src.rewind()

        val out = sampleCopyArgb(src, 4, 4, 2, 2, 2)

        val expected = byteArrayOf(
            20, 20, 100, 255.toByte(),
            100, 20, 100, 255.toByte(),
            20, 100, 100, 255.toByte(),
            100, 100, 100, 255.toByte(),
        )
        assertTrue(expected.contentEquals(ByteArray(16).also { out.get(it) }))
    }

    @Test
    fun argbDropsTheFloorDivisionRemainder() {
        // 5x3 at sample size 2 covers a 4x2 region; column 4 and row 2 are dropped.
        val src = ByteBuffer.allocate(5 * 3 * 4)
        for (y in 0 until 3) {
            for (x in 0 until 5) {
                src.put(if (x == 4 || y == 2) 255.toByte() else 0)
                src.put(0)
                src.put(0)
                src.put(255.toByte())
            }
        }
        src.rewind()

        val out = sampleCopyArgb(src, 5, 3, 2, 2, 1)

        val bytes = ByteArray(8).also { out.get(it) }
        assertEquals(0, bytes[0].toInt() and 0xFF)
        assertEquals(0, bytes[4].toInt() and 0xFF)
    }

    @Test
    fun f16AveragesEachBlock() {
        // 2x2, R = 1, 2, 3, 4; G = B = 0; A = 1. One output pixel: R = 2.5, A = 1.
        fun putHalf(buf: ByteBuffer, half: Int) {
            buf.put(half.toByte())
            buf.put((half shr 8).toByte())
        }
        val src = ByteBuffer.allocate(2 * 2 * 8)
        for (r in intArrayOf(0x3C00, 0x4000, 0x4200, 0x4400)) {
            putHalf(src, r)
            putHalf(src, 0)
            putHalf(src, 0)
            putHalf(src, 0x3C00)
        }
        src.rewind()

        val out = sampleCopyF16(src, 2, 2, 2, 1, 1)

        fun halfAt(i: Int): Int {
            return (out.get(i).toInt() and 0xFF) or ((out.get(i + 1).toInt() and 0xFF) shl 8)
        }
        assertEquals(0x4100, halfAt(0)) // 2.5
        assertEquals(0, halfAt(2))
        assertEquals(0, halfAt(4))
        assertEquals(0x3C00, halfAt(6)) // 1.0
    }

    @Test
    fun halfToFloatKnownValues() {
        assertEquals(0f, halfToFloat(0x0000))
        assertEquals(1f, halfToFloat(0x3C00))
        assertEquals(0.5f, halfToFloat(0x3800))
        assertEquals(-2f, halfToFloat(0xC000))
        assertEquals(65504f, halfToFloat(0x7BFF))
        assertEquals(Float.POSITIVE_INFINITY, halfToFloat(0x7C00))
        assertEquals(6.1035156E-5f, halfToFloat(0x0400)) // 2^-14, smallest normal
        assertEquals(5.9604645E-8f, halfToFloat(0x0001)) // 2^-24, smallest subnormal
    }

    @Test
    fun floatToHalfKnownValues() {
        assertEquals(0x0000, floatToHalf(0f))
        assertEquals(0x3C00, floatToHalf(1f))
        assertEquals(0x3800, floatToHalf(0.5f))
        assertEquals(0xC000, floatToHalf(-2f))
        assertEquals(0x7BFF, floatToHalf(65504f))
        assertEquals(0x7C00, floatToHalf(Float.POSITIVE_INFINITY))
        assertEquals(0x7C00, floatToHalf(1e9f)) // finite overflow saturates to Inf
        assertEquals(0x2E66, floatToHalf(0.1f)) // nearest half to 0.1
        assertEquals(0x0001, floatToHalf(5.9604645E-8f))
    }

    @Test
    fun halfRoundTrips() {
        val halves = intArrayOf(
            0x0000, 0x8000, 0x0001, 0x03FF, 0x0400, 0x2E66, 0x3C00, 0x3800,
            0x4100, 0xC000, 0x7BFF, 0x7C00, 0xFC00,
        )
        for (half in halves) {
            assertEquals(half, floatToHalf(halfToFloat(half)), "round trip of 0x${half.toString(16)}")
        }
    }

    @Test
    fun sampledDestinationFloorsEachAxis() {
        assertEquals(1500 to 2250, sampledDestination(3000, 4500, 2))
        assertEquals(2 to 1, sampledDestination(5, 3, 2))
        // The tightest valid geometry: sampleSize exactly equals a source dimension.
        assertEquals(1 to 2, sampledDestination(32, 64, 32))
    }

    @Test
    fun sampledDestinationRejectsSampleSizeBeyondASourceDimension() {
        // Coil's FIT rate takes the larger axis rate, so an extreme-aspect source
        // can demand a sampleSize past its short side (16x8192 into 16x256 asks for
        // 32). The block copy cannot honour the floored-to-zero axis; decode() must
        // fall back instead. Regression test for the round-1 review's crash.
        assertEquals(null, sampledDestination(16, 8192, 32))
        assertEquals(null, sampledDestination(8192, 16, 32))
    }

    @Test
    fun argbHandlesSampleSizeEqualToWidth() {
        // 32x64 at sample size 32 -> 1x2, every block spanning the full width.
        val src = ByteBuffer.allocate(32 * 64 * 4)
        for (y in 0 until 64) {
            for (x in 0 until 32) {
                src.put(if (y < 32) 64.toByte() else 128.toByte())
                src.put(0)
                src.put(0)
                src.put(255.toByte())
            }
        }
        src.rewind()

        val out = sampleCopyArgb(src, 32, 64, 32, 1, 2)

        val bytes = ByteArray(8).also { out.get(it) }
        assertEquals(64, bytes[0].toInt() and 0xFF)
        assertEquals(128, bytes[4].toInt() and 0xFF)
    }

    @Test
    fun argbAveragesSampleSizeFourBlocks() {
        // 8x8 at sample size 4 -> 2x2; R = 10 * x, so each block averages its four columns.
        val src = ByteBuffer.allocate(8 * 8 * 4)
        for (y in 0 until 8) {
            for (x in 0 until 8) {
                src.put((x * 10).toByte())
                src.put(0)
                src.put(0)
                src.put(255.toByte())
            }
        }
        src.rewind()

        val out = sampleCopyArgb(src, 8, 8, 4, 2, 2)

        val bytes = ByteArray(16).also { out.get(it) }
        assertEquals(15, bytes[0].toInt() and 0xFF) // columns 0-3: (0+10+20+30)/4
        assertEquals(55, bytes[4].toInt() and 0xFF) // columns 4-7: (40+50+60+70)/4
    }

    @Test
    fun f16DropsTheFloorDivisionRemainder() {
        // 5x3 at sample size 2 covers a 4x2 region; column 4 and row 2 carry R = 1
        // and must not leak into the 2x1 output.
        fun putHalf(buf: ByteBuffer, half: Int) {
            buf.put(half.toByte())
            buf.put((half shr 8).toByte())
        }
        val src = ByteBuffer.allocate(5 * 3 * 8)
        for (y in 0 until 3) {
            for (x in 0 until 5) {
                putHalf(src, if (x == 4 || y == 2) 0x3C00 else 0)
                putHalf(src, 0)
                putHalf(src, 0)
                putHalf(src, 0x3C00)
            }
        }
        src.rewind()

        val out = sampleCopyF16(src, 5, 3, 2, 2, 1)

        fun halfAt(i: Int): Int {
            return (out.get(i).toInt() and 0xFF) or ((out.get(i + 1).toInt() and 0xFF) shl 8)
        }
        assertEquals(0, halfAt(0))
        assertEquals(0, halfAt(8))
        assertEquals(0x3C00, halfAt(6)) // alpha still averages to 1
    }

    @Test
    fun everyHalfRoundTrips() {
        // The full 16-bit sweep: this hand-rolled conversion pair earns its keep
        // only if it is exact everywhere, not just at spot values. NaN payloads
        // canonicalise through Float, so NaNs are checked as NaNs, not identity.
        for (half in 0..0xFFFF) {
            val back = floatToHalf(halfToFloat(half))
            val isNan = (half and 0x7C00) == 0x7C00 && (half and 0x03FF) != 0
            if (isNan) {
                assertTrue(
                    (back and 0x7C00) == 0x7C00 && (back and 0x03FF) != 0,
                    "NaN half 0x${half.toString(16)} came back as 0x${back.toString(16)}",
                )
            } else {
                assertEquals(half, back, "round trip of 0x${half.toString(16)}")
            }
        }
        // The rounding carry out of the mantissa lands in the exponent: the first
        // float above the largest finite half becomes Inf, not a wrapped value.
        assertEquals(0x7C00, floatToHalf(65520f))
    }
}
