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
}
