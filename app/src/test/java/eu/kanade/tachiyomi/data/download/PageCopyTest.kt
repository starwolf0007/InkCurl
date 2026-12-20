package eu.kanade.tachiyomi.data.download

import org.junit.jupiter.api.Assertions.assertArrayEquals
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Test
import java.io.ByteArrayOutputStream

class PageCopyTest {

    @Test
    fun `copies a page that fits exactly in the remaining budget`() {
        val page = ByteArray(90_000) { it.toByte() }
        val output = ByteArrayOutputStream()

        copyPage(page.inputStream(), page.size.toLong()) { buffer, count -> output.write(buffer, 0, count) }

        assertArrayEquals(page, output.toByteArray())
    }

    @Test
    fun `rejects additional bytes after a partial page exhausts its budget`() {
        val output = ByteArrayOutputStream()

        assertThrows(PageSizeLimitException::class.java) {
            copyPage(byteArrayOf(1).inputStream(), 0) { buffer, count -> output.write(buffer, 0, count) }
        }

        assertEquals(0, output.size())
    }

    @Test
    fun `rejects an over-budget chunk before writing any of that chunk`() {
        val output = ByteArrayOutputStream()

        assertThrows(PageSizeLimitException::class.java) {
            copyPage(ByteArray(90_001).inputStream(), 90_000) { buffer, count -> output.write(buffer, 0, count) }
        }

        assertEquals(65_536, output.size())
    }

    @Test
    fun `stops copying when free space falls to the reserve`() {
        val reserve = 100_000L
        var available = reserve + 65_536
        val output = ByteArrayOutputStream()

        assertThrows(DownloadStorageReserveException::class.java) {
            copyPage(ByteArray(90_000).inputStream(), 90_000) { buffer, count ->
                checkPageStorageReserve(available, reserve, count)
                output.write(buffer, 0, count)
                available -= count
            }
        }

        assertEquals(reserve, available)
        assertEquals(65_536, output.size())
    }
}
