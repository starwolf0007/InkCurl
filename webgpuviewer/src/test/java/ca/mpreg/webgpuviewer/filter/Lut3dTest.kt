package ca.mpreg.webgpuviewer.filter

import org.junit.jupiter.api.Assertions.assertArrayEquals
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Test

class Lut3dTest {
    private val samples = Lut3d.identity().data
    private val rows = samples.toList().chunked(3).joinToString("\n") { it.joinToString(" ") }

    @Test
    fun `duplicate size header is rejected in an otherwise complete cube`() {
        assertThrows(IllegalArgumentException::class.java) {
            Lut3d.parseCube("LUT_3D_SIZE 2\nlut_3d_size 2\n$rows")
        }
    }

    @Test
    fun `single size header preserves the sample table`() {
        val lut = Lut3d.parseCube("LUT_3D_SIZE 2\n$rows")
        assertEquals(2, lut.size)
        assertArrayEquals(samples, lut.data)
    }
}
