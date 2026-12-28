package tachiyomi.core.common.util.system

import okio.Buffer
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertSame
import org.junit.jupiter.api.Test

class ImageUtilSampleSizeTest {

    @Test
    fun `calculateSampleSize returns 1 when within maxDim or non-positive`() {
        assertEquals(1, calculateSampleSize(1200, 1800, 2048))
        assertEquals(1, calculateSampleSize(2048, 2048, 2048))
        assertEquals(1, calculateSampleSize(0, 1000, 2048))
        assertEquals(1, calculateSampleSize(1000, -1, 2048))
        assertEquals(1, calculateSampleSize(1000, 1000, 0))
    }

    @Test
    fun `calculateSampleSize scales by powers of two for oversized images`() {
        assertEquals(2, calculateSampleSize(3000, 4000, 2048))
        assertEquals(4, calculateSampleSize(6000, 8000, 2048))
        assertEquals(4, calculateSampleSize(2000, 8000, 2048))
        assertEquals(2, calculateSampleSize(2049, 1000, 2048))
    }

    @Test
    fun `failed or empty encodes preserve the original for retry`() {
        val original = Buffer().writeUtf8("source")
        assertSame(original, encodeTransformOrOriginal(original) { false })
        assertSame(original, encodeTransformOrOriginal(original) { true })
        val partial = encodeTransformOrOriginal(original) {
            it.writeUtf8("partial")
            false
        }
        assertSame(original, partial)
        val retry = encodeTransformOrOriginal(original) {
            it.writeUtf8("complete")
            true
        }
        assertEquals("complete", retry.readUtf8())
        assertEquals("source", original.readUtf8())
    }
}
