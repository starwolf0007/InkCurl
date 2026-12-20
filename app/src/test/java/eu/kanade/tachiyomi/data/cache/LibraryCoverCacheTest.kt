package eu.kanade.tachiyomi.data.cache

import okio.Buffer
import org.junit.jupiter.api.Assertions.assertArrayEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File
import java.io.IOException

class LibraryCoverCacheTest {

    @TempDir
    lateinit var directory: File

    @Test
    fun `accepts exactly the limit and discards an oversized write`() {
        val cache = LibraryCoverCache(directory, maxCoverBytes = 10_000)
        val bytes = ByteArray(10_000) { 1 }
        val original = File(directory, "a".repeat(32))
        val uncached = File(directory, "b".repeat(32))

        cache.write(original, Buffer().write(bytes))
        assertNotNull(cache.readFile(original))

        for (target in listOf(original, uncached)) {
            assertThrows(IOException::class.java) {
                cache.write(target, Buffer().write(ByteArray(10_001)))
            }
        }

        assertArrayEquals(bytes, original.readBytes())
        assertFalse(uncached.exists())
        assertFalse(File(directory, ".cover-download").exists())
    }

    @Test
    fun `prunes legacy oversized files and evicts older downloads without touching custom covers`() {
        val older = File(directory, "a".repeat(32)).apply {
            writeBytes(byteArrayOf(1))
            assertTrue(setLastModified(1_000L))
        }
        val newer = File(directory, "b".repeat(32)).apply {
            writeBytes(byteArrayOf(2))
            assertTrue(setLastModified(2_000L))
        }
        val oversized = File(directory, "c".repeat(32)).apply { writeBytes(ByteArray(32_769)) }
        val interrupted = File(directory, ".cover-download").apply { writeBytes(byteArrayOf(3)) }
        val customDir = File(directory, "custom").apply { mkdir() }
        val custom = File(customDir, older.name).apply { writeBytes(ByteArray(32_769)) }
        val cache = LibraryCoverCache(directory, maxCoverBytes = 32_768, maxCacheBytes = 32_768)
        assertFalse(oversized.exists())
        assertFalse(interrupted.exists())

        val added = File(directory, "d".repeat(32))
        cache.write(added, Buffer().write(byteArrayOf(4)))

        assertFalse(older.exists())
        assertTrue(newer.exists())
        assertTrue(added.exists())
        assertTrue(custom.exists())
    }
}
