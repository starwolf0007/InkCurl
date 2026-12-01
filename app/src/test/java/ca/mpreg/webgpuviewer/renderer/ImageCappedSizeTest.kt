package ca.mpreg.webgpuviewer.renderer

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class ImageCappedSizeTest {

    @Test
    fun `no cap returns the source size`() {
        assertEquals(3000 to 4500, Image.cappedSize(3000, 4500, 0, 0))
    }

    @Test
    fun `already inside the cap returns the source size`() {
        assertEquals(1000 to 1500, Image.cappedSize(1000, 1500, 2000, 3000))
    }

    @Test
    fun `width-bound cap scales proportionally`() {
        // 3000x4500 into a 2000-wide box: scale 2/3.
        assertEquals(2000 to 3000, Image.cappedSize(3000, 4500, 2000, 0))
    }

    @Test
    fun `height-bound cap scales proportionally`() {
        // 3000x4500 into a 2250-tall box: scale 1/2.
        assertEquals(1500 to 2250, Image.cappedSize(3000, 4500, 0, 2250))
    }

    @Test
    fun `the tighter axis binds`() {
        // Width allows 1/2, height allows 1/3: height wins, both axes scale by 1/3.
        assertEquals(1000 to 1500, Image.cappedSize(3000, 4500, 1500, 1500))
    }

    @Test
    fun `extreme aspect never reaches zero`() {
        val (w, h) = Image.cappedSize(10000, 10, 100, 0)
        assertEquals(100, w)
        assertEquals(1, h)
    }
}
